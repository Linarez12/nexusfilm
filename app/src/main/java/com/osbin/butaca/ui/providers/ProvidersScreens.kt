package com.osbin.butaca.ui.providers

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.R
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.ProviderMediaCard
import com.osbin.butaca.ui.components.ProviderSectionRow
import com.osbin.butaca.ui.components.SkeletonBox
import com.osbin.butaca.ui.components.SkeletonRow
import com.osbin.butaca.ui.components.greeting
import com.osbin.butaca.ui.components.pressScale
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Accent2
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Jakarta
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

class ProvidersViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val manager = app.providers

    val activeConfig = manager.activeContentConfig
    val contentProviders: StateFlow<List<ProviderConfig>> = manager.providers
        .map { list -> list.filter { it.type == ProviderManager.TYPE_CONTENT && !it.isBuiltIn } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var loadedKey: String? = null

    init {
        viewModelScope.launch {
            manager.activeContentProvider.collect { provider ->
                if (provider == null) {
                    loadedKey = null
                    _items.value = emptyList()
                    _loading.value = false
                    _error.value = null
                } else {
                    val key = manager.activeContentConfig.value?.id ?: provider.name
                    if (key != loadedKey || _items.value.isEmpty()) {
                        loadedKey = key
                        fetchHomepage(pull = false)
                    }
                }
            }
        }
    }

    fun selectProvider(id: String) = viewModelScope.launch {
        _error.value = null
        _loading.value = true
        manager.activateOnly(id).onFailure {
            _loading.value = false
            _error.value = it.message ?: "No se pudo activar el proveedor"
        }
    }

    fun fetchHomepage(pull: Boolean = false) = viewModelScope.launch {
        val provider = manager.activeContentProvider.value ?: return@launch
        if (pull) _refreshing.value = true else _loading.value = true
        _error.value = null
        provider.getHomepage()
            .onSuccess { list ->
                _items.value = list.distinctBy { it.url }
                _loading.value = false
            }
            .onFailure { e ->
                _error.value = e.message ?: "No se pudo cargar contenido del proveedor"
                _loading.value = false
            }
        _refreshing.value = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(
    onItem: (MediaItem, String) -> Unit,
    onMore: (title: String, kind: String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onJoinParty: (com.osbin.butaca.data.party.PartyMeta) -> Unit = {},
    vm: ProvidersViewModel = viewModel(),
) {
    val items by vm.items.collectAsState()
    val loading by vm.loading.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val error by vm.error.collectAsState()
    val providers by vm.contentProviders.collectAsState()
    val activeConfig by vm.activeConfig.collectAsState()

    val listState = rememberLazyListState()
    val hasActive = activeConfig != null && activeConfig!!.isActive
    val headerSolid by remember(hasActive, items.size) {
        derivedStateOf {
            !hasActive || items.isEmpty() || listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 400
        }
    }

    val heroItems = remember(items) { items.take(5) }
    val topItems = remember(items) { items.take(10) }
    val movies = remember(items) { items.filter { !it.isSeries } }
    val series = remember(items) { items.filter { it.isSeries } }
    val providerId = activeConfig?.id.orEmpty()

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            !hasActive -> {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().padding(top = 72.dp, start = 16.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ProviderWelcomeCard(
                        providers = providers,
                        activeId = null,
                        subtitle = "Selecciona un proveedor para explorar su catálogo",
                        onSelect = vm::selectProvider,
                    )
                    if (providers.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface1)
                                .border(1.dp, Line, RoundedCornerShape(22.dp)).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Ningún proveedor activo", style = MaterialTheme.typography.titleMedium, color = TextMain)
                            Text(
                                "WordPress es tu fuente principal. Aquí puedes activar cualquiera de tus proveedores cuando quieras.",
                                color = TextMuted,
                                fontSize = 13.sp,
                            )
                            GradientButton(onClick = { vm.selectProvider(providers.first().id) }) {
                                Text("Activar ${providers.first().name}", color = OnAccent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            items.isEmpty() && loading -> Column(Modifier.statusBarsPadding().padding(top = 64.dp)) {
                SkeletonBox(Modifier.fillMaxWidth().height(400.dp).padding(16.dp))
                repeat(2) { SkeletonRow() }
            }
            items.isEmpty() && error != null -> {
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp)) {
                    ProviderWelcomeCard(
                        providers = providers,
                        activeId = activeConfig?.id,
                        subtitle = activeConfig?.name ?: "Proveedores",
                        onSelect = vm::selectProvider,
                    )
                    ErrorView(error!!, onRetry = { vm.fetchHomepage() })
                }
            }
            else -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.fetchHomepage(pull = true) }) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (heroItems.isNotEmpty()) {
                        item {
                            ProviderHeroPager(
                                items = heroItems,
                                onItem = { onItem(it, providerId) },
                            )
                        }
                    } else {
                        item { Spacer(Modifier.statusBarsPadding().height(64.dp)) }
                    }
                    item {
                        ProviderWelcomeCard(
                            providers = providers,
                            activeId = activeConfig?.id,
                            subtitle = "Catálogo del ${activeConfig?.name ?: "Proveedor"}",
                            onSelect = vm::selectProvider,
                        )
                    }
                    if (topItems.isNotEmpty()) {
                        item {
                            ProviderTop10Row(
                                items = topItems,
                                onItem = { onItem(it, providerId) },
                            )
                        }
                    }
                    if (movies.isNotEmpty()) {
                        item {
                            ProviderSectionRow(
                                title = "Películas",
                                items = movies.take(20),
                                onItem = { onItem(it, providerId) },
                                onMore = { onMore("Películas", "movies") },
                            )
                        }
                    }
                    if (series.isNotEmpty()) {
                        item {
                            ProviderSectionRow(
                                title = "Series",
                                items = series.take(20),
                                onItem = { onItem(it, providerId) },
                                onMore = { onMore("Series", "series") },
                            )
                        }
                    }
                    if (movies.isEmpty() && series.isEmpty() && items.isNotEmpty()) {
                        item {
                            ProviderSectionRow(
                                title = "Catálogo",
                                items = items,
                                onItem = { onItem(it, providerId) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
                }
            }
        }

        // Barra superior flotante igual que en Inicio
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    if (headerSolid) Brush.verticalGradient(listOf(Bg.copy(alpha = .97f), Bg.copy(alpha = .97f)))
                    else Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Transparent))
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.logo_app),
                contentDescription = "NexusFilm",
                modifier = Modifier.size(38.dp),
            )
            Spacer(Modifier.width(8.dp))
            val barContent = if (headerSolid) TextMain else Color.White
            Text("Proveedores", fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = barContent, modifier = Modifier.weight(1f))
            var joinOpen by remember { mutableStateOf(false) }
            IconButton(onClick = { joinOpen = true }) { Icon(Icons.Filled.Groups, "Unirse a un party", tint = barContent) }
            if (joinOpen) {
                com.osbin.butaca.ui.party.JoinPartyDialog(
                    onDismiss = { joinOpen = false },
                    onJoined = { m -> joinOpen = false; onJoinParty(m) },
                )
            }
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Buscar en proveedores", tint = barContent) }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = barContent) }
        }
    }
}

@Composable
private fun ProviderWelcomeCard(
    providers: List<ProviderConfig>,
    activeId: String?,
    subtitle: String,
    onSelect: (String) -> Unit,
) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(Accent.copy(alpha = .16f), Accent2.copy(alpha = .07f), Color.Transparent)
                )
            )
            .border(1.dp, Line, RoundedCornerShape(24.dp))
            .padding(vertical = 16.dp),
    ) {
        Text("${greeting()} 👋", color = TextMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp))
        Text(subtitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 18.dp))
        if (providers.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                itemsIndexed(providers, key = { _, p -> p.id }) { _, cfg ->
                    val selected = cfg.id == activeId && cfg.isActive
                    Text(
                        cfg.name,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) AccentGradient else SolidColor(Surface2))
                            .border(1.dp, Line, RoundedCornerShape(50))
                            .pressScale { onSelect(cfg.id) }
                            .padding(horizontal = 15.dp, vertical = 8.dp),
                        color = if (selected) OnAccent else TextMain,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProviderHeroPager(
    items: List<MediaItem>,
    onItem: (MediaItem) -> Unit,
) {
    val pager = rememberPagerState { items.size }
    LaunchedEffect(pager.currentPage, pager.isScrollInProgress) {
        if (items.size > 1 && !pager.isScrollInProgress) {
            delay(6000)
            pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }
    Box(Modifier.fillMaxWidth().height(540.dp)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            val offset = (pager.currentPage - page + pager.currentPageOffsetFraction)
            Box(Modifier.fillMaxSize()) {
                NetImage(
                    item.posterUrl,
                    Modifier.fillMaxSize().graphicsLayer {
                        translationX = offset * size.width * 0.4f
                        alpha = 1f - offset.absoluteValue.coerceIn(0f, 1f) * 0.5f
                    },
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .3f),
                            0.45f to Color.Transparent,
                            0.75f to Bg.copy(alpha = .88f),
                            1f to Bg,
                        )
                    )
                )
                Column(
                    Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        if (item.isSeries) "SERIE" else "PELÍCULA",
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 11.dp, vertical = 4.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = OnAccent, letterSpacing = 1.sp,
                    )
                    Text(item.title, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    GradientButton(onClick = { onItem(item) }) {
                        Icon(Icons.Filled.PlayArrow, null, tint = OnAccent)
                        Spacer(Modifier.width(6.dp))
                        Text("Ver ahora", color = OnAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(items.size) { i ->
                val active = i == pager.currentPage
                Box(
                    Modifier
                        .height(6.dp)
                        .width(if (active) 22.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (active) AccentGradient else SolidColor(Color.White.copy(alpha = .3f)))
                )
            }
        }
    }
}

@Composable
private fun ProviderTop10Row(items: List<MediaItem>, onItem: (MediaItem) -> Unit) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(
            "🔥 Top 10 del proveedor",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.url }) { i, item ->
                Box {
                    Text(
                        "${i + 1}",
                        style = TextStyle(
                            fontFamily = Jakarta,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 112.sp,
                            lineHeight = 112.sp,
                            letterSpacing = (-6).sp,
                            brush = AccentGradient,
                            drawStyle = Stroke(width = 7f),
                        ),
                        modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 22.dp),
                    )
                    ProviderMediaCard(
                        item = item,
                        onClick = { onItem(item) },
                        width = 118.dp,
                        modifier = Modifier.padding(start = 52.dp, end = 6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(FlowPreview::class)
class ProviderSearchViewModel : ViewModel() {
    private val manager = ButacaApp.instance.providers
    val activeConfig = manager.activeContentConfig
    val contentProviders: StateFlow<List<ProviderConfig>> = manager.providers
        .map { list -> list.filter { it.type == ProviderManager.TYPE_CONTENT && !it.isBuiltIn } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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

    fun switchProvider(id: String) = viewModelScope.launch {
        _error.value = null
        manager.activateOnly(id).onSuccess {
            if (query.value.trim().length >= 2) search(query.value)
        }.onFailure {
            _error.value = it.message ?: "No se pudo activar el proveedor"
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
        val provider = manager.activeContentProvider.value
        if (provider == null) {
            _error.value = "Activa un proveedor para buscar"
            return
        }
        _loading.value = true
        _error.value = null
        provider.search(clean)
            .onSuccess {
                _results.value = it
                _loading.value = false
            }
            .onFailure {
                _error.value = it.message ?: "Error al buscar"
                _loading.value = false
            }
    }
}

@Composable
fun ProviderSearchScreen(
    onBack: () -> Unit,
    onItem: (MediaItem, String) -> Unit,
    vm: ProviderSearchViewModel = viewModel(),
) {
    val q by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val providers by vm.contentProviders.collectAsState()
    val activeConfig by vm.activeConfig.collectAsState()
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
                placeholder = { Text("Buscar en proveedores...") },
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

        if (providers.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(providers, key = { _, c -> c.id }) { _, cfg ->
                    FilterChip(
                        selected = activeConfig?.id == cfg.id && cfg.isActive,
                        onClick = { vm.switchProvider(cfg.id) },
                        label = { Text(cfg.name) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = OnAccent),
                    )
                }
            }
        }

        Box(Modifier.weight(1f)) {
            val pid = activeConfig?.id.orEmpty()
            when {
                activeConfig == null && providers.isNotEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("Activa un proveedor para buscar", color = TextMuted)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { vm.switchProvider(providers.first().id) }) {
                            Text("Activar ${providers.first().name}")
                        }
                    }
                }
                q.trim().length < 2 -> EmptyView("Escribe al menos 2 letras para buscar en ${activeConfig?.name ?: "proveedores"}")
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
                    items(results, key = { it.url }) { item ->
                        ProviderMediaCard(item = item, onClick = { onItem(item, pid) }, width = null)
                    }
                }
            }
        }
    }
}

class ProviderCategoryViewModel : ViewModel() {
    private val manager = ButacaApp.instance.providers
    val activeConfig = manager.activeContentConfig
    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var page = 1
    private var endReached = false
    private var initializedKind: String? = null

    fun init(kind: String) {
        if (initializedKind == kind) return
        initializedKind = kind
        page = 1
        endReached = false
        _items.value = emptyList()
        loadMore(kind)
    }

    fun loadMore(kind: String) {
        val provider = manager.activeContentProvider.value ?: return
        if (_loading.value || endReached) return
        viewModelScope.launch {
            _loading.value = true
            _error.value = null
            val categoryQuery = when (kind) {
                "movies" -> "movies"
                "series" -> "series"
                else -> "all"
            }
            val result = provider.getContentByCategory(categoryQuery, page)
            val list = result.getOrNull().orEmpty()
            val filtered = when (kind) {
                "movies" -> list.filter { !it.isSeries }
                "series" -> list.filter { it.isSeries }
                else -> list
            }
            if (filtered.isNotEmpty()) {
                _items.value = (_items.value + filtered).distinctBy { it.url }
                page++
                _loading.value = false
                return@launch
            }
            if (page == 1) {
                // Respaldo con getHomepage si el proveedor no pagina esa categoría
                provider.getHomepage()
                    .onSuccess { home ->
                        val fallback = when (kind) {
                            "movies" -> home.filter { !it.isSeries }
                            "series" -> home.filter { it.isSeries }
                            else -> home
                        }
                        _items.value = fallback.distinctBy { it.url }
                        endReached = true
                        _loading.value = false
                    }
                    .onFailure { e ->
                        _error.value = e.message ?: "Error cargando catálogo"
                        _loading.value = false
                    }
            } else {
                endReached = true
                _loading.value = false
            }
        }
    }
}

@Composable
fun ProviderCategoryScreen(
    title: String,
    kind: String,
    onBack: () -> Unit,
    onItem: (MediaItem, String) -> Unit,
    vm: ProviderCategoryViewModel = viewModel(key = "prov-cat-$kind"),
) {
    LaunchedEffect(kind) { vm.init(kind) }
    val items by vm.items.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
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
        if (nearEnd && items.isNotEmpty()) vm.loadMore(kind)
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain) }
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        }
        Box(Modifier.weight(1f)) {
            val pid = activeConfig?.id.orEmpty()
            when {
                items.isEmpty() && loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                items.isEmpty() && error != null -> ErrorView(error!!, onRetry = { vm.loadMore(kind) })
                items.isEmpty() -> EmptyView("Sin elementos disponibles")
                else -> LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(108.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(items, key = { it.url }) { item ->
                        ProviderMediaCard(item = item, onClick = { onItem(item, pid) }, width = null)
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
