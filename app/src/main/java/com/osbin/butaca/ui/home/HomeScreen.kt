package com.osbin.butaca.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ContinueWatchingEntry
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.availability.AvailabilityRecord
import com.osbin.butaca.data.availability.SyncPhase
import com.osbin.butaca.data.tmdb.TmdbGenre
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.components.ContinueWatchingOptionsDialog
import com.osbin.butaca.ui.components.ContinueWatchingRow
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.SkeletonBox
import com.osbin.butaca.ui.components.SkeletonRow
import com.osbin.butaca.ui.components.TmdbCatalogCard
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.components.TmdbHomeFeed
import com.osbin.butaca.ui.components.TmdbHomeSection
import com.osbin.butaca.ui.components.TmdbHomeSectionType
import com.osbin.butaca.ui.components.TmdbSectionRow
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.components.toCatalogCard
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.ui.tv.TvMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.absoluteValue

class HomeViewModel(
    private val tmdbProvider: () -> TmdbRepository = { ButacaApp.instance.tmdb },
    private val appProvider: () -> ButacaApp? = { if (ButacaApp.isInitialized()) ButacaApp.instance else null },
    private val availabilityProvider: () -> AvailabilityIndexStore? = { appProvider()?.availabilityIndex },
    private val activeProvidersProvider: suspend () -> Set<String> = {
        appProvider()?.providers?.enabledContentConfigsSorted()?.map { it.id }?.toSet()
            ?: setOf(ProviderManager.ID_WORDPRESS)
    },
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<TmdbHomeFeed>>(UiState.Loading)
    val state: StateFlow<UiState<TmdbHomeFeed>> = _state
    val refreshing = MutableStateFlow(false)
    val isOfflineStale = MutableStateFlow(false)
    val continueWatching: StateFlow<List<ContinueWatchingEntry>> =
        appProvider()?.continueWatching?.entries?.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
            ?: MutableStateFlow(emptyList())
    val genres = MutableStateFlow<List<TmdbGenre>>(emptyList())
    private var verifyJob: Job? = null

    init {
        load()
        loadGenres()
        observeAvailabilityUpdates()
    }

    private fun observeAvailabilityUpdates() {
        val store = availabilityProvider() ?: return
        viewModelScope.launch {
            store.snapshot.collect { snap ->
                isOfflineStale.value = snap.syncPhase == SyncPhase.OFFLINE_STALE
                if (snap.records.isNotEmpty() && _state.value is UiState.Success) {
                    refreshFromAvailability(snap.records.values.toList())
                }
            }
        }
    }

    private suspend fun refreshFromAvailability(records: List<AvailabilityRecord>) {
        val activeIds = runCatching { activeProvidersProvider() }.getOrDefault(emptySet())
        val available = records.filter { it.isAvailableFor(activeIds) }
        if (available.isEmpty()) return
        val currentFeed = (_state.value as? UiState.Success)?.data ?: return
        val store = availabilityProvider()
        val availableKeys = available.map { it.stableKey }.toSet()
        val unavailableKeys = records
            .filter { store?.isKnownUnavailable(it.mediaType, it.tmdbId, activeIds) == true }
            .map { it.stableKey }
            .toSet()

        val availableTvCards = available
            .filter { it.mediaType == TmdbMediaType.TV }
            .sortedByDescending { it.lastCheckedMs }
            .map { it.toCatalogCard() }

        val filteredSections = currentFeed.sections.map { sec ->
            val kept = sec.items.filter { it.stableKey !in unavailableKeys }
            val enriched = if (sec.sectionType == TmdbHomeSectionType.POPULAR_TV || sec.sectionType == TmdbHomeSectionType.ON_THE_AIR_TV) {
                (availableTvCards + kept).distinctBy { it.stableKey }
            } else {
                kept
            }
            sec.copy(items = enriched)
        }.filter { it.items.isNotEmpty() }

        val finalSections = if (filteredSections.isNotEmpty()) {
            filteredSections
        } else {
            buildSectionsFromIndex(available)
        }
        val finalHero = currentFeed.hero
            .filter { it.stableKey !in unavailableKeys }
            .ifEmpty { available.sortedByDescending { !it.backdropUrl.isNullOrBlank() }.take(5).map { it.toCatalogCard() } }

        _state.value = UiState.Success(TmdbHomeFeed(hero = finalHero, sections = finalSections))
    }

    private fun buildSectionsFromIndex(available: List<AvailabilityRecord>): List<TmdbHomeSection> {
        val movies = available.filter { it.mediaType == TmdbMediaType.MOVIE }.map { it.toCatalogCard() }
        val series = available.filter { it.mediaType == TmdbMediaType.TV }.map { it.toCatalogCard() }
        val recent = available.sortedByDescending { it.lastCheckedMs }.map { it.toCatalogCard() }
        return buildList {
            if (recent.isNotEmpty()) add(TmdbHomeSection(TmdbHomeSectionType.TRENDING_ALL, "Disponibles ahora", recent))
            if (movies.isNotEmpty()) add(TmdbHomeSection(TmdbHomeSectionType.POPULAR_MOVIES, TmdbHomeSectionType.POPULAR_MOVIES.title, movies))
            if (series.isNotEmpty()) add(TmdbHomeSection(TmdbHomeSectionType.POPULAR_TV, TmdbHomeSectionType.POPULAR_TV.title, series))
        }
    }

    private fun loadGenres() = viewModelScope.launch {
        tmdbProvider().getMovieGenres()
            .onSuccess { list -> genres.value = list }
    }

    fun load(pull: Boolean = false) = viewModelScope.launch {
        if (pull) {
            refreshing.value = true
            appProvider()?.let { app ->
                viewModelScope.launch { runCatching { app.syncEngine.syncOnce(force = false) } }
            }
        } else if (_state.value !is UiState.Success) {
            _state.value = UiState.Loading
        }
        val repo = tmdbProvider()
        val store = availabilityProvider()
        val activeIds = runCatching { activeProvidersProvider() }.getOrDefault(emptySet())
        val indexedRecords = store?.snapshot?.value?.records?.values?.toList().orEmpty()
        val availableIndexKeys = indexedRecords.filter { it.isAvailableFor(activeIds) }.map { it.stableKey }.toSet()
        val unavailableIndexKeys = indexedRecords
            .filter { store?.isKnownUnavailable(it.mediaType, it.tmdbId, activeIds) == true }
            .map { it.stableKey }
            .toSet()

        fun filterCards(cards: List<TmdbCatalogCard>): List<TmdbCatalogCard> =
            cards.filter { it.stableKey !in unavailableIndexKeys }
        val result = runCatching {
            coroutineScope {
                val trendingMoviesDef = async { repo.getTrendingMovies() }
                val trendingTvDef = async { repo.getTrendingTv() }
                val popularMoviesDef = async { repo.getPopularMovies() }
                val popularTvDef = async { repo.getPopularTv() }
                val topRatedMoviesDef = async { repo.getTopRatedMovies() }
                val recentMoviesDef = async { repo.getNowPlayingMovies() }
                val onTheAirTvDef = async { repo.getOnTheAirTv() }

                val trendingMoviesRes = trendingMoviesDef.await()
                val trendingTvRes = trendingTvDef.await()
                val popularMoviesRes = popularMoviesDef.await()
                val popularTvRes = popularTvDef.await()
                val topRatedMoviesRes = topRatedMoviesDef.await()
                val recentMoviesRes = recentMoviesDef.await()
                val onTheAirTvRes = onTheAirTvDef.await()

                val allResults = listOf(
                    trendingMoviesRes,
                    trendingTvRes,
                    popularMoviesRes,
                    popularTvRes,
                    topRatedMoviesRes,
                    recentMoviesRes,
                    onTheAirTvRes,
                )
                if (allResults.all { it.isFailure }) {
                    throw allResults.firstNotNullOf { it.exceptionOrNull() }
                }

                val indexAvailable = indexedRecords.filter { it.isAvailableFor(activeIds) }
                val availableMoviesCards = indexAvailable
                    .filter { it.mediaType == TmdbMediaType.MOVIE }
                    .sortedByDescending { it.lastCheckedMs }
                    .map { it.toCatalogCard() }
                val availableTvCards = indexAvailable
                    .filter { it.mediaType == TmdbMediaType.TV }
                    .sortedByDescending { it.lastCheckedMs }
                    .map { it.toCatalogCard() }

                val trendingMovies = filterCards(trendingMoviesRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() })
                val trendingTv = (availableTvCards + filterCards(trendingTvRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() }))
                    .distinctBy { it.stableKey }
                val trendingAll = interleaveDistinct(trendingMovies, trendingTv)

                val popularMovies = filterCards(popularMoviesRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() })
                val popularTv = (availableTvCards + filterCards(popularTvRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() }))
                    .distinctBy { it.stableKey }
                val topRatedMovies = filterCards(topRatedMoviesRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() })
                val recentMovies = (availableMoviesCards + filterCards(recentMoviesRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() }))
                    .distinctBy { it.stableKey }
                val onTheAirTv = (availableTvCards + filterCards(onTheAirTvRes.getOrNull()?.items.orEmpty().map { it.toCatalogCard() }))
                    .distinctBy { it.stableKey }

                val heroCandidates = trendingAll
                    .ifEmpty { popularMovies }
                    .ifEmpty { popularTv }
                    .ifEmpty { indexAvailable.map { it.toCatalogCard() } }
                val hero = heroCandidates
                    .sortedByDescending { !it.backdropUrl.isNullOrBlank() }
                    .take(5)

                val sections = buildList {
                    if (trendingAll.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.TRENDING_ALL, TmdbHomeSectionType.TRENDING_ALL.title, trendingAll))
                    }
                    if (popularMovies.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.POPULAR_MOVIES, TmdbHomeSectionType.POPULAR_MOVIES.title, popularMovies))
                    }
                    if (popularTv.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.POPULAR_TV, TmdbHomeSectionType.POPULAR_TV.title, popularTv))
                    }
                    if (topRatedMovies.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.TOP_RATED_MOVIES, TmdbHomeSectionType.TOP_RATED_MOVIES.title, topRatedMovies))
                    }
                    if (recentMovies.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.UPCOMING_MOVIES, TmdbHomeSectionType.UPCOMING_MOVIES.title, recentMovies))
                    }
                    if (onTheAirTv.isNotEmpty()) {
                        add(TmdbHomeSection(TmdbHomeSectionType.ON_THE_AIR_TV, TmdbHomeSectionType.ON_THE_AIR_TV.title, onTheAirTv))
                    }
                }.ifEmpty { buildSectionsFromIndex(indexAvailable) }
                TmdbHomeFeed(hero = hero, sections = sections)
            }
        }
        _state.value = result.fold(
            onSuccess = { feed ->
                val toVerify = (feed.hero + feed.sections.flatMap { it.items })
                    .distinctBy { it.stableKey }
                verifyFeedInBackground(toVerify)
                UiState.Success(feed)
            },
            onFailure = { if (_state.value is UiState.Success && pull) _state.value else UiState.Error(it.friendly()) },
        )
        refreshing.value = false
        pruneDeleted()
    }

    private fun verifyFeedInBackground(cards: List<TmdbCatalogCard>) {
        val app = appProvider() ?: return
        val store = availabilityProvider() ?: return
        val unverified = cards
            .filter { (it.mediaType == TmdbMediaType.MOVIE || it.mediaType == TmdbMediaType.TV) && store.getRecord(it.mediaType, it.tmdbId) == null }
            .take(40)
        if (unverified.isEmpty()) return

        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            val limiter = Semaphore(4)
            coroutineScope {
                unverified.map { card ->
                    async {
                        limiter.withPermit {
                            runCatching {
                                app.syncEngine.verifyAndIndexTmdbItem(
                                    tmdbId = card.tmdbId,
                                    mediaType = card.mediaType,
                                    title = card.title,
                                    posterUrl = card.posterUrl,
                                    backdropUrl = card.backdropUrl,
                                    releaseYear = card.year,
                                    rating = card.rating,
                                    overview = card.overview,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Si borraste títulos en WordPress, también se van de Mi lista y Seguir viendo */
    private suspend fun pruneDeleted() {
        val app = appProvider() ?: return
        val favIds = app.favorites.favorites.first().map { it.id }
        val wpContinueIds = continueWatching.value.filter { it.sourceKind == "wp" && it.wpId > 0 }.map { it.wpId }
        val local = (favIds + wpContinueIds).toSet()
        if (local.isEmpty()) return
        runCatching { app.api.exists(local.joinToString(",")) }
            .onSuccess {
                val existing = it.ids.toSet()
                app.favorites.retainOnly(existing, local)
                app.continueWatching.retainOnlyWordPress(existing, local)
            }
    }

    fun deleteContinueWatching(slug: String) = viewModelScope.launch {
        appProvider()?.continueWatching?.remove(slug)
    }

    private fun interleaveDistinct(
        first: List<TmdbCatalogCard>,
        second: List<TmdbCatalogCard>,
    ): List<TmdbCatalogCard> {
        val out = ArrayList<TmdbCatalogCard>(first.size + second.size)
        val seen = HashSet<String>()
        val max = maxOf(first.size, second.size)
        for (i in 0 until max) {
            if (i < first.size && seen.add(first[i].stableKey)) out.add(first[i])
            if (i < second.size && seen.add(second[i].stableKey)) out.add(second[i])
        }
        return out
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onItem: (ItemSummary) -> Unit,
    onProviderItem: (MediaItem, String) -> Unit = { _, _ -> },
    onAnimeItem: (MediaItem) -> Unit = {},
    onPlay: (Playable) -> Unit = {},
    onTmdbItem: (TmdbContentRef) -> Unit = {},
    onTmdbSection: (TmdbHomeSection) -> Unit = {},
    onTmdbGenre: (TmdbGenre) -> Unit = {},
    onSearch: () -> Unit,
    onDownloads: () -> Unit = {},
    onSettings: () -> Unit = {},
    onJoinParty: (com.osbin.butaca.data.party.PartyMeta) -> Unit = {},
    onOpenTv: (TvMode) -> Unit = {},
    vm: HomeViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val continueList by vm.continueWatching.collectAsState()
    val genres by vm.genres.collectAsState()
    val listState = rememberLazyListState()
    val headerSolid by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 400 } }
    var selectedContinue by remember { mutableStateOf<ContinueWatchingEntry?>(null) }

    fun openContinueDetails(entry: ContinueWatchingEntry) {
        when (entry.sourceKind) {
            "anime" -> onAnimeItem(
                MediaItem(title = entry.title, posterUrl = entry.poster, url = entry.contentUrl, isSeries = true)
            )
            "provider" -> onProviderItem(
                MediaItem(title = entry.title, posterUrl = entry.poster, url = entry.contentUrl, isSeries = entry.isSeriesLike),
                entry.providerId,
            )
            else -> if (entry.wpId > 0) {
                onItem(ItemSummary(id = entry.wpId, type = entry.type, title = entry.title, poster = entry.poster))
            }
        }
    }

    fun playContinueEntry(entry: ContinueWatchingEntry) {
        if (entry.serverLink.isBlank()) {
            openContinueDetails(entry)
            return
        }
        val titleWithEp = if (entry.isSeriesLike && entry.episode != null) {
            "${entry.title} · T${entry.season ?: 1} E${entry.episode}"
        } else {
            entry.title
        }
        onPlay(
            Playable(
                url = entry.serverLink,
                type = entry.serverType.ifBlank { "embed" },
                title = titleWithEp,
                key = entry.watchKey,
                headers = entry.headers,
                resumePositionMs = entry.lastPositionMs,
                continueMeta = ContinueWatchingMeta(
                    slug = entry.slug,
                    sourceKind = entry.sourceKind,
                    wpId = entry.wpId,
                    providerId = entry.providerId,
                    contentUrl = entry.contentUrl,
                    title = entry.title,
                    poster = entry.poster,
                    type = entry.type,
                    season = entry.season,
                    episode = entry.episode,
                    episodeTitle = entry.episodeTitle,
                    serverName = entry.serverName,
                    serverLink = entry.serverLink,
                    serverType = entry.serverType,
                    headers = entry.headers,
                    watchKey = entry.watchKey,
                ),
            )
        )
    }

    selectedContinue?.let { entry ->
        ContinueWatchingOptionsDialog(
            entry = entry,
            onDismiss = { selectedContinue = null },
            onPlay = {
                val target = entry
                selectedContinue = null
                playContinueEntry(target)
            },
            onGoToDetails = {
                val target = entry
                selectedContinue = null
                openContinueDetails(target)
            },
            onDelete = {
                val slug = entry.slug
                selectedContinue = null
                vm.deleteContinueWatching(slug)
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (val s = state) {
            is UiState.Loading -> Column(Modifier.statusBarsPadding()) {
                SkeletonBox(Modifier.fillMaxWidth().height(420.dp).padding(16.dp))
                repeat(2) { SkeletonRow() }
            }
            is UiState.Error -> ErrorView(s.message, onRetry = { vm.load() })
            is UiState.Success -> PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.load(pull = true) }) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (s.data.hero.isNotEmpty()) item {
                        TmdbHeroPager(
                            items = s.data.hero,
                            onItem = onTmdbItem,
                        )
                    }
                    if (genres.isNotEmpty()) item {
                        TmdbWelcomeCard(genres = genres, onGenre = onTmdbGenre)
                    }
                    item {
                        LiveTvSportsRow(
                            onLiveTv = { onOpenTv(TvMode.LiveTv) },
                            onSports = { onOpenTv(TvMode.Sports) },
                        )
                    }
                    if (continueList.isNotEmpty()) item {
                        ContinueWatchingRow(
                            entries = continueList,
                            onClick = ::playContinueEntry,
                            onOptions = { selectedContinue = it },
                        )
                    }
                    if (s.data.hero.isEmpty() && s.data.sections.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().height(260.dp)) {
                                EmptyView("No hay contenido disponible en TMDB")
                            }
                        }
                    } else {
                        items(s.data.sections, key = { it.sectionType.key }) { sec ->
                            TmdbSectionRow(
                                title = sec.title,
                                items = sec.items,
                                onItem = onTmdbItem,
                                onMore = { onTmdbSection(sec) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
                }
            }
        }

        // Barra superior flotante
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
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.osbin.butaca.R.drawable.logo_app),
                contentDescription = "NexusFilm",
                modifier = Modifier.size(38.dp),
            )
            Spacer(Modifier.width(8.dp))
            val barContent = if (headerSolid) TextMain else Color.White
            Text("NexusFilm", fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = barContent, modifier = Modifier.weight(1f))
            var joinOpen by remember { mutableStateOf(false) }
            IconButton(onClick = { joinOpen = true }) { Icon(Icons.Filled.Groups, "Unirse a un party", tint = barContent) }
            if (joinOpen) com.osbin.butaca.ui.party.JoinPartyDialog(
                onDismiss = { joinOpen = false },
                onJoined = { m -> joinOpen = false; onJoinParty(m) },
            )
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Buscar", tint = barContent) }
            IconButton(onClick = onDownloads) { Icon(Icons.Filled.Download, "Descargas", tint = barContent) }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = barContent) }
        }
    }
}

@Composable
private fun TmdbWelcomeCard(
    genres: List<TmdbGenre>,
    onGenre: (TmdbGenre) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(18.dp))
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = "Explora por género",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextMain,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(genres.take(12), key = { it.id }) { genre ->
                FilterChip(
                    selected = false,
                    onClick = { onGenre(genre) },
                    label = { Text(genre.name) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Surface2,
                        labelColor = TextMain,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TmdbHeroPager(
    items: List<TmdbCatalogCard>,
    onItem: (TmdbContentRef) -> Unit,
) {
    val pager = rememberPagerState { items.size }
    LaunchedEffect(pager.currentPage, pager.isScrollInProgress) {
        if (items.size > 1 && !pager.isScrollInProgress) {
            delay(6000)
            pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }
    Box(Modifier.fillMaxWidth().height(520.dp)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            val offset = (pager.currentPage - page + pager.currentPageOffsetFraction)
            Box(Modifier.fillMaxSize()) {
                val image = item.backdropUrl ?: item.posterUrl.orEmpty()
                NetImage(
                    image,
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
                    if (item.badgeLabel.isNotBlank()) {
                        Text(
                            item.badgeLabel.uppercase(),
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 11.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = com.osbin.butaca.ui.theme.OnAccent,
                            letterSpacing = 1.sp,
                        )
                    }
                    Text(item.title, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.rating > 0) {
                            Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size(16.dp))
                            Text(" ${"%.1f".format(item.rating)}   ", color = Gold, fontWeight = FontWeight.Bold)
                        }
                        item.year?.let {
                            Text(it.toString(), color = Color.White.copy(alpha = .8f))
                        }
                    }
                    GradientButton(onClick = { onItem(item.toRef()) }) {
                        Icon(Icons.Filled.PlayArrow, null, tint = com.osbin.butaca.ui.theme.OnAccent)
                        Spacer(Modifier.width(6.dp))
                        Text("Ver ahora", color = com.osbin.butaca.ui.theme.OnAccent, fontWeight = FontWeight.Bold)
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
                        .background(if (active) AccentGradient else androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = .3f)))
                )
            }
        }
    }
}

@Composable
private fun LiveTvSportsRow(
    onLiveTv: () -> Unit,
    onSports: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            text = "En vivo",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextMain,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LiveEntryCard(
                title = "TV en Vivo",
                subtitle = "Canales y más",
                icon = Icons.Filled.LiveTv,
                gradient = Brush.linearGradient(listOf(Color(0xFFE91E63), Color(0xFF880E4F))),
                onClick = onLiveTv,
                modifier = Modifier.weight(1f),
            )
            LiveEntryCard(
                title = "Deportes",
                subtitle = "Fútbol, Box, F1",
                icon = Icons.Filled.SportsSoccer,
                gradient = Brush.linearGradient(listOf(Color(0xFF2196F3), Color(0xFF0D47A1))),
                onClick = onSports,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LiveEntryCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    gradient: Brush,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(gradient)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
