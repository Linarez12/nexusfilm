package com.osbin.butaca.ui.sources

import android.content.Context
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.sources.ExtractionOutcomeKind
import com.osbin.butaca.data.sources.LinkCheckStatus
import com.osbin.butaca.data.sources.LinkItemState
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ProviderSearchReport
import com.osbin.butaca.data.sources.ResolutionOutcome
import com.osbin.butaca.data.sources.ServerGroup
import com.osbin.butaca.data.sources.ServerGrouper
import com.osbin.butaca.data.sources.ServerLinksRequest
import com.osbin.butaca.data.sources.ServerNameNormalizer
import com.osbin.butaca.data.sources.ServerSelectionRequest
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourceResolver
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.UserErrorMapper
import com.osbin.butaca.download.PendingDownload
import com.osbin.butaca.download.rememberDownloadLauncher
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerGroupsUiState(
    val loading: Boolean = true,
    val groups: List<ServerGroup> = emptyList(),
    val allSources: List<NormalizedSource> = emptyList(),
    val reports: List<ProviderSearchReport> = emptyList(),
    val error: String? = null,
)

class ServerGroupsViewModel : ViewModel() {
    private val app = ButacaApp.instance
    private val engine by lazy { app.searchEngine }
    private val _state = MutableStateFlow(ServerGroupsUiState())
    val state: StateFlow<ServerGroupsUiState> = _state.asStateFlow()

    private var loadedToken: String = ""
    private var loadJob: Job? = null

    fun load(token: String, req: ServerSelectionRequest, forceRefresh: Boolean = false) {
        if (loadedToken == token && !forceRefresh) return
        loadedToken = token
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val initial = req.initialSources
            if (initial.isNotEmpty() && !forceRefresh) {
                val initialGroups = ServerGrouper.groupSources(initial, req.contentType)
                _state.value = ServerGroupsUiState(
                    loading = true,
                    groups = initialGroups,
                    allSources = initial,
                )
            } else {
                _state.value = ServerGroupsUiState(loading = true)
            }

            fun mergeSources(found: List<NormalizedSource>): List<NormalizedSource> =
                (initial + found)
                    .filter { it.url.isNotBlank() }
                    .sortedBy { it.priority }
                    .distinctBy { it.url.trim().trimEnd('/').lowercase() }

            runCatching {
                val onProgress: suspend (com.osbin.butaca.data.sources.SourceSearchResult) -> Unit = { partial ->
                    val combined = mergeSources(partial.sources)
                    val groups = ServerGrouper.groupSources(combined, req.contentType)
                    _state.update {
                        it.copy(
                            loading = true,
                            groups = groups,
                            allSources = combined,
                            reports = partial.reports,
                            error = null,
                        )
                    }
                }
                val res = if (req.season != null && req.episode != null) {
                    engine.searchEpisodeSources(req.query, req.season, req.episode, forceRefresh = forceRefresh, onProgress = onProgress)
                } else {
                    engine.searchMovieSources(req.query, forceRefresh = forceRefresh, onProgress = onProgress)
                }
                val combined = mergeSources(res.sources)
                val groups = ServerGrouper.groupSources(combined, req.contentType)
                req.query.tmdbId?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let { tmdbNumericId ->
                    val checkedIds = res.reports.filter { it.error == null }.map { it.providerId }.toSet()
                    if (checkedIds.isNotEmpty()) {
                        val mType = if (req.query.isSeries) com.osbin.butaca.data.tmdb.TmdbMediaType.TV
                        else com.osbin.butaca.data.tmdb.TmdbMediaType.MOVIE
                        app.availabilityIndex.upsertFromSources(
                            tmdbId = tmdbNumericId,
                            mediaType = mType,
                            title = req.query.title,
                            originalTitle = req.query.originalTitle.orEmpty(),
                            releaseYear = req.query.releaseYear,
                            sources = combined,
                            checkedProviderIds = checkedIds,
                            seasonNumber = req.season,
                            episodeNumber = req.episode,
                        )
                    }
                }
                Triple(groups, combined, res.reports)
            }.onSuccess { (groups, combined, reports) ->
                _state.value = ServerGroupsUiState(
                    loading = false,
                    groups = groups,
                    allSources = combined,
                    reports = reports,
                    error = if (groups.isEmpty()) "No se encontraron servidores disponibles para este título." else null,
                )
            }.onFailure { e ->
                if (e is CancellationException) throw e
                val fallback = ServerGrouper.groupSources(initial, req.contentType)
                _state.value = ServerGroupsUiState(
                    loading = false,
                    groups = fallback,
                    allSources = initial,
                    error = if (fallback.isEmpty()) UserErrorMapper.fromResolutionReason(e.message.orEmpty(), e) else null,
                )
            }
        }
    }
}

@Composable
fun ServerGroupsScreen(
    token: String,
    request: ServerSelectionRequest?,
    onBack: () -> Unit,
    onSelectGroup: (ServerLinksRequest) -> Unit,
    vm: ServerGroupsViewModel = viewModel(key = "srv-groups-$token"),
) {
    if (request == null) {
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("No se pudo cargar la lista de servidores.", color = TextMuted)
                OutlinedButton(onClick = onBack) { Text("Volver", color = TextMain) }
            }
        }
        return
    }

    LaunchedEffect(token) { vm.load(token, request) }
    val state by vm.state.collectAsState()
    var reportOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (reportOpen) {
        com.osbin.butaca.ui.components.ReportContentDialog(
            tmdbId = request.query.tmdbId?.toIntOrNull() ?: 0,
            mediaType = if (request.query.isSeries) "tv" else "movie",
            title = request.title,
            season = request.season ?: 0,
            episode = request.episode ?: 0,
            defaultReason = if (state.groups.isEmpty()) "sin_servidores" else "enlace_caido",
            onDismiss = { reportOpen = false },
            onSubmitted = { msg ->
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }

    val byServer = state.groups.groupBy { it.key.serverDisplayName }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (request.forDownload) "Descargar · Servidores" else "Servidores disponibles",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextMain,
                    fontWeight = FontWeight.Bold,
                )
                val desc = if (request.subtitle.isNotBlank()) "${request.title} · ${request.subtitle}" else request.title
                Text(desc, color = TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { reportOpen = true }) {
                Icon(Icons.Outlined.Flag, "Reportar problema", tint = TextMuted)
            }
            IconButton(onClick = { vm.load(token, request, forceRefresh = true) }, enabled = !state.loading) {
                Icon(Icons.Filled.Refresh, "Actualizar", tint = Accent)
            }
        }

        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
            Text(
                text = if (state.reports.isEmpty()) {
                    "Buscando servidores en proveedores activos…"
                } else {
                    "Buscando servidores… (${state.reports.size} proveedores consultados)"
                },
                color = TextMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        } else if (state.reports.isNotEmpty()) {
            val summary = state.reports.joinToString(" · ") { r ->
                val label = ServerNameNormalizer.normalizeProviderLabel(r.providerName, r.providerId)
                when {
                    r.error != null -> "$label: error"
                    r.foundCount > 0 -> "$label: ${r.foundCount}"
                    else -> "$label: 0"
                }
            }
            Text(
                text = summary,
                color = TextMuted,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        when {
            !state.loading && state.groups.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(state.error ?: "No se encontraron servidores disponibles.", color = TextMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { vm.load(token, request, forceRefresh = true) }) {
                                Text("Reintentar", color = Accent)
                            }
                            OutlinedButton(onClick = { reportOpen = true }) {
                                Text("Reportar", color = TextMain)
                            }
                            OutlinedButton(onClick = onBack) {
                                Text("Volver", color = TextMain)
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(byServer.entries.toList(), key = { it.key }) { (serverName, langGroups) ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Surface1)
                                .border(1.dp, Line, RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    serverName,
                                    color = TextMain,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                val totalLinks = langGroups.sumOf { it.sources.size }
                                Text(
                                    if (totalLinks == 1) "1 enlace" else "$totalLinks enlaces",
                                    color = Accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            langGroups.forEach { grp ->
                                val count = grp.sources.size
                                val countLabel = if (count == 1) "1 enlace" else "$count enlaces"
                                val providersLabel = grp.sources
                                    .map { ServerNameNormalizer.normalizeProviderLabel(it.providerName, it.providerId) }
                                    .filter { it.isNotBlank() }
                                    .distinct()
                                    .joinToString(" · ")

                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Surface2)
                                        .border(1.dp, Line, RoundedCornerShape(12.dp))
                                        .clickable {
                                            onSelectGroup(
                                                ServerLinksRequest(
                                                    title = request.title,
                                                    subtitle = request.subtitle,
                                                    watchKey = request.watchKey,
                                                    group = grp,
                                                    allSources = state.allSources,
                                                    continueMetaTemplate = request.continueMetaTemplate,
                                                    forDownload = request.forDownload,
                                                    posterUrl = request.posterUrl.ifBlank { request.continueMetaTemplate?.poster.orEmpty() },
                                                    season = request.season,
                                                    episode = request.episode,
                                                    episodeTitle = request.continueMetaTemplate?.episodeTitle,
                                                )
                                            )
                                        }
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Language, null, tint = Accent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "${grp.key.language} — $countLabel",
                                            color = TextMain,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (providersLabel.isNotBlank()) {
                                            Text(
                                                "Origen: $providersLabel",
                                                color = TextMuted,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

data class ServerLinksUiState(
    val items: List<LinkItemState> = emptyList(),
    val selectedIndex: Int = 0,
    val isChecking: Boolean = false,
    val activePlayable: Playable? = null,
    val statusBanner: String? = null,
    val allExhausted: Boolean = false,
)

class ServerLinksViewModel : ViewModel() {
    private val _state = MutableStateFlow(ServerLinksUiState())
    val state: StateFlow<ServerLinksUiState> = _state.asStateFlow()

    private var initializedToken: String = ""
    private var checkJob: Job? = null

    fun init(context: Context, token: String, req: ServerLinksRequest) {
        if (initializedToken == token) return
        initializedToken = token
        val initialItems = req.group.sources.mapIndexed { idx, src ->
            LinkItemState(index = idx, source = src, status = LinkCheckStatus.PENDING)
        }
        _state.value = ServerLinksUiState(items = initialItems, selectedIndex = 0)
        if (!req.forDownload) {
            startAutoSequence(context, req, startIndex = 0)
        } else {
            _state.update {
                it.copy(statusBanner = "Toca un enlace para extraer y descargar el video.")
            }
        }
    }

    fun selectManualLink(context: Context, req: ServerLinksRequest, originalIndex: Int) {
        val currentItems = _state.value.items
        val existing = currentItems.firstOrNull { it.index == originalIndex } ?: return

        // Cancelar cualquier verificación previa en curso antes de iniciar la elegida manualmente
        checkJob?.cancel()

        if (existing.playable != null &&
            (existing.status == LinkCheckStatus.HLS_AVAILABLE ||
                existing.status == LinkCheckStatus.DIRECT_AVAILABLE ||
                existing.status == LinkCheckStatus.WEBVIEW_READY ||
                existing.status == LinkCheckStatus.VERIFICATION_REQUIRED)
        ) {
            _state.update {
                it.copy(
                    selectedIndex = originalIndex,
                    isChecking = false,
                    activePlayable = existing.playable,
                    statusBanner = existing.message,
                    allExhausted = false,
                )
            }
            return
        }

        checkJob = viewModelScope.launch {
            resolveSingleAt(context, req, originalIndex, autoAdvanceOnFail = false)
        }
    }

    private fun startAutoSequence(context: Context, req: ServerLinksRequest, startIndex: Int) {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            val total = _state.value.items.size
            var idx = startIndex
            while (idx < total) {
                val shouldContinue = resolveSingleAt(context, req, idx, autoAdvanceOnFail = true)
                if (!shouldContinue) return@launch
                idx++
            }
            _state.update {
                it.copy(
                    isChecking = false,
                    activePlayable = null,
                    allExhausted = true,
                    statusBanner = "Ningún enlace de este servidor respondió. Probá con otro servidor.",
                )
            }
        }
    }

    /**
     * Resuelve un único enlace de forma secuencial.
     * Retorna true si falló definitivamente y en modo automático debe pasar al siguiente enlace.
     */
    private suspend fun resolveSingleAt(
        context: Context,
        req: ServerLinksRequest,
        index: Int,
        autoAdvanceOnFail: Boolean,
    ): Boolean {
        val item = _state.value.items.firstOrNull { it.index == index } ?: return false
        val src = item.source

        _state.update { st ->
            st.copy(
                selectedIndex = index,
                isChecking = true,
                activePlayable = null,
                allExhausted = false,
                statusBanner = "Comprobando enlace ${index + 1}...",
                items = st.items.map { it ->
                    when {
                        it.index == index -> it.copy(status = LinkCheckStatus.CHECKING, message = "Comprobando...")
                        it.status == LinkCheckStatus.CHECKING -> it.copy(status = LinkCheckStatus.PENDING, message = null)
                        else -> it
                    }
                },
            )
        }

        val fullTitle = if (req.subtitle.isNotBlank()) "${req.title} · ${req.subtitle}" else req.title
        val meta = buildMeta(req.continueMetaTemplate, src, req.watchKey)

        val outcome = SourceResolver.resolve(
            context = context,
            source = src,
            title = fullTitle,
            watchKey = req.watchKey,
            continueMeta = meta,
            resumePositionMs = 0L,
            alternatives = req.allSources,
        )

        return when (outcome) {
            is ResolutionOutcome.Success -> {
                val p = outcome.media.playable
                val kind = SourceResolver.classifyKind(p.url, p.mimeType)
                val isHls = kind == ExtractionOutcomeKind.HLS_DIRECT
                val newStatus = if (isHls) LinkCheckStatus.HLS_AVAILABLE else LinkCheckStatus.DIRECT_AVAILABLE
                val okMsg = when {
                    p.type == "youtube" -> "Disponible (YouTube)"
                    isHls -> "HLS disponible"
                    else -> "Fuente directa disponible"
                }
                _state.update { st ->
                    val updated = st.items.map {
                        if (it.index == index) it.copy(status = newStatus, message = okMsg, playable = p) else it
                    }.sortedBy { statusSortRank(it.status, it.index) }
                    st.copy(
                        isChecking = false,
                        activePlayable = p,
                        statusBanner = okMsg,
                        items = updated,
                    )
                }
                false
            }
            is ResolutionOutcome.EmbedAvailable -> {
                val p = outcome.embedPlayable
                val msg = "Disponible en WebView"
                _state.update { st ->
                    val updated = st.items.map {
                        if (it.index == index) it.copy(status = LinkCheckStatus.WEBVIEW_READY, message = msg, playable = p) else it
                    }.sortedBy { statusSortRank(it.status, it.index) }
                    st.copy(
                        isChecking = false,
                        activePlayable = p,
                        statusBanner = outcome.reason,
                        items = updated,
                    )
                }
                false
            }
            is ResolutionOutcome.HumanVerificationRequired -> {
                val p = outcome.embedPlayable
                _state.update { st ->
                    val updated = st.items.map {
                        if (it.index == index) it.copy(status = LinkCheckStatus.VERIFICATION_REQUIRED, message = "Requiere verificación humana", playable = p) else it
                    }.sortedBy { statusSortRank(it.status, it.index) }
                    st.copy(
                        isChecking = false,
                        activePlayable = p,
                        statusBanner = outcome.reason,
                        items = updated,
                    )
                }
                // Nunca avanzar automáticamente si requiere verificación humana (CAPTCHA)
                false
            }
            is ResolutionOutcome.Failed -> {
                val isExpired = outcome.source.availability == SourceAvailability.EXPIRED
                val newStatus = if (isExpired) LinkCheckStatus.EXPIRED else LinkCheckStatus.ERROR
                val friendly = UserErrorMapper.fromResolutionReason(outcome.reason)
                _state.update { st ->
                    val updated = st.items.map {
                        if (it.index == index) it.copy(status = newStatus, message = friendly, playable = null) else it
                    }.sortedBy { statusSortRank(it.status, it.index) }
                    st.copy(
                        isChecking = false,
                        activePlayable = null,
                        statusBanner = friendly,
                        items = updated,
                    )
                }
                autoAdvanceOnFail
            }
        }
    }

    private fun statusSortRank(status: LinkCheckStatus, index: Int): Int {
        val tier = when (status) {
            LinkCheckStatus.HLS_AVAILABLE -> 0
            LinkCheckStatus.DIRECT_AVAILABLE -> 1
            LinkCheckStatus.CHECKING -> 2
            LinkCheckStatus.PENDING -> 3
            LinkCheckStatus.WEBVIEW_READY -> 4
            LinkCheckStatus.VERIFICATION_REQUIRED -> 5
            LinkCheckStatus.EXPIRED, LinkCheckStatus.ERROR -> 6
        }
        return tier * 1000 + index
    }

    private fun buildMeta(
        template: ContinueWatchingMeta?,
        src: NormalizedSource,
        watchKey: String,
    ): ContinueWatchingMeta? {
        val base = template ?: return null
        val pType = if (src.isDirect()) "direct" else if (src.mediaFormat == MediaFormat.YOUTUBE) "youtube" else "embed"
        return base.copy(
            providerId = src.providerId,
            serverName = ServerNameNormalizer.formatSingle(src),
            serverLink = src.url,
            serverType = pType,
            headers = src.headers,
            watchKey = watchKey,
        )
    }

    override fun onCleared() {
        checkJob?.cancel()
        super.onCleared()
    }
}

@Composable
fun ServerLinksScreen(
    token: String,
    request: ServerLinksRequest?,
    onBack: () -> Unit,
    onPlay: (Playable) -> Unit,
    vm: ServerLinksViewModel = viewModel(key = "srv-links-$token"),
) {
    if (request == null) {
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("No se encontraron enlaces para este servidor.", color = TextMuted)
                OutlinedButton(onClick = onBack) { Text("Volver", color = TextMain) }
            }
        }
        return
    }

    val context = LocalContext.current
    val launchDownload = rememberDownloadLauncher()
    LaunchedEffect(token) { vm.init(context, token, request) }
    val state by vm.state.collectAsState()
    var reportOpen by remember { mutableStateOf(false) }

    fun triggerDownload(item: LinkItemState) {
        val src = item.source
        val fullTitle = if (request.subtitle.isNotBlank()) "${request.title} · ${request.subtitle}" else request.title
        val playable = item.playable ?: Playable(
            url = src.url,
            type = when {
                src.isDirect() -> "direct"
                src.mediaFormat == MediaFormat.YOUTUBE -> "youtube"
                else -> "embed"
            },
            title = fullTitle,
            key = request.watchKey,
            headers = src.headers,
            mimeType = src.mimeType,
            sourceUrl = src.url,
        )
        launchDownload(
            PendingDownload(
                playable = playable,
                poster = request.posterUrl.ifBlank { request.continueMetaTemplate?.poster.orEmpty() },
                season = request.season,
                episode = request.episode,
                episodeTitle = request.episodeTitle ?: request.continueMetaTemplate?.episodeTitle,
            )
        )
    }

    if (reportOpen) {
        com.osbin.butaca.ui.components.ReportContentDialog(
            title = request.title,
            serverName = request.group.key.serverDisplayName,
            defaultReason = "enlace_caido",
            onDismiss = { reportOpen = false },
            onSubmitted = { msg ->
                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "${request.group.key.serverDisplayName} · ${request.group.key.language.uppercase()}",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextMain,
                    fontWeight = FontWeight.Bold,
                )
                val desc = if (request.subtitle.isNotBlank()) "${request.title} · ${request.subtitle}" else request.title
                Text(desc, color = TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        if (state.isChecking) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
        }

        state.statusBanner?.let { msg ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    msg,
                    color = if (state.allExhausted) Accent else TextMuted,
                    fontSize = 13.sp,
                )
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.items, key = { "${it.index}:${it.source.id}" }) { item ->
                val isSelected = item.index == state.selectedIndex
                val provLabel = ServerNameNormalizer.normalizeProviderLabel(item.source.providerName, item.source.providerId)
                val qual = item.source.quality.takeIf { it.isNotBlank() && !it.equals("Auto", true) }.orEmpty()
                val statusText = when (item.status) {
                    LinkCheckStatus.PENDING -> "Pendiente"
                    LinkCheckStatus.CHECKING -> "Comprobando..."
                    LinkCheckStatus.HLS_AVAILABLE -> "HLS disponible"
                    LinkCheckStatus.DIRECT_AVAILABLE -> item.message ?: "Fuente directa disponible"
                    LinkCheckStatus.WEBVIEW_READY -> "Disponible en WebView"
                    LinkCheckStatus.VERIFICATION_REQUIRED -> "Requiere verificación humana"
                    LinkCheckStatus.EXPIRED -> "Enlace caducado"
                    LinkCheckStatus.ERROR -> item.message ?: "No disponible"
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Accent.copy(alpha = 0.14f) else Surface1)
                        .border(1.dp, if (isSelected) Accent else Line, RoundedCornerShape(14.dp))
                        .clickable {
                            if (request.forDownload) {
                                triggerDownload(item)
                            } else {
                                vm.selectManualLink(context, request, item.index)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(Surface2),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (item.status) {
                            LinkCheckStatus.CHECKING -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                            LinkCheckStatus.HLS_AVAILABLE, LinkCheckStatus.DIRECT_AVAILABLE, LinkCheckStatus.WEBVIEW_READY ->
                                Icon(Icons.Filled.CheckCircle, null, tint = Accent, modifier = Modifier.size(18.dp))
                            LinkCheckStatus.VERIFICATION_REQUIRED ->
                                Icon(Icons.Filled.VerifiedUser, null, tint = Accent, modifier = Modifier.size(18.dp))
                            LinkCheckStatus.EXPIRED, LinkCheckStatus.ERROR ->
                                Icon(Icons.Filled.ErrorOutline, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                            LinkCheckStatus.PENDING ->
                                Text("${item.index + 1}", color = TextMuted, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        val titleRow = buildString {
                            append("Enlace ${item.index + 1}")
                            if (qual.isNotBlank()) append(" · ").append(qual)
                            if (provLabel.isNotBlank()) append(" · ").append(provLabel)
                        }
                        Text(titleRow, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            statusText,
                            color = when (item.status) {
                                LinkCheckStatus.HLS_AVAILABLE,
                                LinkCheckStatus.DIRECT_AVAILABLE,
                                LinkCheckStatus.WEBVIEW_READY,
                                LinkCheckStatus.VERIFICATION_REQUIRED -> Accent
                                else -> TextMuted
                            },
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .background(Surface1)
                .border(1.dp, Line)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (request.forDownload) {
                val targetItem = state.items.getOrNull(state.selectedIndex) ?: state.items.firstOrNull()
                GradientButton(
                    onClick = { targetItem?.let(::triggerDownload) },
                    enabled = targetItem != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Filled.Download, null, tint = OnAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Descargar enlace",
                        color = OnAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
            } else if (state.allExhausted) {
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Volver a servidores", color = TextMain, fontWeight = FontWeight.Bold)
                }
            } else {
                GradientButton(
                    onClick = { state.activePlayable?.let(onPlay) },
                    enabled = !state.isChecking && state.activePlayable != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = OnAccent)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (state.isChecking) "Comprobando enlace..." else "Reproducir",
                        color = OnAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
            }
        }
    }
}
