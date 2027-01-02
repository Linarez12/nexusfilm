package com.osbin.butaca.ui.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ResolutionOutcome
import com.osbin.butaca.data.sources.ServerNameNormalizer
import com.osbin.butaca.data.sources.SourceResolver
import com.osbin.butaca.data.sources.UserErrorMapper
import com.osbin.butaca.ui.detail.openYouTube
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.util.IframeStreamExtractor
import com.osbin.butaca.util.OkHttpDataSource

private sealed interface PlaybackMode {
    data object Extracting : PlaybackMode
    data class Native(val stream: IframeStreamExtractor.ExtractedStream) : PlaybackMode
    data class WebEmbed(val url: String, val allowAutoSwitchToNative: Boolean = true) : PlaybackMode
}

/**
 * type = "direct"  -> ExoPlayer nativo (mp4, m3u8, mpd, webm)
 * type = "youtube" -> abre la app de YouTube
 * type = "embed"   -> intenta extraer stream directo para ExoPlayer nativo o usa EmbedPlayer interactivo con AdBlock
 */
@Composable
fun PlayerScreen(
    url: String,
    type: String,
    title: String,
    onBack: () -> Unit,
    watchKey: String = "",
    initialHeaders: Map<String, String> = emptyMap(),
    initialSubtitles: List<String> = emptyList(),
    initialMimeType: String? = null,
    sourceUrl: String = "",
    continueMeta: com.osbin.butaca.data.ContinueWatchingMeta? = null,
    resumePositionMs: Long = 0L,
    partyCode: String = "",
    alternativeSources: List<NormalizedSource> = emptyList(),
    skipPreExtract: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Lo que se está viendo ahora (cambia al pasar al siguiente capítulo o al cambiar de fuente sin salir del reproductor)
    data class Current(
        val url: String, val type: String, val title: String, val key: String,
        val headers: Map<String, String>, val subtitles: List<String>, val mime: String?, val source: String,
        val meta: com.osbin.butaca.data.ContinueWatchingMeta?, val resume: Long, val party: String,
        val alternatives: List<NormalizedSource> = emptyList(),
        val skipPreExtract: Boolean = false,
    )
    var cur by remember {
        mutableStateOf(
            Current(
                url, type, title, watchKey, initialHeaders, initialSubtitles,
                initialMimeType, sourceUrl, continueMeta, resumePositionMs, partyCode, alternativeSources, skipPreExtract,
            )
        )
    }
    var triedUrls by remember(cur.key) {
        mutableStateOf(setOf(cur.url.trim(), cur.source.trim()).filter { it.isNotBlank() }.toSet())
    }
    var showSourcePicker by remember { mutableStateOf(false) }
    var pickerResumePosMs by remember { mutableStateOf(0L) }
    var switchingSource by remember { mutableStateOf(false) }
    var switchStatusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(switchStatusMsg, switchingSource) {
        if (!switchingSource && switchStatusMsg != null) {
            kotlinx.coroutines.delay(4_000)
            switchStatusMsg = null
        }
    }

    fun switchToSource(src: NormalizedSource, preservePosMs: Long?) {
        if (switchingSource) return
        scope.launch {
            switchingSource = true
            val friendlyLabel = ServerNameNormalizer.formatSingle(src)
            switchStatusMsg = "Cambiando a $friendlyLabel..."
            triedUrls = triedUrls + src.url.trim()
            val watchPos = com.osbin.butaca.ButacaApp.instance.watch.get(cur.key)?.pos ?: 0L
            val targetPos = (preservePosMs?.takeIf { it > 0L } ?: maxOf(watchPos, cur.resume))
                .coerceAtLeast(0L)
            when (
                val outcome = SourceResolver.resolve(
                    context = context,
                    source = src,
                    title = cur.title,
                    watchKey = cur.key,
                    continueMeta = cur.meta,
                    resumePositionMs = targetPos,
                    alternatives = cur.alternatives,
                )
            ) {
                is ResolutionOutcome.Success -> {
                    val p = outcome.media.playable
                    cur = cur.copy(
                        url = p.url,
                        type = p.type,
                        headers = p.headers,
                        subtitles = p.subtitles,
                        mime = p.mimeType,
                        source = p.sourceUrl,
                        meta = p.continueMeta,
                        resume = targetPos,
                        skipPreExtract = p.skipPreExtract,
                    )
                    switchStatusMsg = null
                }
                is ResolutionOutcome.EmbedAvailable -> {
                    val p = outcome.embedPlayable
                    cur = cur.copy(
                        url = p.url,
                        type = p.type,
                        headers = p.headers,
                        subtitles = p.subtitles,
                        mime = p.mimeType,
                        source = p.sourceUrl,
                        meta = p.continueMeta,
                        resume = targetPos,
                        skipPreExtract = p.skipPreExtract,
                    )
                    switchStatusMsg = null
                }
                is ResolutionOutcome.HumanVerificationRequired -> {
                    val p = outcome.embedPlayable
                    cur = cur.copy(
                        url = p.url,
                        type = p.type,
                        headers = p.headers,
                        subtitles = p.subtitles,
                        mime = p.mimeType,
                        source = p.sourceUrl,
                        meta = p.continueMeta,
                        resume = targetPos,
                        skipPreExtract = p.skipPreExtract,
                    )
                    switchStatusMsg = outcome.reason
                }
                is ResolutionOutcome.Failed -> {
                    switchStatusMsg = UserErrorMapper.fromResolutionReason(outcome.reason)
                }
            }
            switchingSource = false
        }
    }

    // Progreso "visto" y "Seguir viendo": el reproductor nativo lo guarda solo; aquí se pasan los metadatos
    LaunchedEffect(cur.meta) {
        val m = cur.meta
        if (m != null) {
            runCatching {
                com.osbin.butaca.ButacaApp.instance.continueWatching.saveFromMeta(m, pos = cur.resume, dur = 0L)
            }
        }
    }

    // Siguiente capítulo de una serie de tu WordPress (clave "id:temporada:capítulo")
    var next by remember(cur.key) { mutableStateOf<PlayerExtras.Next?>(null) }
    LaunchedEffect(cur.key) {
        val parsed = PlayerExtras.parseEpisodeKey(cur.key) ?: return@LaunchedEffect
        next = runCatching {
            val d = com.osbin.butaca.ButacaApp.instance.api.item(parsed.first)
            PlayerExtras.nextEpisode(d, cur.key, cur.meta?.serverName.orEmpty(), cur.meta)
        }.getOrNull()
    }
    val nextInfo = remember(next) { next?.let { n ->
        NextEpisodeInfo(
            label = "T${n.season} E${n.episode}",
            episodeTitle = n.episodeTitle,
            thumb = n.thumb,
            play = {
                val p = n.playable
                cur = Current(
                    url = p.url,
                    type = p.type,
                    title = p.title,
                    key = p.key,
                    headers = p.headers,
                    subtitles = p.subtitles,
                    mime = p.mimeType,
                    source = p.sourceUrl,
                    meta = p.continueMeta,
                    resume = 0L,
                    party = "",
                    alternatives = p.alternativeSources,
                )
            },
        )
    } }

    androidx.compose.runtime.key(cur.key, cur.url, cur.type) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.osbin.butaca.data.LocalWatchKey provides cur.key,
            com.osbin.butaca.data.LocalContinueMeta provides cur.meta,
            com.osbin.butaca.data.LocalResumePosMs provides cur.resume,
            LocalNextEpisode provides nextInfo,
        ) {
            WebWatchFallback(cur.key)
            PlayerScreenContent(
                url = cur.url,
                type = cur.type,
                title = cur.title,
                onBack = onBack,
                watchKey = cur.key,
                initialHeaders = cur.headers,
                initialSubtitles = cur.subtitles,
                initialMimeType = cur.mime,
                sourceUrl = cur.source,
                partyCode = cur.party,
                hasAlternatives = cur.alternatives.size > 1,
                skipPreExtract = cur.skipPreExtract,
                onOpenSources = if (cur.alternatives.size > 1) {
                    { posMs ->
                        pickerResumePosMs = posMs
                        showSourcePicker = true
                    }
                } else null,
                onTryAlternativeOnError = { posMs ->
                    val nextAlt = cur.alternatives.firstOrNull { alt ->
                        val u = alt.url.trim()
                        u.isNotBlank() && u !in triedUrls
                    }
                    if (nextAlt != null) {
                        switchToSource(nextAlt, posMs)
                        true
                    } else {
                        false
                    }
                },
            )
        }
    }

    if (switchingSource || switchStatusMsg != null) {
        Box(Modifier.fillMaxSize().padding(top = 64.dp), contentAlignment = Alignment.TopCenter) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC141210))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (switchingSource) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                }
                Text(switchStatusMsg.orEmpty(), color = Color.White)
            }
        }
    }

    if (showSourcePicker && cur.alternatives.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showSourcePicker = false },
            containerColor = Surface1,
            titleContentColor = TextMain,
            title = { Text("Cambiar de fuente (${cur.alternatives.size})", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(cur.alternatives.size) { idx ->
                        val src = cur.alternatives[idx]
                        val isCurrent = src.url.trim() == cur.source.trim() || src.url.trim() == cur.url.trim()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) Accent.copy(alpha = 0.18f) else Surface2)
                                .border(1.dp, if (isCurrent) Accent else Line, RoundedCornerShape(12.dp))
                                .clickable {
                                    showSourcePicker = false
                                    if (!isCurrent) {
                                        switchToSource(src, pickerResumePosMs.takeIf { it > 0L })
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                val srvTitle = ServerNameNormalizer.normalizeServerName(src.serverName, src.url, src.mediaFormat, idx + 1)
                                val srvLang = ServerNameNormalizer.normalizeLanguage(src.language)
                                val srvQual = src.quality.takeIf { it.isNotBlank() && !it.equals("Auto", true) && !srvTitle.contains(it, true) }.orEmpty()
                                Text(
                                    listOf(srvTitle, srvLang, srvQual).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = TextMain,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(ServerNameNormalizer.normalizeProviderLabel(src.providerName, src.providerId), color = Accent)
                            }
                            if (isCurrent) {
                                Text("En uso", color = Accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { showSourcePicker = false }) {
                    Text("Cerrar", color = TextMuted)
                }
            },
        )
    }
}

/**
 * En el reproductor web no se puede leer el tiempo del video. Si estuvo abierto
 * al menos 8 minutos y nadie reportó progreso, se marca como visto al salir.
 */
@Composable
private fun WebWatchFallback(watchKey: String) {
    if (watchKey.isBlank()) return
    androidx.compose.runtime.DisposableEffect(watchKey) {
        val started = System.currentTimeMillis()
        onDispose {
            val app = com.osbin.butaca.ButacaApp.instance
            app.appScope.launch {
                val entry = app.watch.get(watchKey)
                val nativeReported = entry != null && entry.dur > 0 && entry.at >= started
                if (!nativeReported && System.currentTimeMillis() - started >= 8 * 60_000L) {
                    app.watch.setWatched(watchKey, true)
                }
            }
        }
    }
}

@Composable
private fun PlayerScreenContent(
    url: String,
    type: String,
    title: String,
    onBack: () -> Unit,
    watchKey: String = "",
    initialHeaders: Map<String, String> = emptyMap(),
    initialSubtitles: List<String> = emptyList(),
    initialMimeType: String? = null,
    sourceUrl: String = "",
    partyCode: String = "",
    hasAlternatives: Boolean = false,
    skipPreExtract: Boolean = false,
    onOpenSources: ((Long) -> Unit)? = null,
    onTryAlternativeOnError: ((Long) -> Boolean)? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val resolvedUrl = remember(url) { IframeStreamExtractor.decodeIfNeeded(url) }
    val effectiveSourceUrl = remember(resolvedUrl, type, sourceUrl) {
        sourceUrl.ifBlank { if (type == "embed") resolvedUrl else "" }
    }
    val effectiveKey = remember(watchKey, effectiveSourceUrl, resolvedUrl) {
        watchKey.ifBlank { "ext:${effectiveSourceUrl.ifBlank { resolvedUrl }.hashCode()}" }
    }

    if (type == "youtube") {
        LaunchedEffect(resolvedUrl) {
            val id = Regex("""(?:youtu\.be/|v=|embed/|shorts/)([\w-]{11})""").find(resolvedUrl)?.groupValues?.get(1) ?: resolvedUrl
            openYouTube(context, id)
            onBack()
        }
        return
    }

    var retriedGuestExtract by remember(resolvedUrl, partyCode) { mutableStateOf(false) }
    var promotedFromWebEmbed by remember(resolvedUrl) { mutableStateOf(false) }
    var extractTarget by remember(resolvedUrl) { mutableStateOf(resolvedUrl) }

    var mode by remember(resolvedUrl, type) {
        mutableStateOf<PlaybackMode>(
            when {
                type == "local" || type == "direct" || IframeStreamExtractor.isDirectStreamUrl(resolvedUrl) ->
                    PlaybackMode.Native(
                        IframeStreamExtractor.ExtractedStream(
                            url = resolvedUrl,
                            headers = initialHeaders,
                            subtitles = initialSubtitles,
                            mimeType = initialMimeType,
                        )
                    )
                skipPreExtract || IframeStreamExtractor.shouldSkipHeadlessExtraction(resolvedUrl) ->
                    PlaybackMode.WebEmbed(resolvedUrl, allowAutoSwitchToNative = true)
                else ->
                    PlaybackMode.Extracting
            }
        )
    }

    LaunchedEffect(mode, extractTarget) {
        if (mode is PlaybackMode.Extracting) {
            val extracted = IframeStreamExtractor.extract(context, extractTarget)
            if (mode is PlaybackMode.Extracting) {
                mode = if (extracted != null) {
                    val merged = if (initialHeaders.isEmpty()) extracted
                    else extracted.copy(headers = initialHeaders + extracted.headers)
                    PlaybackMode.Native(merged)
                } else {
                    PlaybackMode.WebEmbed(extractTarget, allowAutoSwitchToNative = true)
                }
            }
        }
    }

    // Pantalla completa horizontal mientras se reproduce
    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldOrientation = activity?.requestedOrientation
        val autoRotate = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(300) {
                com.osbin.butaca.ButacaApp.instance.settings.settings.first().playerAutoRotate
            }
        } ?: true
        if (autoRotate) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = oldOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = mode) {
            is PlaybackMode.Extracting -> {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(14.dp))
                    Text("Detectando reproductor nativo…", color = Color.White, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { mode = PlaybackMode.WebEmbed(resolvedUrl, allowAutoSwitchToNative = true) }) {
                        Text("Abrir en reproductor web", color = Color.White)
                    }
                }
                Row(
                    Modifier.statusBarsPadding().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White)
                    }
                    if (onOpenSources != null) {
                        Text(
                            "Fuentes",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99141210))
                                .clickable { onOpenSources(0L) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            is PlaybackMode.Native -> {
                val nativePartyArgs = remember(current.stream, title, effectiveKey, partyCode, effectiveSourceUrl) {
                    val args = com.osbin.butaca.data.party.PartyArgs(
                        url = current.stream.url,
                        type = "direct",
                        title = title,
                        key = effectiveKey,
                        joinCode = partyCode,
                        headers = com.osbin.butaca.data.party.PartyMath.sanitizeShareableHeaders(current.stream.headers),
                        subtitles = current.stream.subtitles,
                        mimeType = current.stream.mimeType.orEmpty(),
                        sourceUrl = effectiveSourceUrl,
                    )
                    if (com.osbin.butaca.data.party.PartyMath.isShareable(args.type, args.key, args.url)) args else null
                }
                val canFallbackToWeb = type == "embed" || effectiveSourceUrl.isNotBlank()
                androidx.compose.runtime.CompositionLocalProvider(
                    com.osbin.butaca.data.party.LocalPartyArgs provides nativePartyArgs,
                ) {
                    NativePlayer(
                        stream = current.stream,
                        title = title,
                        onBack = onBack,
                        onOpenSources = onOpenSources,
                        onOpenWeb = if (canFallbackToWeb) {
                            { mode = PlaybackMode.WebEmbed(effectiveSourceUrl.ifBlank { resolvedUrl }, allowAutoSwitchToNative = false) }
                        } else null,
                        onPlaybackError = { posMs, err ->
                            if (shouldInvalidateSourceCache(err)) {
                                SourceResolver.invalidateByUrl(current.stream.url)
                                if (effectiveSourceUrl.isNotBlank()) {
                                    SourceResolver.invalidateByUrl(effectiveSourceUrl)
                                }
                            }
                            val handled = onTryAlternativeOnError?.invoke(posMs) == true
                            if (!handled && canFallbackToWeb) {
                                val fallbackUrl = effectiveSourceUrl.ifBlank { resolvedUrl }
                                if (partyCode.isNotBlank() && effectiveSourceUrl.isNotBlank() && !retriedGuestExtract && !promotedFromWebEmbed) {
                                    retriedGuestExtract = true
                                    extractTarget = effectiveSourceUrl
                                    mode = PlaybackMode.Extracting
                                } else {
                                    mode = PlaybackMode.WebEmbed(fallbackUrl, allowAutoSwitchToNative = false)
                                }
                                true
                            } else {
                                handled
                            }
                        },
                    )
                }
            }

            is PlaybackMode.WebEmbed -> {
                var embedFullscreen by remember { mutableStateOf(false) }
                var expandTrigger by remember { mutableStateOf(0) }
                EmbedPlayer(
                    url = current.url,
                    allowAutoSwitchToNative = current.allowAutoSwitchToNative,
                    expandTrigger = expandTrigger,
                    onFullscreenChanged = { embedFullscreen = it },
                    onStreamDetected = { detected ->
                        if (current.allowAutoSwitchToNative) {
                            promotedFromWebEmbed = true
                            mode = PlaybackMode.Native(detected)
                        }
                    },
                )
                if (!embedFullscreen) {
                    Row(
                        Modifier.statusBarsPadding().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Color.White)
                        }
                        if (onOpenSources != null) {
                            Text(
                                "Fuentes",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x99141210))
                                    .clickable { onOpenSources(0L) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99141210))
                                .clickable { expandTrigger++ }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                Icons.Filled.Fullscreen,
                                contentDescription = "Pantalla completa",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                "Pantalla completa",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun shouldInvalidateSourceCache(e: PlaybackException): Boolean {
    return when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> true
        else -> false
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NativePlayer(
    stream: IframeStreamExtractor.ExtractedStream,
    title: String,
    onBack: () -> Unit,
    onOpenSources: ((Long) -> Unit)? = null,
    onOpenWeb: (() -> Unit)? = null,
    onPlaybackError: ((Long, PlaybackException) -> Boolean)? = null,
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }

    val player = remember(stream.url, stream.subtitles) {
        val ua = IframeStreamExtractor.headerIgnoreCase(stream.headers, "User-Agent")
            ?: IframeStreamExtractor.userAgentFor(stream.url)
        val extra = stream.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        val upstreamFactory = OkHttpDataSource.Factory(
            callFactory = IframeStreamExtractor.playerOkHttpClient,
            userAgent = ua,
            defaultRequestProperties = extra,
        )
        val dataSourceFactory = com.osbin.butaca.download.DownloadUtil.getCacheDataSourceFactory(
            context = context,
            upstreamFactory = upstreamFactory,
        )

        ExoPlayer.Builder(context)
            .build()
            .apply {
                val subConfigs = stream.subtitles.distinct().mapIndexed { idx, subUrl ->
                    val mime = IframeStreamExtractor.inferSubtitleMimeType(subUrl)
                    val (label, lang) = IframeStreamExtractor.inferSubtitleLabelAndLang(subUrl, idx)
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                        .setMimeType(mime)
                        .setLanguage(lang)
                        .setLabel(label)
                        .setSelectionFlags(if (idx == 0) C.SELECTION_FLAG_DEFAULT else 0)
                        .build()
                }
                val offlineReq = com.osbin.butaca.download.DownloadUtil.findCompletedDownloadRequest(context, stream.url)
                val resolvedMime = offlineReq?.mimeType ?: stream.mimeType ?: IframeStreamExtractor.inferMimeType(stream.url)
                val effectiveOfflineReq = if (offlineReq != null && offlineReq.mimeType == null && resolvedMime != null) {
                    androidx.media3.exoplayer.offline.DownloadRequest.Builder(offlineReq.id, offlineReq.uri)
                        .setMimeType(resolvedMime)
                        .setStreamKeys(offlineReq.streamKeys)
                        .setCustomCacheKey(offlineReq.customCacheKey)
                        .setData(offlineReq.data)
                        .build()
                } else {
                    offlineReq
                }
                val item = MediaItem.Builder().setUri(stream.url).apply {
                    if (resolvedMime != null) setMimeType(resolvedMime)
                    if (subConfigs.isNotEmpty()) setSubtitleConfigurations(subConfigs)
                }.build()
                val baseSource: MediaSource = if (effectiveOfflineReq != null) {
                    androidx.media3.exoplayer.offline.DownloadHelper.createMediaSource(effectiveOfflineReq, dataSourceFactory)
                } else {
                    when (resolvedMime) {
                        MimeTypes.APPLICATION_M3U8 -> HlsMediaSource.Factory(dataSourceFactory)
                            .setAllowChunklessPreparation(false)
                            .createMediaSource(item)
                        MimeTypes.APPLICATION_MPD -> DashMediaSource.Factory(dataSourceFactory)
                            .createMediaSource(item)
                        else -> DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
                    }
                }
                val mediaSource: MediaSource = if (subConfigs.isNotEmpty() &&
                    (resolvedMime == MimeTypes.APPLICATION_M3U8 || resolvedMime == MimeTypes.APPLICATION_MPD)
                ) {
                    // HlsMediaSource y DashMediaSource ignoran item.subtitleConfigurations; los fusionamos explícitamente
                    val subFactory = SingleSampleMediaSource.Factory(dataSourceFactory)
                    val subSources = subConfigs.map { subFactory.createMediaSource(it, C.TIME_UNSET) }
                    MergingMediaSource(baseSource, *subSources.toTypedArray())
                } else {
                    baseSource
                }
                setMediaSource(mediaSource)
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                android.util.Log.e("ButacaPlayer", "ExoPlayer error (${e.errorCodeName}) url=${stream.url}", e)
                val posMs = player.currentPosition.coerceAtLeast(0L)
                val handled = onPlaybackError?.invoke(posMs, e) == true
                if (!handled) {
                    error = UserErrorMapper.fromPlaybackException(e)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Interfaz propia de Butaca (antes: PlayerView con los controles de serie)
    val parts = title.split(" · ", limit = 2)
    val castSource = remember(stream) {
        com.osbin.butaca.cast.CastSource(
            url = stream.url,
            mime = stream.mimeType ?: IframeStreamExtractor.inferMimeType(stream.url),
            needsHeaders = stream.headers.keys.any { !it.equals("User-Agent", ignoreCase = true) },
            subtitles = stream.subtitles,
            headers = stream.headers,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(com.osbin.butaca.cast.LocalCastSource provides castSource) {
    ButacaPlayerUi(
        player = player,
        title = parts[0],
        subtitle = parts.getOrNull(1).orEmpty(),
        onBack = onBack,
        extraTopAction = if (onOpenSources != null || onOpenWeb != null) {
            {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onOpenSources != null) {
                        Text(
                            "Fuentes",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99141210))
                                .clickable { onOpenSources(player.currentPosition.coerceAtLeast(0L)) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                    if (onOpenWeb != null) {
                        Text(
                            "Web",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x99141210))
                                .clickable { onOpenWeb() }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        } else null,
    )
    }

    error?.let {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(it, color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = .7f)).padding(16.dp))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbedPlayer(
    url: String,
    allowAutoSwitchToNative: Boolean,
    expandTrigger: Int = 0,
    onFullscreenChanged: (Boolean) -> Unit = {},
    onStreamDetected: (IframeStreamExtractor.ExtractedStream) -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var hasLoadedOnce by remember(url) { mutableStateOf(false) }
    var currentMainUrl by remember(url) { mutableStateOf(url) }
    var detectedAlready by remember(url) { mutableStateOf(false) }
    var disposed by remember(url) { mutableStateOf(false) }
    var latestSubframeUrl by remember(url) { mutableStateOf(url) }
    val probedUrls = remember(url) { java.util.Collections.synchronizedSet(mutableSetOf<String>()) }
    val hostFailures = remember(url) { java.util.concurrent.ConcurrentHashMap<String, Int>() }
    val subtitles = remember(url) { java.util.Collections.synchronizedList(mutableListOf<String>()) }
    val ua = remember(url) { IframeStreamExtractor.userAgentFor(url) }

    fun exitCustomFullscreen() {
        val cb = customViewCallback
        customFullscreenView = null
        customViewCallback = null
        onFullscreenChanged(false)
        runCatching { cb?.onCustomViewHidden() }
    }

    BackHandler(enabled = customFullscreenView != null) {
        exitCustomFullscreen()
    }

    LaunchedEffect(expandTrigger) {
        if (expandTrigger > 0) {
            webView?.evaluateJavascript(
                """
                (function(){
                  function tryFs(doc){
                    if (!doc) return false;
                    var v = doc.querySelector('video');
                    if (v) {
                      try {
                        if (v.requestFullscreen) { v.requestFullscreen(); return true; }
                        if (v.webkitRequestFullscreen) { v.webkitRequestFullscreen(); return true; }
                        if (v.webkitEnterFullscreen) { v.webkitEnterFullscreen(); return true; }
                      } catch(e) {}
                      v.style.cssText = 'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important;';
                      return true;
                    }
                    var ifs = doc.querySelectorAll('iframe');
                    for (var i = 0; i < ifs.length; i++) {
                      try {
                        if (tryFs(ifs[i].contentDocument)) return true;
                      } catch(e) {}
                    }
                    return false;
                  }
                  if (!tryFs(document)) {
                    var ifr = document.querySelector('iframe');
                    if (ifr) {
                      try {
                        if (ifr.requestFullscreen) ifr.requestFullscreen();
                        else if (ifr.webkitRequestFullscreen) ifr.webkitRequestFullscreen();
                      } catch(e) {}
                    }
                  }
                })();
                """.trimIndent(),
                null,
            )
        }
    }

    fun submitCandidate(
        wv: WebView?,
        candidateUrl: String,
        reqReferer: String?,
        requestHeaders: Map<String, String>,
        isDurationVerifiedMp4: Boolean,
    ) {
        if (!allowAutoSwitchToNative || detectedAlready || disposed || !probedUrls.add(candidateUrl)) return
        val host = runCatching { java.net.URI(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isNotBlank() && (hostFailures[host] ?: 0) >= 2) return
        val ref = reqReferer?.takeIf { it.startsWith("http", true) } ?: latestSubframeUrl
        val cookieStr = runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.flush()
            val c1 = cm.getCookie(candidateUrl).orEmpty()
            val candHost = runCatching { java.net.URI(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
            val refHost = runCatching { java.net.URI(ref).host?.lowercase().orEmpty() }.getOrDefault("")
            val c2 = if (candHost.isNotBlank() && candHost == refHost) cm.getCookie(ref).orEmpty() else ""
            (c1.split(';') + c2.split(';')).map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("; ")
        }.getOrNull()
        val refOrigin = runCatching {
            val u = java.net.URI(ref)
            if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else ""
        }.getOrDefault("")
        val mergedHeaders = buildMap {
            putAll(requestHeaders)
            if (ref.startsWith("http", true) && IframeStreamExtractor.headerIgnoreCase(this, "Referer") == null) {
                put("Referer", ref)
            }
            if (refOrigin.isNotBlank() && IframeStreamExtractor.headerIgnoreCase(this, "Origin") == null) {
                put("Origin", refOrigin)
            }
            if (!cookieStr.isNullOrBlank() && IframeStreamExtractor.headerIgnoreCase(this, "Cookie") == null) {
                put("Cookie", cookieStr)
            }
        }
        IframeStreamExtractor.verifyCandidateAsync(
            candidateUrl = candidateUrl,
            referer = ref,
            ua = ua,
            requestHeaders = mergedHeaders,
            subtitles = subtitles.toList(),
            isDurationVerifiedMp4 = isDurationVerifiedMp4,
            onFailed = {
                if (host.isNotBlank()) {
                    hostFailures[host] = (hostFailures[host] ?: 0) + 1
                }
            },
        ) { verified ->
            wv?.post {
                if (!disposed && !detectedAlready && allowAutoSwitchToNative) {
                    detectedAlready = true
                    wv.stopLoading()
                    val mergedSubs = (verified.subtitles + subtitles.toList()).distinct()
                    onStreamDetected(if (mergedSubs == verified.subtitles) verified else verified.copy(subtitles = mergedSubs))
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setLayerType(WebView.LAYER_TYPE_HARDWARE, null)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    isClickable = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isLongClickable = true

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        setSupportZoom(false)
                        allowFileAccess = true
                        allowContentAccess = true
                        mediaPlaybackRequiresUserGesture = false
                        setSupportMultipleWindows(true) // habilita onCreateWindow para bloquear popups
                        javaScriptCanOpenWindowsAutomatically = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        userAgentString = ua
                    }
                    runCatching {
                        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    }

                    val currentWebView = this
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onStreamDetected(streamUrl: String, pageHref: String, durationSec: Double) {
                            if (!allowAutoSwitchToNative || detectedAlready) return
                            val isManifestCandidate = IframeStreamExtractor.isCandidateForProbe(streamUrl, allowMp4 = false)
                            val isVerifiedLongMp4 = durationSec >= 120.0 &&
                                streamUrl.startsWith("http", ignoreCase = true) &&
                                !IframeStreamExtractor.isAdVideoUrl(streamUrl)
                            if (isManifestCandidate || isVerifiedLongMp4) {
                                submitCandidate(
                                    wv = currentWebView,
                                    candidateUrl = streamUrl,
                                    reqReferer = pageHref.ifBlank { latestSubframeUrl },
                                    requestHeaders = emptyMap(),
                                    isDurationVerifiedMp4 = durationSec >= 120.0,
                                )
                            }
                        }

                        @JavascriptInterface
                        fun onSubtitleDetected(subUrl: String) {
                            if (IframeStreamExtractor.isSubtitleUrl(subUrl) && !subtitles.contains(subUrl)) {
                                subtitles.add(subUrl)
                            }
                        }
                    }, "NexusBridge")

                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false

                        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                            if (view == null) {
                                callback?.onCustomViewHidden()
                                return
                            }
                            if (customFullscreenView != null) {
                                customViewCallback?.onCustomViewHidden()
                            }
                            customFullscreenView = view
                            customViewCallback = callback
                            onFullscreenChanged(true)
                        }

                        override fun onHideCustomView() {
                            exitCustomFullscreen()
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                            isLoading = true
                            if (!pageUrl.isNullOrBlank() && pageUrl.startsWith("http", true)) {
                                currentMainUrl = pageUrl
                            }
                        }

                        override fun onPageFinished(view: WebView?, pageUrl: String?) {
                            isLoading = false
                            hasLoadedOnce = true
                            if (!pageUrl.isNullOrBlank() && pageUrl.startsWith("http", true)) {
                                currentMainUrl = pageUrl
                            }
                            view?.post {
                                view.requestFocus()
                                view.requestFocusFromTouch()
                                view.evaluateJavascript(IframeStreamExtractor.ADBLOCK_AND_EXTRACT_JS, null)
                            }
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val reqUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                            if (IframeStreamExtractor.isAdUrl(reqUrl)) {
                                if (request.isForMainFrame) return null
                                return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
                            }
                            if (IframeStreamExtractor.isSubtitleUrl(reqUrl) && !subtitles.contains(reqUrl)) {
                                subtitles.add(reqUrl)
                            }
                            val reqHeaders = request.requestHeaders ?: emptyMap()
                            val secDest = IframeStreamExtractor.headerIgnoreCase(reqHeaders, "Sec-Fetch-Dest").orEmpty()
                            if (secDest == "iframe" ||
                                IframeStreamExtractor.isLikelyPlayerFrame(reqUrl)
                            ) {
                                latestSubframeUrl = reqUrl
                            }
                            val isVideoDestCandidate = secDest.equals("video", ignoreCase = true) &&
                                reqUrl.startsWith("http", ignoreCase = true) &&
                                !IframeStreamExtractor.isAdVideoUrl(reqUrl)
                            if (allowAutoSwitchToNative && !detectedAlready &&
                                (isVideoDestCandidate || IframeStreamExtractor.isCandidateForProbe(reqUrl, allowMp4 = false))
                            ) {
                                submitCandidate(
                                    wv = view,
                                    candidateUrl = reqUrl,
                                    reqReferer = IframeStreamExtractor.headerIgnoreCase(reqHeaders, "Referer"),
                                    requestHeaders = reqHeaders,
                                    isDurationVerifiedMp4 = false,
                                )
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val reqUrl = request?.url?.toString() ?: return false
                            if (!reqUrl.startsWith("http")) return true
                            if (IframeStreamExtractor.isAdUrl(reqUrl)) return true
                            if (request.isForMainFrame && hasLoadedOnce && !request.isRedirect &&
                                IframeStreamExtractor.shouldBlockMainFrameNavigation(currentMainUrl, reqUrl)
                            ) {
                                return true
                            }
                            return false
                        }
                    }

                    val escaped = url.replace("\"", "&quot;")
                    val html = """
                        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                        <style>html,body{margin:0;background:#000;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%}</style>
                        </head><body><iframe src="$escaped" allow="autoplay; fullscreen; encrypted-media; picture-in-picture" allowfullscreen></iframe></body></html>
                    """.trimIndent()
                    loadDataWithBaseURL(IframeStreamExtractor.iframeBaseOriginFor(url), html, "text/html", "utf-8", null)
                    webView = this
                }
            },
        )
        if (isLoading) {
            CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
        }
        customFullscreenView?.let { fsView ->
            AndroidView(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                factory = {
                    (fsView.parent as? ViewGroup)?.removeView(fsView)
                    fsView
                },
            )
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            disposed = true
            runCatching { customViewCallback?.onCustomViewHidden() }
            customFullscreenView = null
            customViewCallback = null
            onFullscreenChanged(false)
            webView?.destroy()
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
