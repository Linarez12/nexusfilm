package com.osbin.butaca.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.Download
import com.osbin.butaca.download.PendingDownload
import com.osbin.butaca.download.rememberDownloadLauncher
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.Episode
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.Playable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.filled.CheckCircle
import com.osbin.butaca.data.WatchKeys
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.sources.ExtractionOutcomeKind
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ResolutionOutcome
import com.osbin.butaca.data.sources.ServerNameNormalizer
import com.osbin.butaca.data.sources.ServerSelectionRequest
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourcePrioritizer
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceResolver
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.SourceSearchResult
import com.osbin.butaca.data.sources.UserErrorMapper
import com.osbin.butaca.data.WatchEntry
import com.osbin.butaca.data.ServerSource
import com.osbin.butaca.data.typeLabel
import com.osbin.butaca.util.IframeStreamExtractor
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GlassButton
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.SectionRow
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SourceCheckState {
    data object Idle : SourceCheckState
    data class Checking(val sourceId: String, val label: String) : SourceCheckState
    data class Ready(val sourceId: String, val playable: Playable) : SourceCheckState
    data class EmbedOnly(val sourceId: String, val embedPlayable: Playable, val reason: String) : SourceCheckState
    data class VerificationRequired(val sourceId: String, val embedPlayable: Playable, val reason: String) : SourceCheckState
    data class Failed(val sourceId: String, val reason: String) : SourceCheckState
}

class DetailViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val sourceEngine by lazy { SourceSearchEngine.createDefault(app.api, app.providers) }
    val state = MutableStateFlow<UiState<ItemDetail>>(UiState.Loading)
    private var id = 0
    val favIds = app.favorites.favorites.map { l -> l.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun load(id: Int, force: Boolean = false) {
        if (this.id == id && !force) return
        this.id = id
        state.value = UiState.Loading
        movieSourceResult.value = null
        episodeSourceResult.value = null
        checkJob?.cancel()
        sourceCheckState.value = SourceCheckState.Idle
        viewModelScope.launch {
            val res = runCatching { app.api.item(id) }
            state.value = res.fold({ detail ->
                if (detail.seasons.isEmpty()) {
                    loadMovieSources(detail, forceRefresh = force)
                }
                UiState.Success(detail)
            }, { e ->
                // El título se borró del sitio: sacarlo de Mi lista / Seguir viendo
                if (e is retrofit2.HttpException && e.code() == 404) app.favorites.remove(id)
                UiState.Error(e.friendly())
            })
        }
    }

    fun toggleFav(d: ItemDetail) = viewModelScope.launch { app.favorites.toggle(d.toSummary()) }
    fun markWatched(d: ItemDetail) = viewModelScope.launch { app.favorites.addToHistory(d.toSummary()) }

    /** Progreso de capítulos / película (vistos, a medias) */
    val watch = app.watch.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val movieSourceResult = MutableStateFlow<SourceSearchResult?>(null)
    val movieSourcesLoading = MutableStateFlow(false)
    val episodeSourceResult = MutableStateFlow<SourceSearchResult?>(null)
    val episodeSourceKey = MutableStateFlow<String?>(null)
    val episodeSourcesLoading = MutableStateFlow(false)
    val sourceCheckState = MutableStateFlow<SourceCheckState>(SourceCheckState.Idle)
    val liveOutcomes = MutableStateFlow<Map<String, ExtractionOutcomeKind>>(emptyMap())
    val hasMultipleProviders = MutableStateFlow(false)
    private var checkJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            hasMultipleProviders.value = app.providers.enabledContentConfigsSorted().size > 1
        }
    }

    fun loadMovieSources(d: ItemDetail, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            hasMultipleProviders.value = app.providers.enabledContentConfigsSorted().size > 1
            movieSourcesLoading.value = true
            val query = SourceQuery(
                title = d.title,
                wpItemId = d.id,
                wpDetail = d,
                isSeries = false,
            )
            movieSourceResult.value = runCatching {
                sourceEngine.searchMovieSources(query, forceRefresh = forceRefresh)
            }.getOrNull()
            movieSourcesLoading.value = false
        }
    }

    fun loadEpisodeSources(d: ItemDetail, seasonNum: Int, ep: Episode, forceRefresh: Boolean = false) {
        val targetKey = "$seasonNum:${ep.number}"
        episodeSourceKey.value = targetKey
        viewModelScope.launch {
            hasMultipleProviders.value = app.providers.enabledContentConfigsSorted().size > 1
            episodeSourcesLoading.value = true
            val query = SourceQuery(
                title = d.title,
                wpItemId = d.id,
                wpDetail = d,
                isSeries = true,
            )
            val res = runCatching {
                sourceEngine.searchEpisodeSources(query, seasonNum, ep.number, forceRefresh = forceRefresh)
            }.getOrNull()
            if (episodeSourceKey.value == targetKey) {
                episodeSourceResult.value = res
            }
            episodeSourcesLoading.value = false
        }
    }

    fun checkSource(
        context: Context,
        source: NormalizedSource,
        title: String,
        watchKey: String,
        continueMeta: ContinueWatchingMeta?,
        alternatives: List<NormalizedSource>,
        autoPlayOnReady: Boolean = false,
        onReadyPlay: (Playable) -> Unit = {},
    ) {
        val cur = sourceCheckState.value
        if (!autoPlayOnReady && cur is SourceCheckState.Ready && cur.sourceId == source.id) {
            return
        }
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            val friendly = ServerNameNormalizer.formatSingle(source)
            sourceCheckState.value = SourceCheckState.Checking(source.id, friendly)
            when (
                val outcome = SourceResolver.resolve(
                    context = context,
                    source = source,
                    title = title,
                    watchKey = watchKey,
                    continueMeta = continueMeta,
                    resumePositionMs = 0L,
                    alternatives = alternatives,
                )
            ) {
                is ResolutionOutcome.Success -> {
                    val p = outcome.media.playable
                    val kind = SourceResolver.classifyKind(p.url, p.mimeType)
                    liveOutcomes.value = liveOutcomes.value + (source.id to kind)
                    sourceCheckState.value = SourceCheckState.Ready(source.id, p)
                    if (autoPlayOnReady) onReadyPlay(p)
                }
                is ResolutionOutcome.EmbedAvailable -> {
                    liveOutcomes.value = liveOutcomes.value + (source.id to ExtractionOutcomeKind.WEBVIEW_REQUIRED)
                    sourceCheckState.value = SourceCheckState.EmbedOnly(source.id, outcome.embedPlayable, outcome.reason)
                    if (autoPlayOnReady) onReadyPlay(outcome.embedPlayable)
                }
                is ResolutionOutcome.HumanVerificationRequired -> {
                    liveOutcomes.value = liveOutcomes.value + (source.id to ExtractionOutcomeKind.VERIFICATION_REQUIRED)
                    sourceCheckState.value = SourceCheckState.VerificationRequired(source.id, outcome.embedPlayable, outcome.reason)
                    if (autoPlayOnReady) onReadyPlay(outcome.embedPlayable)
                }
                is ResolutionOutcome.Failed -> {
                    liveOutcomes.value = liveOutcomes.value + (source.id to ExtractionOutcomeKind.FAILED_OR_EXPIRED)
                    sourceCheckState.value = SourceCheckState.Failed(
                        source.id,
                        UserErrorMapper.fromResolutionReason(outcome.reason),
                    )
                }
            }
        }
    }

    fun clearSourceCheck() {
        checkJob?.cancel()
        sourceCheckState.value = SourceCheckState.Idle
    }

    fun toggleWatched(key: String) = viewModelScope.launch {
        app.watch.setWatched(key, watch.value[key]?.watched != true)
    }
    fun setWatched(keys: List<String>, watched: Boolean) = viewModelScope.launch { app.watch.setManyWatched(keys, watched) }
}

@Composable
fun DetailScreen(
    id: Int,
    onBack: () -> Unit,
    onItem: (ItemSummary) -> Unit,
    onSelectSources: (ServerSelectionRequest) -> Unit = {},
    onPlay: (Playable) -> Unit,
    vm: DetailViewModel = viewModel(key = "detail-$id"),
) {
    vm.load(id)
    val state by vm.state.collectAsState()
    val favIds by vm.favIds.collectAsState()
    val watch by vm.watch.collectAsState()
    val movieSourceResult by vm.movieSourceResult.collectAsState()
    val movieSourcesLoading by vm.movieSourcesLoading.collectAsState()
    val episodeSourceResult by vm.episodeSourceResult.collectAsState()
    val episodeSourceKey by vm.episodeSourceKey.collectAsState()
    val episodeSourcesLoading by vm.episodeSourcesLoading.collectAsState()
    val sourceCheckState by vm.sourceCheckState.collectAsState()
    val liveOutcomes by vm.liveOutcomes.collectAsState()
    val hasMultipleProviders by vm.hasMultipleProviders.collectAsState()
    val context = LocalContext.current

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (val s = state) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is UiState.Error -> ErrorView(s.message, onRetry = { vm.load(id, force = true) })
            is UiState.Success -> DetailContent(
                d = s.data,
                watch = watch,
                movieSourceResult = movieSourceResult,
                movieSourcesLoading = movieSourcesLoading,
                episodeSourceResult = episodeSourceResult,
                episodeSourceKey = episodeSourceKey,
                episodeSourcesLoading = episodeSourcesLoading,
                sourceCheckState = sourceCheckState,
                liveOutcomes = liveOutcomes,
                hasMultipleProviders = hasMultipleProviders,
                onRefreshMovieSources = { vm.loadMovieSources(s.data, forceRefresh = true) },
                onLoadEpisodeSources = { seasonNum, ep ->
                    vm.clearSourceCheck()
                    vm.loadEpisodeSources(s.data, seasonNum, ep)
                },
                onClearSourceCheck = vm::clearSourceCheck,
                onCheckSource = { src, title, wk, meta, alts, autoPlay ->
                    vm.checkSource(context, src, title, wk, meta, alts, autoPlayOnReady = autoPlay) { p ->
                        vm.markWatched(s.data)
                        onPlay(p)
                    }
                },
                onPlayReady = { p ->
                    vm.markWatched(s.data)
                    onPlay(p)
                },
                onOpenServerSelection = { req ->
                    vm.markWatched(s.data)
                    onSelectSources(req)
                },
                onToggleWatched = vm::toggleWatched,
                onSetWatched = vm::setWatched,
                isFav = s.data.id in favIds,
                onFav = { vm.toggleFav(s.data) },
                onItem = onItem,
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    d: ItemDetail,
    watch: Map<String, WatchEntry>,
    movieSourceResult: SourceSearchResult?,
    movieSourcesLoading: Boolean,
    episodeSourceResult: SourceSearchResult?,
    episodeSourceKey: String?,
    episodeSourcesLoading: Boolean,
    sourceCheckState: SourceCheckState,
    liveOutcomes: Map<String, ExtractionOutcomeKind>,
    hasMultipleProviders: Boolean,
    onRefreshMovieSources: () -> Unit,
    onLoadEpisodeSources: (Int, Episode) -> Unit,
    onClearSourceCheck: () -> Unit,
    onCheckSource: (NormalizedSource, String, String, ContinueWatchingMeta?, List<NormalizedSource>, Boolean) -> Unit,
    onPlayReady: (Playable) -> Unit,
    onOpenServerSelection: (ServerSelectionRequest) -> Unit = {},
    onToggleWatched: (String) -> Unit,
    onSetWatched: (List<String>, Boolean) -> Unit,
    isFav: Boolean,
    onFav: () -> Unit,
    onItem: (ItemSummary) -> Unit,
) {
    val context = LocalContext.current
    val launchDownload = rememberDownloadLauncher()
    var season by rememberSaveable(d.id) { mutableIntStateOf(0) }
    var selectedMovieServer by rememberSaveable(d.id) { mutableIntStateOf(0) }
    var episodePickerTarget by remember { mutableStateOf<Pair<Int, Episode>?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val itemPoster = remember(d.id, d.backdrop, d.poster) { d.backdrop.ifBlank { d.poster } }
    val wpSlug = "wp:${d.id}"
    val itemKind = d.type.ifBlank { if (d.seasons.isEmpty()) "pelicula" else "serie" }

    val wpFallbackMovieSources = remember(d.id, d.videos, d.video) {
        d.availableServers().mapIndexed { idx, srv ->
            val pType = srv.type.ifBlank { d.videoType }
            val fmt = when {
                pType.equals("youtube", true) -> MediaFormat.YOUTUBE
                srv.url.contains(".m3u8", true) -> MediaFormat.HLS
                srv.url.contains(".mpd", true) -> MediaFormat.DASH
                pType.equals("direct", true) || IframeStreamExtractor.isDirectStreamUrl(srv.url) -> MediaFormat.MP4
                else -> MediaFormat.EMBED
            }
            NormalizedSource(
                id = "wordpress:movie:$idx",
                providerId = ProviderManager.ID_WORDPRESS,
                providerName = "WordPress (Principal)",
                contentId = d.id.toString(),
                sourceId = "wp_$idx",
                serverName = srv.server.ifBlank { srv.label() },
                language = srv.lang,
                quality = srv.quality,
                url = srv.url,
                mediaFormat = fmt,
                availability = if (fmt == MediaFormat.EMBED) SourceAvailability.NEEDS_RESOLUTION else SourceAvailability.AVAILABLE,
                priority = 1,
            )
        }
    }
    val movieSources = remember(movieSourceResult, wpFallbackMovieSources, liveOutcomes) {
        val raw = movieSourceResult?.sources.orEmpty().ifEmpty { wpFallbackMovieSources }
        SourcePrioritizer.sortSources(raw, liveOutcomes)
    }

    fun movieMeta(src: NormalizedSource): ContinueWatchingMeta {
        val wk = WatchKeys.movie(d.id)
        val pType = if (src.isDirect()) "direct" else if (src.mediaFormat == MediaFormat.YOUTUBE) "youtube" else "embed"
        return ContinueWatchingMeta(
            slug = wpSlug,
            sourceKind = if (src.providerId == ProviderManager.ID_WORDPRESS) "wp" else "provider",
            wpId = d.id,
            providerId = src.providerId,
            title = d.title,
            poster = itemPoster,
            type = itemKind,
            serverName = "${src.serverName} [${src.providerName}]",
            serverLink = src.url,
            serverType = pType,
            headers = src.headers,
            watchKey = wk,
        )
    }

    fun episodeMeta(seasonNum: Int, ep: Episode, src: NormalizedSource): ContinueWatchingMeta {
        val wk = WatchKeys.episode(d.id, seasonNum, ep.number)
        val pType = if (src.isDirect()) "direct" else if (src.mediaFormat == MediaFormat.YOUTUBE) "youtube" else "embed"
        val epTitle = ep.title.ifBlank { "Episodio ${ep.number}" }
        return ContinueWatchingMeta(
            slug = wpSlug,
            sourceKind = if (src.providerId == ProviderManager.ID_WORDPRESS) "wp" else "provider",
            wpId = d.id,
            providerId = src.providerId,
            title = d.title,
            poster = ep.thumb.ifBlank { itemPoster },
            type = itemKind,
            season = seasonNum,
            episode = ep.number,
            episodeTitle = epTitle,
            serverName = "${src.serverName} [${src.providerName}]",
            serverLink = src.url,
            serverType = pType,
            headers = src.headers,
            watchKey = wk,
        )
    }

    fun wpEpisodeFallbackSources(seasonNum: Int, ep: Episode): List<NormalizedSource> {
        return ep.availableServers().mapIndexed { idx, srv ->
            val pType = srv.type.ifBlank { ep.videoType }
            val fmt = when {
                pType.equals("youtube", true) -> MediaFormat.YOUTUBE
                srv.url.contains(".m3u8", true) -> MediaFormat.HLS
                srv.url.contains(".mpd", true) -> MediaFormat.DASH
                pType.equals("direct", true) || IframeStreamExtractor.isDirectStreamUrl(srv.url) -> MediaFormat.MP4
                else -> MediaFormat.EMBED
            }
            NormalizedSource(
                id = "wordpress:ep:$seasonNum:${ep.number}:$idx",
                providerId = ProviderManager.ID_WORDPRESS,
                providerName = "WordPress (Principal)",
                contentId = "${d.id}:$seasonNum:${ep.number}",
                sourceId = "wp_ep_$idx",
                serverName = srv.server.ifBlank { srv.label() },
                language = srv.lang,
                quality = srv.quality,
                url = srv.url,
                mediaFormat = fmt,
                availability = if (fmt == MediaFormat.EMBED) SourceAvailability.NEEDS_RESOLUTION else SourceAvailability.AVAILABLE,
                priority = 1,
            )
        }
    }

    val selectedMovieSource = movieSources.getOrNull(selectedMovieServer) ?: movieSources.firstOrNull()
    val playable = selectedMovieSource?.let { src ->
        SourceResolver.toPlayable(
            source = src,
            title = d.title,
            watchKey = WatchKeys.movie(d.id),
            continueMeta = movieMeta(src),
            alternatives = movieSources,
        )
    } ?: d.seasons.firstNotNullOfOrNull { s ->
        s.episodes.firstOrNull { it.availableServers().isNotEmpty() }?.let { ep ->
            val fallback = wpEpisodeFallbackSources(s.number, ep)
            fallback.firstOrNull()?.let { src ->
                SourceResolver.toPlayable(
                    source = src,
                    title = "${d.title} · T${s.number} E${ep.number}",
                    watchKey = WatchKeys.episode(d.id, s.number, ep.number),
                    continueMeta = episodeMeta(s.number, ep, src),
                    alternatives = fallback,
                )
            }
        }
    }
    val movieEntry = watch[WatchKeys.movie(d.id)]
    val nextUp = remember(d, watch) { computeNextUp(d, watch) }

    LaunchedEffect(d.id, d.seasons.isEmpty(), selectedMovieSource?.id) {
        if (d.seasons.isEmpty() && selectedMovieSource != null) {
            onCheckSource(
                selectedMovieSource,
                d.title,
                WatchKeys.movie(d.id),
                movieMeta(selectedMovieSource),
                movieSources,
                false,
            )
        }
    }

    // Reproducir un capítulo: abre directamente la pantalla de servidores para ese episodio
    fun playEpisode(seasonNum: Int, ep: Episode) {
        val wpEp = wpEpisodeFallbackSources(seasonNum, ep)
        val firstWp = wpEp.firstOrNull()
        onOpenServerSelection(
            ServerSelectionRequest(
                title = d.title,
                subtitle = "T$seasonNum · E${ep.number}",
                watchKey = WatchKeys.episode(d.id, seasonNum, ep.number),
                contentType = "serie",
                query = SourceQuery(
                    title = d.title,
                    wpItemId = d.id,
                    wpDetail = d,
                    isSeries = true,
                ),
                season = seasonNum,
                episode = ep.number,
                initialSources = wpEp,
                continueMetaTemplate = firstWp?.let { episodeMeta(seasonNum, ep, it) }
                    ?: ContinueWatchingMeta(
                        slug = wpSlug,
                        sourceKind = "wp",
                        wpId = d.id,
                        title = d.title,
                        poster = ep.thumb.ifBlank { itemPoster },
                        type = itemKind,
                        season = seasonNum,
                        episode = ep.number,
                        episodeTitle = ep.title.ifBlank { "Episodio ${ep.number}" },
                        watchKey = WatchKeys.episode(d.id, seasonNum, ep.number),
                    ),
            )
        )
    }

    LazyColumn(Modifier.fillMaxSize()) {
        // ---------- Cabecera
        item {
            Box(Modifier.fillMaxWidth().height(440.dp)) {
                NetImage(d.backdrop.ifBlank { d.poster }, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color.Black.copy(alpha = .35f), 0.4f to Color.Transparent, 0.85f to Bg.copy(alpha = .95f), 1f to Bg)
                    )
                )
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Accent.copy(alpha = .22f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(150f, 1100f), radius = 900f)))
                Row(
                    Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp).offset(y = 30.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    NetImage(
                        d.poster,
                        Modifier.width(118.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.padding(bottom = 6.dp)) {
                        Text(
                            typeLabel(d.type).uppercase(),
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 11.dp, vertical = 4.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = com.osbin.butaca.ui.theme.OnAccent, letterSpacing = 1.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(d.title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(44.dp))
        }

        // ---------- Datos y botones
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.rating > 0) InfoPill("★ ${"%.1f".format(d.rating)}", Gold)
                    if (d.year > 0) InfoPill(d.year.toString())
                    if (d.duration.isNotBlank()) InfoPill(d.duration)
                    if (d.quality.isNotBlank()) InfoPill(d.quality, Accent)
                    if (d.status.isNotBlank()) InfoPill(d.status)
                }
                if (d.genres.isNotEmpty()) {
                    Text(d.genres.joinToString("  •  "), color = TextMuted, fontSize = 14.sp)
                }
                val hasAnySourcesOrProviders = movieSources.isNotEmpty() || hasMultipleProviders
                val canPlayMain = if (nextUp != null || d.seasons.isNotEmpty()) nextUp != null else hasAnySourcesOrProviders

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GradientButton(
                        onClick = {
                            if (nextUp != null) {
                                playEpisode(nextUp.seasonNum, nextUp.ep)
                            } else if (d.seasons.isEmpty()) {
                                val firstSrc = selectedMovieSource ?: movieSources.firstOrNull()
                                onOpenServerSelection(
                                    ServerSelectionRequest(
                                        title = d.title,
                                        watchKey = WatchKeys.movie(d.id),
                                        contentType = "pelicula",
                                        query = SourceQuery(
                                            title = d.title,
                                            wpItemId = d.id,
                                            wpDetail = d,
                                            isSeries = false,
                                        ),
                                        initialSources = movieSources,
                                        continueMetaTemplate = firstSrc?.let { movieMeta(it) }
                                            ?: ContinueWatchingMeta(
                                                slug = wpSlug,
                                                sourceKind = "wp",
                                                wpId = d.id,
                                                title = d.title,
                                                poster = itemPoster,
                                                type = itemKind,
                                                watchKey = WatchKeys.movie(d.id),
                                            ),
                                    )
                                )
                            }
                        },
                        enabled = canPlayMain,
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, null, tint = com.osbin.butaca.ui.theme.OnAccent)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                nextUp != null -> nextUp.label
                                !canPlayMain -> "No disponible"
                                movieEntry?.inProgress == true -> "Continuar · quedan ${movieEntry.remainingMin} min"
                                movieEntry?.watched == true -> "Ver de nuevo"
                                else -> "Reproducir"
                            },
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = com.osbin.butaca.ui.theme.OnAccent,
                        )
                    }
                    if (d.trailer.isNotBlank()) {
                        GlassButton(onClick = { openYouTube(context, d.trailer) }, modifier = Modifier.height(52.dp)) {
                            Icon(Icons.Outlined.Movie, null, tint = TextMain)
                            Spacer(Modifier.width(6.dp))
                            Text("Tráiler", fontWeight = FontWeight.Bold, color = TextMain)
                        }
                    }
                }
                if (d.seasons.isEmpty() && movieSourcesLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), modifier = Modifier.padding(start = 8.dp)) {
                    ActionIcon(if (isFav) Icons.Filled.Check else Icons.Filled.Add, if (isFav) "En mi lista" else "Mi lista", onClick = onFav)
                    if (d.seasons.isEmpty() && playable != null) {
                        ActionIcon(Icons.Filled.Download, "Descargar") {
                            launchDownload(
                                PendingDownload(
                                    playable = playable,
                                    poster = d.poster.ifBlank { itemPoster },
                                )
                            )
                        }
                    }
                    if (d.seasons.isEmpty()) {
                        val seen = movieEntry?.watched == true
                        ActionIcon(
                            if (seen) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            if (seen) "Vista" else "Marcar vista",
                            tint = if (seen) Accent else null,
                        ) { onToggleWatched(WatchKeys.movie(d.id)) }
                    }
                    ActionIcon(Icons.Filled.Share, "Compartir") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Mira ${d.title}: ${d.link}")
                        }
                        context.startActivity(Intent.createChooser(send, "Compartir"))
                    }
                }
                if (d.synopsis.isNotBlank()) {
                    Text(
                        d.synopsis,
                        color = TextMain.copy(alpha = .85f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.animateContentSize().clickable { expanded = !expanded },
                    )
                }
                if (d.director.isNotBlank()) Credit(if (d.type == "anime") "Estudio" else "Director", d.director)
                if (d.cast.isNotEmpty()) Credit("Reparto", d.cast.joinToString(", "))
            }
        }

        // ---------- Temporadas
        if (d.seasons.isNotEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                val cur = d.seasons.getOrNull(season) ?: d.seasons.first()
                val keys = cur.episodes.map { WatchKeys.episode(d.id, cur.number, it.number) }
                val seenCount = keys.count { watch[it]?.watched == true }
                val allSeen = keys.isNotEmpty() && seenCount == keys.size
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Episodios", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.width(10.dp))
                    if (keys.isNotEmpty()) Text("$seenCount/${keys.size} vistos", color = TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.weight(1f))
                    if (keys.isNotEmpty()) {
                        Text(
                            if (allSeen) "Desmarcar todos" else "Marcar todos",
                            color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onSetWatched(keys, !allSeen) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                if (d.seasons.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(d.seasons.size) { i ->
                            val s = d.seasons[i]
                            FilterChip(
                                selected = season == i,
                                onClick = { season = i },
                                label = { Text(s.title.ifBlank { "Temporada ${s.number}" }) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = com.osbin.butaca.ui.theme.OnAccent),
                            )
                        }
                    }
                } else Spacer(Modifier.height(10.dp))
            }
            val current = d.seasons.getOrNull(season) ?: d.seasons.first()
            items(current.episodes, key = { "s${current.number}e${it.number}" }) { ep ->
                val epKey = WatchKeys.episode(d.id, current.number, ep.number)
                EpisodeRow(
                    ep, d.backdrop,
                    entry = watch[epKey],
                    isNext = nextUp?.let { it.seasonNum == current.number && it.ep.number == ep.number } == true,
                    onToggleWatched = { onToggleWatched(epKey) },
                    onDownload = {
                        val epSources = wpEpisodeFallbackSources(current.number, ep)
                        if (epSources.size == 1 && !hasMultipleProviders) {
                            val src = epSources.first()
                            launchDownload(
                                PendingDownload(
                                    playable = SourceResolver.toPlayable(
                                        source = src,
                                        title = "${d.title} · T${current.number} E${ep.number}",
                                        watchKey = WatchKeys.episode(d.id, current.number, ep.number),
                                        continueMeta = episodeMeta(current.number, ep, src),
                                        alternatives = epSources,
                                    ),
                                    poster = d.poster.ifBlank { itemPoster },
                                    season = current.number,
                                    episode = ep.number,
                                    episodeTitle = ep.title.ifBlank { "Episodio ${ep.number}" },
                                )
                            )
                        } else {
                            onLoadEpisodeSources(current.number, ep)
                            episodePickerTarget = current.number to ep
                        }
                    },
                ) { playEpisode(current.number, ep) }
            }
        }

        // ---------- Relacionados
        if (d.related.isNotEmpty()) item {
            Spacer(Modifier.height(16.dp))
            SectionRow("También te puede gustar", d.related, onItem)
        }
        item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
    }

    LaunchedEffect(sourceCheckState) {
        if ((sourceCheckState is SourceCheckState.Ready ||
                sourceCheckState is SourceCheckState.EmbedOnly ||
                sourceCheckState is SourceCheckState.VerificationRequired) &&
            episodePickerTarget != null
        ) {
            episodePickerTarget = null
        }
    }

    episodePickerTarget?.let { (seasonNum, ep) ->
        val wpFallback = remember(d.id, seasonNum, ep.number) { wpEpisodeFallbackSources(seasonNum, ep) }
        val targetKey = "$seasonNum:${ep.number}"
        val engineSources = if (episodeSourceKey == targetKey) {
            episodeSourceResult?.sources.orEmpty()
        } else {
            emptyList()
        }
        val epSources = remember(engineSources, wpFallback, liveOutcomes) {
            val raw = if (engineSources.isNotEmpty()) engineSources else wpFallback
            SourcePrioritizer.sortSources(raw, liveOutcomes)
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { episodePickerTarget = null },
            containerColor = Surface1,
            titleContentColor = TextMain,
            title = { Text("T$seasonNum · E${ep.number} — Elegir servidor", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (episodeSourcesLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                            Text("Buscando fuentes en proveedores activos...", color = TextMuted, fontSize = 12.sp)
                        }
                    }
                    when (val epCheck = sourceCheckState) {
                        is SourceCheckState.Checking -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                                Text("Comprobando enlace: ${epCheck.label}", color = TextMain, fontSize = 12.sp)
                            }
                        }
                        is SourceCheckState.EmbedOnly -> {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Surface2)
                                    .border(1.dp, Accent.copy(alpha = .5f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("${epCheck.reason}. Puedes abrirlo en WebView o probar otro servidor.", color = TextMain, fontSize = 12.sp)
                                OutlinedButton(
                                    onClick = {
                                        episodePickerTarget = null
                                        onPlayReady(epCheck.embedPlayable)
                                    },
                                ) {
                                    Text("Reproducir en WebView", color = Accent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        is SourceCheckState.Failed -> {
                            Text(epCheck.reason, color = Accent, fontSize = 12.sp)
                        }
                        else -> Unit
                    }
                    if (epSources.isEmpty() && !episodeSourcesLoading) {
                        Text("No se encontraron fuentes para este episodio", color = TextMuted, fontSize = 13.sp)
                    }
                    epSources.forEachIndexed { idx, src ->
                        val normName = ServerNameNormalizer.normalizeServerName(src.serverName, src.url, src.mediaFormat, idx + 1)
                        val normLang = ServerNameNormalizer.normalizeLanguage(src.language)
                        val normQual = src.quality.takeIf { it.isNotBlank() && !it.equals("Auto", true) && !normName.contains(it, true) }.orEmpty()
                        val epLabel = listOf(normName, normLang, normQual).filter { it.isNotBlank() }.joinToString(" · ")
                        val provLabel = ServerNameNormalizer.normalizeProviderLabel(src.providerName, src.providerId)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Surface2)
                                .border(1.dp, com.osbin.butaca.ui.theme.Line, RoundedCornerShape(12.dp))
                                .clickable {
                                    onCheckSource(
                                        src,
                                        "${d.title} · T$seasonNum E${ep.number}",
                                        WatchKeys.episode(d.id, seasonNum, ep.number),
                                        episodeMeta(seasonNum, ep, src),
                                        epSources,
                                        true,
                                    )
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(epLabel, color = TextMain, fontWeight = FontWeight.SemiBold)
                                Text(provLabel, color = Accent, fontSize = 11.sp)
                            }
                            IconButton(
                                onClick = {
                                    episodePickerTarget = null
                                    launchDownload(
                                        PendingDownload(
                                            playable = SourceResolver.toPlayable(
                                                source = src,
                                                title = "${d.title} · T$seasonNum E${ep.number}",
                                                watchKey = WatchKeys.episode(d.id, seasonNum, ep.number),
                                                continueMeta = episodeMeta(seasonNum, ep, src),
                                                alternatives = epSources,
                                            ),
                                            poster = d.poster.ifBlank { itemPoster },
                                            season = seasonNum,
                                            episode = ep.number,
                                            episodeTitle = ep.title.ifBlank { "Episodio ${ep.number}" },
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
            },
            confirmButton = {
                OutlinedButton(onClick = { episodePickerTarget = null }) {
                    Text("Cerrar", color = TextMuted)
                }
            },
        )
    }
}

@Composable
private fun InfoPill(text: String, color: Color = TextMain) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Surface2).border(1.dp, com.osbin.butaca.ui.theme.Line, RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 6.dp),
        color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun ActionIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color? = null, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(4.dp)) {
        Icon(icon, null, tint = tint ?: androidx.compose.material3.LocalContentColor.current, modifier = Modifier.size(26.dp))
        Text(label, fontSize = 11.sp, color = TextMuted)
    }
}

@Composable
private fun Credit(label: String, value: String) {
    Text(buildString { append(label); append(": "); append(value) }, color = TextMuted, fontSize = 14.sp)
}

@Composable
private fun EpisodeRow(
    ep: Episode,
    fallbackThumb: String,
    entry: WatchEntry?,
    isNext: Boolean,
    onToggleWatched: () -> Unit,
    onDownload: () -> Unit,
    onClick: () -> Unit,
) {
    val servers = ep.availableServers()
    val enabled = servers.isNotEmpty()
    val watched = entry?.watched == true
    val partial = entry?.inProgress == true
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (isNext) Accent.copy(alpha = .10f) else Surface1)
            .border(1.dp, if (isNext) Accent.copy(alpha = .55f) else com.osbin.butaca.ui.theme.Line, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            NetImage(
                ep.thumb.ifBlank { fallbackThumb },
                Modifier.fillMaxSize().then(if (ep.thumb.isBlank()) Modifier.blur(2.dp) else Modifier),
            )
            // Los ya vistos se oscurecen un poco más
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (watched) .55f else .3f)))
            Icon(
                if (watched) Icons.Filled.Replay else Icons.Filled.PlayCircle, null,
                tint = Color.White.copy(alpha = if (enabled) .95f else .3f),
                modifier = Modifier.align(Alignment.Center).size(if (watched) 28.dp else 34.dp),
            )
            if (watched) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape).background(Accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Check, "Visto", tint = com.osbin.butaca.ui.theme.OnAccent, modifier = Modifier.size(15.dp)) }
            }
            // Barra de progreso abajo de la miniatura
            if (watched || partial) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if (watched) 1f else entry!!.fraction.coerceAtLeast(.04f)).background(Accent))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${ep.number}. ${ep.title.ifBlank { "Episodio ${ep.number}" }}",
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (watched) TextMuted else TextMain,
            )
            when {
                !enabled -> Text("Próximamente", color = TextMuted, fontSize = 12.sp)
                watched -> Text("Visto", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                partial -> Text("Quedan ${entry!!.remainingMin} min", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                isNext -> Text("Siguiente  ·  ${ep.duration}".trimEnd(' ', '·'), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                else -> Text(ep.duration, color = TextMuted, fontSize = 12.sp)
            }
        }
        if (enabled) {
            IconButton(onClick = onDownload) {
                Icon(
                    Icons.Filled.Download,
                    "Descargar episodio",
                    tint = TextMuted.copy(alpha = .8f),
                )
            }
        }
        // Marcar / desmarcar a mano
        IconButton(onClick = onToggleWatched) {
            Icon(
                if (watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                if (watched) "Marcar como no visto" else "Marcar como visto",
                tint = if (watched) Accent else TextMuted.copy(alpha = .7f),
            )
        }
    }
}

/** Qué capítulo toca: el que quedó a medias, el siguiente al último visto o el primero */
internal data class NextUp(val seasonNum: Int, val ep: Episode, val label: String)

internal fun computeNextUp(d: ItemDetail, watch: Map<String, WatchEntry>): NextUp? {
    if (d.seasons.isEmpty()) return null
    val flat = d.seasons.sortedBy { it.number }.flatMap { s ->
        s.episodes.sortedBy { it.number }.filter { it.availableServers().isNotEmpty() }.map { s.number to it }
    }
    if (flat.isEmpty()) return null
    fun key(p: Pair<Int, Episode>) = WatchKeys.episode(d.id, p.first, p.second.number)
    fun tag(p: Pair<Int, Episode>) = "T${p.first} E${p.second.number}"

    val lastWatchedIdx = flat.indexOfLast { watch[key(it)]?.watched == true }
    val partial = flat.withIndex()
        .filter { watch[key(it.value)]?.inProgress == true }
        .maxByOrNull { watch[key(it.value)]?.at ?: 0 }
    val lastWatchedAt = flat.getOrNull(lastWatchedIdx)?.let { watch[key(it)]?.at } ?: 0
    return when {
        partial != null && (watch[key(partial.value)]?.at ?: 0) >= lastWatchedAt ->
            NextUp(partial.value.first, partial.value.second, "Continuar ${tag(partial.value)}")
        lastWatchedIdx >= 0 && lastWatchedIdx + 1 < flat.size ->
            flat[lastWatchedIdx + 1].let { NextUp(it.first, it.second, "Siguiente: ${tag(it)}") }
        lastWatchedIdx >= 0 ->
            flat.first().let { NextUp(it.first, it.second, "Volver a ver ${tag(it)}") }
        else -> flat.first().let { NextUp(it.first, it.second, "Ver ${tag(it)}") }
    }
}

fun openYouTube(context: android.content.Context, videoId: String) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId"))
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId"))
    try { context.startActivity(app) } catch (e: ActivityNotFoundException) { context.startActivity(web) }
}
