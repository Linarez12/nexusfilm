package com.osbin.butaca.ui.providerdetail

import android.content.Context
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.filled.Download
import com.osbin.butaca.download.PendingDownload
import com.osbin.butaca.download.rememberDownloadLauncher
import com.osbin.butaca.ui.components.GlassButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.linarez.nexusfilm.provider.Episode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.TmdbArtwork
import com.osbin.butaca.data.TmdbEnricher
import com.osbin.butaca.data.WatchEntry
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
import com.osbin.butaca.data.sources.UserErrorMapper
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.detail.SourceCheckState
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProviderDetailState(
    val details: MediaDetails? = null,
    val isSeries: Boolean = false,
    val tmdbArtwork: TmdbArtwork? = null,
    val movieSources: List<VideoSource> = emptyList(),
    val alternativeMovieSources: List<NormalizedSource> = emptyList(),
    val loadingAltSources: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
    val selectedEpisode: Episode? = null,
    val loadingEpSources: Boolean = false,
    val epSources: List<VideoSource> = emptyList(),
    val alternativeEpSources: List<NormalizedSource> = emptyList(),
    val epSourcesError: String? = null,
    val checkState: SourceCheckState = SourceCheckState.Idle,
    val liveOutcomes: Map<String, ExtractionOutcomeKind> = emptyMap(),
)

internal fun isProviderMovieWrapper(item: MediaItem, details: MediaDetails): Boolean {
    val single = details.episodes.singleOrNull() ?: return false
    val epName = single.name.lowercase().trim()
    return (!details.isSeries && !item.isSeries) ||
        epName.contains("reproducir película") ||
        epName.contains("reproducir pelicula") ||
        epName in setOf("película", "pelicula", "ver película", "ver pelicula", "movie")
}

internal fun isProviderSeries(item: MediaItem, details: MediaDetails): Boolean {
    if (isProviderMovieWrapper(item, details)) return false
    return details.isSeries || details.episodes.isNotEmpty() || item.isSeries
}

class ProviderDetailViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val tmdb = TmdbEnricher(app)
    private val sourceEngine by lazy { SourceSearchEngine.createDefault(app.api, app.providers) }
    private val _state = MutableStateFlow(ProviderDetailState())
    val state: StateFlow<ProviderDetailState> = _state.asStateFlow()
    val watch = app.watch.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private var loadedUrl = ""
    private var currentItemTitle = ""
    private var currentTmdbId: String? = null

    fun load(item: MediaItem, providerId: String = "", force: Boolean = false) {
        if (loadedUrl == item.url && !force) return
        loadedUrl = item.url
        currentItemTitle = item.title
        currentTmdbId = item.tmdbId
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    tmdbArtwork = null,
                    alternativeMovieSources = emptyList(),
                    checkState = SourceCheckState.Idle,
                )
            }
            val manager = app.providers
            val provider = manager.activeContentProvider.value
                ?: if (providerId.isNotBlank()) manager.activateOnly(providerId).getOrNull() else null
            if (provider == null) {
                _state.update { it.copy(loading = false, error = "Activa el proveedor en Ajustes para abrir este título") }
                return@launch
            }
            provider.getDetails(item.url)
                .onSuccess { details ->
                    val resolvedTitle = details.title.ifBlank { item.title }
                    currentItemTitle = resolvedTitle
                    currentTmdbId = details.tmdbId ?: item.tmdbId
                    val isSeries = isProviderSeries(item, details)
                    if (!isSeries) {
                        val singleEp = details.episodes.singleOrNull()
                        val candidates = buildList {
                            if (singleEp != null && singleEp.url.isNotBlank()) add(singleEp.url)
                            add(if (item.url.contains(":")) item.url else "movie:${item.url}")
                            add(item.url)
                        }.distinct()
                        var srcs = emptyList<VideoSource>()
                        for (candidateUrl in candidates) {
                            val res = provider.getSources(candidateUrl).getOrNull()
                            if (!res.isNullOrEmpty()) {
                                srcs = res
                                break
                            }
                        }
                        _state.update { it.copy(details = details, isSeries = false, movieSources = srcs, loading = false, loadingAltSources = true) }
                        val altRes = runCatching {
                            sourceEngine.searchMovieSources(
                                SourceQuery(
                                    title = resolvedTitle,
                                    tmdbId = currentTmdbId,
                                    isSeries = false,
                                )
                            )
                        }.getOrNull()
                        _state.update { it.copy(alternativeMovieSources = altRes?.sources.orEmpty(), loadingAltSources = false) }
                    } else {
                        _state.update { it.copy(details = details, isSeries = true, loading = false) }
                    }

                    val art = tmdb.findArtwork(
                        tmdbId = details.tmdbId ?: item.tmdbId,
                        title = resolvedTitle,
                        isSeries = isSeries,
                        releaseDate = details.releaseDate,
                    )
                    if (art != null) {
                        _state.update { it.copy(tmdbArtwork = art) }
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = e.message ?: "Error al cargar detalles") }
                }
        }
    }

    fun openEpisodeSources(ep: Episode) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    selectedEpisode = ep,
                    loadingEpSources = true,
                    epSources = emptyList(),
                    alternativeEpSources = emptyList(),
                    epSourcesError = null,
                )
            }
            val provider = app.providers.activeContentProvider.value
            if (provider == null) {
                _state.update { it.copy(loadingEpSources = false, epSourcesError = "Proveedor no activo") }
                return@launch
            }
            val primaryRes = provider.getSources(ep.url)
            val altRes = runCatching {
                sourceEngine.searchEpisodeSources(
                    SourceQuery(
                        title = currentItemTitle,
                        tmdbId = currentTmdbId,
                        isSeries = true,
                    ),
                    season = ep.seasonNumber,
                    episode = ep.episodeNumber,
                )
            }.getOrNull()
            primaryRes
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            loadingEpSources = false,
                            epSources = list,
                            alternativeEpSources = altRes?.sources.orEmpty(),
                        )
                    }
                }
                .onFailure { e ->
                    val altSources = altRes?.sources.orEmpty()
                    if (altSources.isNotEmpty()) {
                        _state.update { it.copy(loadingEpSources = false, alternativeEpSources = altSources) }
                    } else {
                        _state.update { it.copy(loadingEpSources = false, epSourcesError = e.message ?: "Error buscando enlaces") }
                    }
                }
        }
    }

    fun dismissEpisodeSources() {
        _state.update {
            it.copy(
                selectedEpisode = null,
                loadingEpSources = false,
                epSources = emptyList(),
                alternativeEpSources = emptyList(),
                epSourcesError = null,
            )
        }
    }

    private var checkJob: kotlinx.coroutines.Job? = null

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
        val cur = _state.value.checkState
        if (!autoPlayOnReady && cur is SourceCheckState.Ready && cur.sourceId == source.id) {
            return
        }
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            val friendly = ServerNameNormalizer.formatSingle(source)
            _state.update {
                it.copy(checkState = SourceCheckState.Checking(source.id, friendly))
            }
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
                    _state.update {
                        it.copy(
                            checkState = SourceCheckState.Ready(source.id, p),
                            liveOutcomes = it.liveOutcomes + (source.id to kind),
                        )
                    }
                    if (autoPlayOnReady) onReadyPlay(p)
                }
                is ResolutionOutcome.EmbedAvailable -> {
                    _state.update {
                        it.copy(
                            checkState = SourceCheckState.EmbedOnly(source.id, outcome.embedPlayable, outcome.reason),
                            liveOutcomes = it.liveOutcomes + (source.id to ExtractionOutcomeKind.WEBVIEW_REQUIRED),
                        )
                    }
                    if (autoPlayOnReady) onReadyPlay(outcome.embedPlayable)
                }
                is ResolutionOutcome.HumanVerificationRequired -> {
                    _state.update {
                        it.copy(
                            checkState = SourceCheckState.VerificationRequired(source.id, outcome.embedPlayable, outcome.reason),
                            liveOutcomes = it.liveOutcomes + (source.id to ExtractionOutcomeKind.VERIFICATION_REQUIRED),
                        )
                    }
                    if (autoPlayOnReady) onReadyPlay(outcome.embedPlayable)
                }
                is ResolutionOutcome.Failed -> {
                    _state.update {
                        it.copy(
                            checkState = SourceCheckState.Failed(
                                source.id,
                                UserErrorMapper.fromResolutionReason(outcome.reason),
                            ),
                            liveOutcomes = it.liveOutcomes + (source.id to ExtractionOutcomeKind.FAILED_OR_EXPIRED),
                        )
                    }
                }
            }
        }
    }

    fun clearSourceCheck() {
        checkJob?.cancel()
        _state.update { it.copy(checkState = SourceCheckState.Idle) }
    }

    fun toggleWatched(key: String) = viewModelScope.launch {
        app.watch.setWatched(key, watch.value[key]?.watched != true)
    }
}

private fun providerWatchKey(itemUrl: String, season: Int? = null, episode: Int? = null): String =
    if (season != null && episode != null) "prov:${itemUrl.hashCode()}:$season:$episode"
    else "prov:${itemUrl.hashCode()}"

private fun VideoSource.toNormalized(
    providerId: String,
    providerName: String,
    contentId: String,
    index: Int,
): NormalizedSource {
    val isDirect = IframeStreamExtractor.isDirectStreamUrl(url)
    val fmt = when {
        url.contains(".m3u8", true) -> MediaFormat.HLS
        url.contains(".mpd", true) -> MediaFormat.DASH
        url.contains(".webm", true) -> MediaFormat.WEBM
        isDirect -> MediaFormat.MP4
        else -> MediaFormat.EMBED
    }
    return NormalizedSource(
        id = "$providerId:$index:$url",
        providerId = providerId,
        providerName = providerName.ifBlank { providerId },
        contentId = contentId,
        sourceId = "prov_$index",
        serverName = name.ifBlank { "Servidor ${index + 1}" },
        quality = quality,
        url = url,
        mediaFormat = fmt,
        headers = headers,
        availability = if (fmt == MediaFormat.EMBED) SourceAvailability.NEEDS_RESOLUTION else SourceAvailability.AVAILABLE,
        priority = 2,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderDetailScreen(
    item: MediaItem,
    providerId: String = "",
    onBack: () -> Unit,
    onSelectSources: (ServerSelectionRequest) -> Unit = {},
    onPlay: (Playable) -> Unit,
    vm: ProviderDetailViewModel = viewModel(key = "prov-detail-${item.url}"),
) {
    LaunchedEffect(item.url, providerId) { vm.load(item, providerId) }
    val state by vm.state.collectAsState()
    val watch by vm.watch.collectAsState()
    val providerCfg by ButacaApp.instance.providers.activeContentConfig.collectAsState()
    var selectedServerIdx by rememberSaveable(item.url) { mutableIntStateOf(0) }
    var selectedSeasonIdx by rememberSaveable(item.url) { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    val launchDownload = rememberDownloadLauncher()
    val context = LocalContext.current
    val curProvId = providerCfg?.id ?: providerId.ifBlank { "provider" }
    val curProvName = providerCfg?.name ?: curProvId

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            state.error != null -> ErrorView(state.error!!, onRetry = { vm.load(item, providerId, force = true) })
            state.details != null -> {
                val d = state.details!!
                val displayPoster = state.tmdbArtwork?.posterUrl
                    ?: item.posterUrl.ifBlank { d.posterUrl }
                val displayBackdrop = d.bannerUrl?.takeIf { it.isNotBlank() }
                    ?: state.tmdbArtwork?.backdropUrl
                    ?: displayPoster
                val title = d.title.ifBlank { item.title }
                val isSeries = state.isSeries
                val seasonsMap = remember(d.episodes) {
                    d.episodes.groupBy { it.seasonNumber }.toSortedMap()
                }
                val seasonNumbers = remember(seasonsMap) { seasonsMap.keys.toList() }
                val curSeasonNum = seasonNumbers.getOrNull(selectedSeasonIdx) ?: seasonNumbers.firstOrNull() ?: 1
                val curEpisodes = seasonsMap[curSeasonNum].orEmpty()

                val primaryMovieNormalized = remember(state.movieSources, curProvId, curProvName, item.url) {
                    state.movieSources.mapIndexed { idx, src -> src.toNormalized(curProvId, curProvName, item.url, idx) }
                }
                val unifiedMovieSources = remember(primaryMovieNormalized, state.alternativeMovieSources, state.liveOutcomes) {
                    SourcePrioritizer.sortSources(
                        (primaryMovieNormalized + state.alternativeMovieSources).distinctBy { it.url.trim() },
                        state.liveOutcomes,
                    )
                }
                val activeNormalizedSource = unifiedMovieSources.getOrNull(selectedServerIdx) ?: unifiedMovieSources.firstOrNull()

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
                                        if (isSeries) "SERIE · PROVEEDOR" else "PELÍCULA · PROVEEDOR",
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 11.dp, vertical = 4.dp),
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = OnAccent, letterSpacing = 1.sp,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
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
                                d.releaseDate?.takeIf { it.isNotBlank() }?.let {
                                    Text(
                                        it,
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

                            if (!isSeries) {

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    GradientButton(
                                        onClick = {
                                            val wk = providerWatchKey(item.url)
                                            val firstSrc = activeNormalizedSource ?: unifiedMovieSources.firstOrNull()
                                            onSelectSources(
                                                ServerSelectionRequest(
                                                    title = title,
                                                    watchKey = wk,
                                                    contentType = "pelicula",
                                                    query = SourceQuery(
                                                        title = title,
                                                        tmdbId = d.tmdbId ?: item.tmdbId,
                                                        providerContentUrl = item.url,
                                                        isSeries = false,
                                                    ),
                                                    initialSources = unifiedMovieSources,
                                                    continueMetaTemplate = firstSrc?.let { src ->
                                                        ContinueWatchingMeta(
                                                            slug = "prov:$curProvId:${item.url}",
                                                            sourceKind = "provider",
                                                            providerId = src.providerId,
                                                            contentUrl = item.url,
                                                            title = title,
                                                            poster = displayPoster,
                                                            type = "pelicula",
                                                            watchKey = wk,
                                                        )
                                                    },
                                                )
                                            )
                                        },
                                        enabled = unifiedMovieSources.isNotEmpty() || state.loadingAltSources,
                                        modifier = Modifier.weight(1f).height(50.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, null, tint = OnAccent)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (unifiedMovieSources.isNotEmpty() || state.loadingAltSources) "Reproducir" else "Sin servidores",
                                            color = OnAccent,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    if (activeNormalizedSource != null) {
                                        GlassButton(
                                            onClick = {
                                                val src = activeNormalizedSource
                                                val wk = providerWatchKey(item.url)
                                                launchDownload(
                                                    PendingDownload(
                                                        playable = SourceResolver.toPlayable(
                                                            source = src,
                                                            title = title,
                                                            watchKey = wk,
                                                            alternatives = unifiedMovieSources,
                                                        ),
                                                        poster = displayPoster,
                                                    )
                                                )
                                            },
                                            modifier = Modifier.height(50.dp),
                                        ) {
                                            Icon(Icons.Filled.Download, "Descargar", tint = TextMain)
                                        }
                                    }
                                }

                                if (state.loadingAltSources) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                                }
                            }

                            if (d.description.isNotBlank()) {
                                Text(
                                    d.description,
                                    color = TextMain.copy(alpha = .85f),
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.animateContentSize().clickable { expanded = !expanded },
                                )
                            }
                        }
                    }

                    if (isSeries && seasonNumbers.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(14.dp))
                            Text("Episodios", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
                            if (seasonNumbers.size > 1) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(seasonNumbers.size) { i ->
                                        FilterChip(
                                            selected = selectedSeasonIdx == i,
                                            onClick = { selectedSeasonIdx = i },
                                            label = { Text("Temporada ${seasonNumbers[i]}") },
                                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = OnAccent),
                                        )
                                    }
                                }
                            }
                        }
                        items(curEpisodes, key = { "${it.seasonNumber}_${it.episodeNumber}_${it.url}" }) { ep ->
                            val wk = providerWatchKey(item.url, ep.seasonNumber, ep.episodeNumber)
                            val entry = watch[wk]
                            val watched = entry?.watched == true
                            val partial = entry?.inProgress == true
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Surface1)
                                    .border(1.dp, Line, RoundedCornerShape(16.dp))
                                    .clickable {
                                        val wk = providerWatchKey(item.url, ep.seasonNumber, ep.episodeNumber)
                                        val poster = d.posterUrl.ifBlank { item.posterUrl }
                                        onSelectSources(
                                            ServerSelectionRequest(
                                                title = title,
                                                subtitle = "T${ep.seasonNumber} · E${ep.episodeNumber}",
                                                watchKey = wk,
                                                contentType = "serie",
                                                query = SourceQuery(
                                                    title = title,
                                                    tmdbId = d.tmdbId ?: item.tmdbId,
                                                    providerContentUrl = item.url,
                                                    isSeries = true,
                                                ),
                                                season = ep.seasonNumber,
                                                episode = ep.episodeNumber,
                                                continueMetaTemplate = ContinueWatchingMeta(
                                                    slug = "prov:$curProvId:${item.url}",
                                                    sourceKind = "provider",
                                                    providerId = curProvId,
                                                    contentUrl = item.url,
                                                    title = title,
                                                    poster = poster,
                                                    type = "serie",
                                                    season = ep.seasonNumber,
                                                    episode = ep.episodeNumber,
                                                    episodeTitle = ep.name.ifBlank { "Episodio ${ep.episodeNumber}" },
                                                    watchKey = wk,
                                                ),
                                            )
                                        )
                                    }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.width(124.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                                    NetImage(ep.image?.takeIf { it.isNotBlank() } ?: displayBackdrop, Modifier.fillMaxSize())
                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (watched) .55f else .3f)))
                                    Icon(
                                        if (watched) Icons.Filled.Replay else Icons.Filled.PlayCircle, null,
                                        tint = Color.White, modifier = Modifier.align(Alignment.Center).size(30.dp),
                                    )
                                    if (watched) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Accent),
                                            contentAlignment = Alignment.Center,
                                        ) { Icon(Icons.Filled.Check, null, tint = OnAccent, modifier = Modifier.size(13.dp)) }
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
                                        "${ep.episodeNumber}. ${ep.name.ifBlank { "Episodio ${ep.episodeNumber}" }}",
                                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = if (watched) TextMuted else TextMain,
                                    )
                                    when {
                                        watched -> Text("Visto", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        partial -> Text("Quedan ${entry!!.remainingMin} min", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                IconButton(onClick = { vm.toggleWatched(wk) }) {
                                    Icon(
                                        if (watched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                        null,
                                        tint = if (watched) Accent else TextMuted.copy(alpha = .7f),
                                    )
                                }
                            }
                        }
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
        val seriesTitle = d?.title?.ifBlank { item.title } ?: item.title
        val poster = d?.posterUrl?.ifBlank { item.posterUrl } ?: item.posterUrl
        val primaryEpNormalized = remember(state.epSources, curProvId, curProvName, ep.url) {
            state.epSources.mapIndexed { idx, src -> src.toNormalized(curProvId, curProvName, ep.url, idx) }
        }
        val unifiedEpSources = remember(primaryEpNormalized, state.alternativeEpSources, state.liveOutcomes) {
            SourcePrioritizer.sortSources(
                (primaryEpNormalized + state.alternativeEpSources).distinctBy { it.url.trim() },
                state.liveOutcomes,
            )
        }
        AlertDialog(
            onDismissRequest = { vm.clearSourceCheck(); vm.dismissEpisodeSources() },
            containerColor = Surface1,
            titleContentColor = TextMain,
            title = { Text("T${ep.seasonNumber} · E${ep.episodeNumber} — Elegir servidor", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val epCheck = state.checkState) {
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
                                        vm.clearSourceCheck()
                                        vm.dismissEpisodeSources()
                                        onPlay(epCheck.embedPlayable)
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
                    when {
                        state.loadingEpSources -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Accent)
                        }
                        state.epSourcesError != null && unifiedEpSources.isEmpty() -> Text(state.epSourcesError!!, color = Accent)
                        unifiedEpSources.isEmpty() -> Text("No se encontraron servidores", color = TextMuted)
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(unifiedEpSources.size) { idx ->
                                val src = unifiedEpSources[idx]
                                val playType = if (src.isDirect()) "direct" else "embed"
                                val wk = providerWatchKey(item.url, ep.seasonNumber, ep.episodeNumber)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Surface2)
                                        .border(1.dp, Line, RoundedCornerShape(12.dp))
                                        .clickable {
                                            val meta = ContinueWatchingMeta(
                                                slug = "prov:$curProvId:${item.url}",
                                                sourceKind = "provider",
                                                providerId = src.providerId,
                                                contentUrl = item.url,
                                                title = seriesTitle,
                                                poster = poster,
                                                type = "serie",
                                                season = ep.seasonNumber,
                                                episode = ep.episodeNumber,
                                                episodeTitle = ep.name.ifBlank { "Episodio ${ep.episodeNumber}" },
                                                serverName = "${src.serverName} [${src.providerName}]",
                                                serverLink = src.url,
                                                serverType = playType,
                                                headers = src.headers,
                                                watchKey = wk,
                                            )
                                            vm.checkSource(
                                                context,
                                                src,
                                                "$seriesTitle · T${ep.seasonNumber} E${ep.episodeNumber}",
                                                wk,
                                                meta,
                                                unifiedEpSources,
                                                autoPlayOnReady = true,
                                            ) { readyPlayable ->
                                                vm.dismissEpisodeSources()
                                                onPlay(readyPlayable)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.PlayArrow, null, tint = Accent, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        val normName = ServerNameNormalizer.normalizeServerName(src.serverName, src.url, src.mediaFormat, idx + 1)
                                        val normLang = ServerNameNormalizer.normalizeLanguage(src.language)
                                        val normQual = src.quality.takeIf { it.isNotBlank() && !it.equals("Auto", true) && !normName.contains(it, true) }.orEmpty()
                                        Text(
                                            listOf(normName, normLang, normQual).filter { it.isNotBlank() }.joinToString(" · "),
                                            color = TextMain,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(ServerNameNormalizer.normalizeProviderLabel(src.providerName, src.providerId), color = Accent, fontSize = 11.sp)
                                    }
                                    IconButton(
                                        onClick = {
                                            vm.dismissEpisodeSources()
                                            launchDownload(
                                                PendingDownload(
                                                    playable = SourceResolver.toPlayable(
                                                        source = src,
                                                        title = "$seriesTitle · T${ep.seasonNumber} E${ep.episodeNumber}",
                                                        watchKey = wk,
                                                        alternatives = unifiedEpSources,
                                                    ),
                                                    poster = poster,
                                                    season = ep.seasonNumber,
                                                    episode = ep.episodeNumber,
                                                    episodeTitle = ep.name.ifBlank { "Episodio ${ep.episodeNumber}" },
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
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { vm.dismissEpisodeSources() }) {
                    Text("Cerrar", color = TextMuted)
                }
            },
        )
    }
}
