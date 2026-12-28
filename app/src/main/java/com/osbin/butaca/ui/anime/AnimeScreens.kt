package com.osbin.butaca.ui.anime

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Download
import com.osbin.butaca.download.PendingDownload
import com.osbin.butaca.download.rememberDownloadLauncher
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linarez.nexusfilm.provider.Episode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.MalRepository
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.WatchEntry
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.GradientTag
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.pressScale
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AnimeViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val providerManager = app.providers

    val activeConfig = providerManager.activeAnimeConfig
    val animeProviders: StateFlow<List<ProviderConfig>> = providerManager.providers
        .map { list -> list.filter { it.type == ProviderManager.TYPE_ANIME } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var page = 1
    private var endReached = false
    private var loadedProviderName: String? = null

    init {
        viewModelScope.launch {
            providerManager.activeAnimeProvider.collect { provider ->
                if (provider == null) {
                    loadedProviderName = null
                    _items.value = emptyList()
                } else if (provider.name != loadedProviderName) {
                    loadedProviderName = provider.name
                    _items.value = emptyList()
                    page = 1
                    endReached = false
                    _error.value = null
                    loadNextPage()
                }
            }
        }
    }

    fun switchProvider(id: String) = viewModelScope.launch {
        _error.value = null
        providerManager.activateOnly(id).onFailure {
            _error.value = it.message ?: "No se pudo activar el proveedor"
        }
    }

    fun loadNextPage() {
        val provider = providerManager.activeAnimeProvider.value ?: return
        if (_loading.value || endReached) return
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            provider.getContentByCategory("all", page)
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        endReached = true
                    } else {
                        _items.value = (_items.value + list).distinctBy { it.url }
                        page++
                    }
                    _loading.value = false
                }
                .onFailure { e ->
                    _error.value = e.message ?: "Error al cargar anime"
                    _loading.value = false
                }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _refreshing.value = true
            page = 1
            endReached = false
            _items.value = emptyList()
            _error.value = null
            val provider = providerManager.activeAnimeProvider.value
            if (provider == null) {
                providerManager.bootstrap()
            } else {
                loadNextPage()
            }
            _refreshing.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeScreen(
    onAnimeClick: (MediaItem) -> Unit,
    onSearch: () -> Unit,
    onFavorites: () -> Unit,
    onSettings: () -> Unit,
    onJoinParty: (com.osbin.butaca.data.party.PartyMeta) -> Unit = {},
    vm: AnimeViewModel = viewModel(),
) {
    val items by vm.items.collectAsState()
    val loading by vm.loading.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val error by vm.error.collectAsState()
    val animeProviders by vm.animeProviders.collectAsState()
    val activeConfig by vm.activeConfig.collectAsState()
    val gridState = rememberLazyGridState()

    val nearEnd by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 6
        }
    }
    LaunchedEffect(nearEnd, items.size) {
        if (nearEnd && items.isNotEmpty()) vm.loadNextPage()
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Anime", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            var joinOpen by remember { mutableStateOf(false) }
            IconButton(onClick = { joinOpen = true }) { Icon(Icons.Filled.Groups, "Unirse a un party", tint = TextMain) }
            if (joinOpen) {
                com.osbin.butaca.ui.party.JoinPartyDialog(
                    onDismiss = { joinOpen = false },
                    onJoined = { m -> joinOpen = false; onJoinParty(m) },
                )
            }
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Buscar anime", tint = TextMain) }
            IconButton(onClick = onFavorites) { Icon(Icons.Filled.FavoriteBorder, "Favoritos de anime", tint = TextMain) }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = TextMain) }
        }

        if (animeProviders.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(animeProviders, key = { it.id }) { cfg ->
                    val selected = activeConfig?.id == cfg.id && cfg.isActive
                    FilterChip(
                        selected = selected,
                        onClick = { vm.switchProvider(cfg.id) },
                        label = { Text(cfg.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Accent,
                            selectedLabelColor = OnAccent,
                        ),
                    )
                }
            }
        }

        Box(Modifier.weight(1f)) {
            when {
                activeConfig == null && animeProviders.isNotEmpty() && !loading && items.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("No hay proveedor de anime activo", color = TextMuted)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { vm.switchProvider(animeProviders.first().id) }) {
                            Text("Activar ${animeProviders.first().name}")
                        }
                    }
                }
                items.isEmpty() && loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                items.isEmpty() && error != null -> ErrorView(error!!, onRetry = { vm.refresh() })
                items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                else -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(108.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(items, key = { it.url }) { anime ->
                            AnimeCard(anime = anime, onClick = { onAnimeClick(anime) })
                        }
                        if (loading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AnimeCard(anime: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.pressScale(onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Line, RoundedCornerShape(16.dp))
        ) {
            NetImage(anime.posterUrl, Modifier.fillMaxSize())
            anime.animeType?.takeIf { it.isNotBlank() }?.let { typeTag ->
                GradientTag(typeTag, Modifier.align(Alignment.TopStart).padding(7.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(anime.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        anime.animeStatus?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(FlowPreview::class)
class AnimeSearchViewModel : ViewModel() {
    private val providerManager = ButacaApp.instance.providers
    val query = MutableStateFlow("")
    private val _results = MutableStateFlow<List<MediaItem>>(emptyList())
    val results: StateFlow<List<MediaItem>> = _results.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        viewModelScope.launch {
            query.debounce(450).distinctUntilChanged().collectLatest { search(it) }
        }
    }

    fun searchNow() = viewModelScope.launch { search(query.value) }

    private suspend fun search(q: String) {
        val clean = q.trim()
        if (clean.length < 2) {
            _results.value = emptyList()
            _error.value = null
            return
        }
        val provider = providerManager.activeAnimeProvider.value
        if (provider == null) {
            _error.value = "No hay proveedor de anime activo"
            return
        }
        _loading.value = true
        _error.value = null
        provider.search(clean)
            .onSuccess {
                _results.value = it
                _loading.value = false
            }
            .onFailure { e ->
                _error.value = e.message ?: "Error al buscar anime"
                _loading.value = false
            }
    }
}

@Composable
fun AnimeSearchScreen(
    onBack: () -> Unit,
    onAnimeClick: (MediaItem) -> Unit,
    vm: AnimeSearchViewModel = viewModel(),
) {
    val q by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (q.isEmpty()) focus.requestFocus() }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain) }
            OutlinedTextField(
                value = q,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.weight(1f).focusRequester(focus),
                placeholder = { Text("Buscar anime...") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (q.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Limpiar") }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    vm.searchNow()
                    keyboard?.hide()
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedContainerColor = Surface1,
                    focusedContainerColor = Surface1,
                ),
            )
        }

        Box(Modifier.weight(1f)) {
            when {
                q.trim().length < 2 -> EmptyView("Escribe al menos 2 letras para buscar anime")
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null -> ErrorView(error!!, onRetry = { vm.searchNow() })
                results.isEmpty() -> EmptyView("Sin resultados para “$q”")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(results, key = { it.url }) { anime ->
                        AnimeCard(anime = anime, onClick = { onAnimeClick(anime) })
                    }
                }
            }
        }
    }
}

@Composable
fun AnimeFavoritesScreen(
    onBack: () -> Unit,
    onAnimeClick: (MediaItem) -> Unit,
) {
    val app = ButacaApp.instance
    val favs by remember {
        combine(app.animeFavorites.favorites, app.providers.activeAnimeProvider) { list, provider ->
            val domain = provider?.baseUrl.orEmpty().substringAfter("://").substringBefore("/")
            if (domain.isBlank()) list
            else list.filter { fav ->
                if (fav.url.startsWith("http")) fav.url.contains(domain, ignoreCase = true)
                else domain.contains("jkanime", ignoreCase = true)
            }
        }
    }.collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain) }
            Text("Favoritos (Anime)", style = MaterialTheme.typography.headlineMedium)
        }
        if (favs.isEmpty()) {
            EmptyView("No tienes animes favoritos en este proveedor todavía")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(favs, key = { it.url }) { fav ->
                    val normalizedUrl = if (fav.url.startsWith("http")) fav.url
                    else "https://jkanime.net/${fav.url.trimStart('/')}"
                    val item = fav.copy(url = normalizedUrl).toMediaItem()
                    AnimeCard(anime = item, onClick = { onAnimeClick(item) })
                }
            }
        }
    }
}

data class AnimeDetailUiState(
    val details: MediaDetails? = null,
    val episodes: List<Episode> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val isFavorite: Boolean = false,
    val selectedEpisode: Episode? = null,
    val loadingSources: Boolean = false,
    val sources: List<VideoSource> = emptyList(),
    val sourcesError: String? = null,
)

class AnimeDetailViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val mal = MalRepository(app)
    private val _state = MutableStateFlow(AnimeDetailUiState(loading = true))
    val state: StateFlow<AnimeDetailUiState> = _state.asStateFlow()
    val watch = app.watch.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private var loadedUrl = ""

    fun load(item: MediaItem, force: Boolean = false) {
        if (loadedUrl == item.url && !force) return
        loadedUrl = item.url
        viewModelScope.launch {
            val isFav = app.animeFavorites.isFavorite(item.url)
            _state.update { it.copy(loading = true, error = null, isFavorite = isFav) }
            val provider = app.providers.activeAnimeProvider.value
            if (provider == null) {
                _state.update { it.copy(loading = false, error = "No hay proveedor de anime activo") }
                return@launch
            }
            provider.getDetails(item.url)
                .onSuccess { details ->
                    _state.update {
                        it.copy(
                            details = details,
                            episodes = details.episodes,
                            loading = false,
                            error = null,
                        )
                    }
                    mal.findAnime(details.title)?.let { info ->
                        _state.update { st ->
                            st.details?.apply {
                                if (rating == null) rating = info.mean
                                if (status.isNullOrBlank()) status = info.status
                            }
                            st.copy(details = st.details)
                        }
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = e.message ?: "Error al cargar detalles") }
                }
        }
    }

    fun toggleFavorite(item: MediaItem) = viewModelScope.launch {
        val d = _state.value.details
        val merged = MediaItem(
            title = d?.title?.ifBlank { item.title } ?: item.title,
            posterUrl = d?.posterUrl?.ifBlank { item.posterUrl } ?: item.posterUrl,
            url = item.url,
            isSeries = d?.isSeries ?: item.isSeries,
        ).apply {
            animeType = item.animeType
            animeStatus = d?.status ?: item.animeStatus
        }
        app.animeFavorites.toggle(merged)
        _state.update { it.copy(isFavorite = app.animeFavorites.isFavorite(item.url)) }
    }

    fun toggleEpisodeWatched(key: String) = viewModelScope.launch {
        app.watch.setWatched(key, watch.value[key]?.watched != true)
    }

    fun openEpisodeSources(ep: Episode) {
        viewModelScope.launch {
            _state.update { it.copy(selectedEpisode = ep, loadingSources = true, sources = emptyList(), sourcesError = null) }
            val provider = app.providers.activeAnimeProvider.value
            if (provider == null) {
                _state.update { it.copy(loadingSources = false, sourcesError = "No hay proveedor activo") }
                return@launch
            }
            provider.getSources(ep.url)
                .onSuccess { list ->
                    _state.update { it.copy(loadingSources = false, sources = list) }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingSources = false, sourcesError = e.message ?: "Error cargando servidores") }
                }
        }
    }

    fun dismissSources() {
        _state.update { it.copy(selectedEpisode = null, loadingSources = false, sources = emptyList(), sourcesError = null) }
    }
}

fun animeWatchKey(animeUrl: String, season: Int, episode: Int): String = "anime:${animeUrl.hashCode()}:$season:$episode"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimeDetailScreen(
    item: MediaItem,
    onBack: () -> Unit,
    onPlay: (Playable) -> Unit,
    vm: AnimeDetailViewModel = viewModel(key = "anime-detail-${item.url}"),
) {
    LaunchedEffect(item.url) { vm.load(item) }
    val state by vm.state.collectAsState()
    val watch by vm.watch.collectAsState()
    val providerCfg by ButacaApp.instance.providers.activeAnimeConfig.collectAsState()
    var synopsisExpanded by remember { mutableStateOf(false) }
    val launchAnimeDownload = rememberDownloadLauncher()

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            state.error != null -> ErrorView(state.error!!, onRetry = { vm.load(item, force = true) })
            state.details != null -> {
                val d = state.details!!
                val displayPoster = d.posterUrl.ifBlank { item.posterUrl }
                val displayBackdrop = d.bannerUrl?.takeIf { it.isNotBlank() } ?: displayPoster
                val firstEp = state.episodes.firstOrNull()

                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Box(Modifier.fillMaxWidth().height(380.dp)) {
                            NetImage(displayBackdrop, Modifier.fillMaxSize())
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(0f to Color.Black.copy(alpha = .35f), 0.5f to Color.Transparent, 0.9f to Bg.copy(alpha = .95f), 1f to Bg)
                                )
                            )
                            Row(
                                Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp).offset(y = 24.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                NetImage(
                                    displayPoster,
                                    Modifier.width(114.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Line, RoundedCornerShape(14.dp)),
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.padding(bottom = 6.dp)) {
                                    Text(
                                        "ANIME",
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 11.dp, vertical = 4.dp),
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = OnAccent, letterSpacing = 1.sp,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(d.title.ifBlank { item.title }, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Spacer(Modifier.height(34.dp))
                    }

                    item {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                d.rating?.let { r ->
                                    if (r > 0) {
                                        Row(
                                            Modifier.clip(RoundedCornerShape(10.dp)).background(Surface2).border(1.dp, Line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("%.1f".format(r), color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                val statusText = when (d.status ?: item.animeStatus) {
                                    "currently_airing" -> "En Emisión"
                                    "finished_airing" -> "Finalizado"
                                    "not_yet_aired" -> "Próximamente"
                                    else -> (d.status ?: item.animeStatus).orEmpty()
                                }
                                if (statusText.isNotBlank()) {
                                    Text(
                                        statusText,
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Surface2).border(1.dp, Line, RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 6.dp),
                                        color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                providerCfg?.name?.let { pName ->
                                    Text(
                                        pName,
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Surface2).border(1.dp, Line, RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 6.dp),
                                        color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                GradientButton(
                                    onClick = { firstEp?.let { vm.openEpisodeSources(it) } },
                                    enabled = firstEp != null,
                                    modifier = Modifier.weight(1f).height(50.dp),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, tint = OnAccent)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (firstEp != null) "Ver episodio ${firstEp.episodeNumber}" else "Sin episodios",
                                        color = OnAccent, fontWeight = FontWeight.Bold,
                                    )
                                }
                                IconButton(
                                    onClick = { vm.toggleFavorite(item) },
                                    modifier = Modifier.size(50.dp).clip(CircleShape).background(Surface2).border(1.dp, Line, CircleShape),
                                ) {
                                    Icon(
                                        if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        "Favorito",
                                        tint = if (state.isFavorite) Accent else TextMain,
                                    )
                                }
                            }

                            if (d.description.isNotBlank()) {
                                Text(
                                    d.description,
                                    color = TextMain.copy(alpha = .85f),
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.animateContentSize().clickable { synopsisExpanded = !synopsisExpanded },
                                )
                            }

                            Text("Episodios (${state.episodes.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 6.dp))
                        }
                    }

                    items(state.episodes, key = { "${it.seasonNumber}_${it.episodeNumber}_${it.url}" }) { ep ->
                        val wk = animeWatchKey(item.url, ep.seasonNumber, ep.episodeNumber)
                        AnimeEpisodeRow(
                            ep = ep,
                            fallbackThumb = displayBackdrop,
                            entry = watch[wk],
                            onToggleWatched = { vm.toggleEpisodeWatched(wk) },
                            onClick = { vm.openEpisodeSources(ep) },
                        )
                    }

                    item { Spacer(Modifier.height(28.dp).navigationBarsPadding()) }
                }
            }
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White) }
    }

    state.selectedEpisode?.let { ep ->
        val d = state.details
        val animeTitle = d?.title?.ifBlank { item.title } ?: item.title
        val poster = d?.posterUrl?.ifBlank { item.posterUrl } ?: item.posterUrl
        AlertDialog(
            onDismissRequest = { vm.dismissSources() },
            containerColor = Surface1,
            titleContentColor = TextMain,
            title = {
                Text(
                    if (ep.name.contains("Episodio", true)) ep.name else "Episodio ${ep.episodeNumber} — Elegir servidor",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                )
            },
            text = {
                when {
                    state.loadingSources -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                    state.sourcesError != null -> Text(state.sourcesError!!, color = Accent)
                    state.sources.isEmpty() -> Text("No se encontraron servidores para este episodio", color = TextMuted)
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.sources.size) { idx ->
                            val src = state.sources[idx]
                            val playType = if (IframeStreamExtractor.isDirectStreamUrl(src.url)) "direct" else "embed"
                            val wk = animeWatchKey(item.url, ep.seasonNumber, ep.episodeNumber)
                            val epLabel = ep.name.ifBlank { "Episodio ${ep.episodeNumber}" }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Surface2)
                                    .border(1.dp, Line, RoundedCornerShape(12.dp))
                                    .clickable {
                                        vm.dismissSources()
                                        onPlay(
                                            Playable(
                                                url = src.url,
                                                type = playType,
                                                title = "$animeTitle · T${ep.seasonNumber} E${ep.episodeNumber}",
                                                key = wk,
                                                headers = src.headers,
                                                continueMeta = ContinueWatchingMeta(
                                                    slug = "anime:${item.url}",
                                                    sourceKind = "anime",
                                                    providerId = providerCfg?.id.orEmpty(),
                                                    contentUrl = item.url,
                                                    title = animeTitle,
                                                    poster = poster,
                                                    type = "anime",
                                                    season = ep.seasonNumber,
                                                    episode = ep.episodeNumber,
                                                    episodeTitle = epLabel,
                                                    serverName = src.name,
                                                    serverLink = src.url,
                                                    serverType = playType,
                                                    headers = src.headers,
                                                    watchKey = wk,
                                                ),
                                            )
                                        )
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Accent, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(src.name.ifBlank { "Servidor ${idx + 1}" }, color = TextMain, fontWeight = FontWeight.SemiBold)
                                    if (src.quality.isNotBlank() && !src.quality.equals("Auto", true)) {
                                        Text(src.quality, color = TextMuted, fontSize = 12.sp)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        vm.dismissSources()
                                        launchAnimeDownload(
                                            PendingDownload(
                                                playable = Playable(
                                                    url = src.url,
                                                    type = playType,
                                                    title = "$animeTitle · T${ep.seasonNumber} E${ep.episodeNumber}",
                                                    key = wk,
                                                    headers = src.headers,
                                                ),
                                                poster = poster,
                                                season = ep.seasonNumber,
                                                episode = ep.episodeNumber,
                                                episodeTitle = epLabel,
                                            )
                                        )
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Filled.Download, "Descargar", tint = Accent, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { vm.dismissSources() }) {
                    Text("Cerrar", color = TextMuted)
                }
            },
        )
    }
}

@Composable
private fun AnimeEpisodeRow(
    ep: Episode,
    fallbackThumb: String,
    entry: WatchEntry?,
    onToggleWatched: () -> Unit,
    onClick: () -> Unit,
) {
    val watched = entry?.watched == true
    val partial = entry?.inProgress == true
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(124.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            NetImage(ep.image?.takeIf { it.isNotBlank() } ?: fallbackThumb, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (watched) .55f else .3f)))
            Icon(
                if (watched) Icons.Filled.Replay else Icons.Filled.PlayCircle,
                null,
                tint = Color.White.copy(alpha = .95f),
                modifier = Modifier.align(Alignment.Center).size(30.dp),
            )
            if (watched) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Check, "Visto", tint = OnAccent, modifier = Modifier.size(13.dp)) }
            }
            if (watched || partial) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if (watched) 1f else entry!!.fraction.coerceAtLeast(.04f)).background(Accent))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (ep.name.contains("Episodio", true)) ep.name else "Episodio ${ep.episodeNumber} · ${ep.name}".trimEnd(' ', '·'),
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (watched) TextMuted else TextMain,
            )
            when {
                watched -> Text("Visto", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                partial -> Text("Quedan ${entry!!.remainingMin} min", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                ep.seasonNumber > 1 -> Text("Temporada ${ep.seasonNumber}", color = TextMuted, fontSize = 12.sp)
            }
        }
        IconButton(onClick = onToggleWatched) {
            Icon(
                if (watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                if (watched) "Marcar como no visto" else "Marcar como visto",
                tint = if (watched) Accent else TextMuted.copy(alpha = .7f),
            )
        }
    }
}
