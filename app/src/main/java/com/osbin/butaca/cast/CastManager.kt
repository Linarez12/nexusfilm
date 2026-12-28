package com.osbin.butaca.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.NotificationOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* =====================================================================
 *  Transmitir a la tele (Chromecast, Google TV, Android TV y teles con
 *  Chromecast integrado) usando el receptor por defecto de Google
 *  (Default Media Receiver): no hace falta registrar nada en la consola.
 * ===================================================================== */

/** Configuración del SDK de Cast (se declara en el AndroidManifest) */
class ButacaCastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        val notification = NotificationOptions.Builder()
            .setTargetActivityClassName(MainActivity::class.java.name)
            .setSkipStepMs(10_000)
            .build()
        val media = CastMediaOptions.Builder()
            .setNotificationOptions(notification)
            .build()
        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setCastMediaOptions(media)
            .setStopReceiverApplicationWhenEndingSession(true)
            .setResumeSavedSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** Lo que el reproductor ofrece para mandar a la tele */
data class CastSource(
    val url: String,
    val mime: String?,
    /** El servidor pide datos especiales (Referer, cookies…) que la tele no puede mandar sin proxy */
    val needsHeaders: Boolean,
    val subtitles: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
)

val LocalCastSource = staticCompositionLocalOf<CastSource?> { null }

/** Lo que se está viendo en la tele */
data class CastMedia(
    val url: String,
    val mime: String,
    val title: String,
    val subtitle: String,
    val poster: String,
    val backdrop: String,
    val key: String,
    val subtitles: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val needsProxy: Boolean = false,
)

data class CastDevice(val id: String, val name: String, val description: String, val connecting: Boolean)

enum class CastPlayState { IDLE, LOADING, BUFFERING, PLAYING, PAUSED, ENDED }

object CastMime {
    /** Tipo de contenido que entiende el receptor de la tele */
    fun resolve(url: String, mime: String?): String {
        val m = mime?.lowercase().orEmpty()
        if (m.isNotBlank() && m != "application/octet-stream") return when (m) {
            "application/vnd.apple.mpegurl", "audio/mpegurl" -> "application/x-mpegURL"
            else -> mime!!
        }
        val path = pathOf(url)
        return when {
            path.endsWith(".m3u8") || url.contains(".m3u8", true) -> "application/x-mpegURL"
            path.endsWith("/master.txt") || path.endsWith("/playlist.txt") || path.endsWith("/index.txt") -> "application/x-mpegURL"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".mp3") -> "audio/mpeg"
            else -> "video/mp4"
        }
    }

    /** La tele entiende WebVTT y SRT (el proxy convierte SRT a WebVTT al vuelo) */
    fun castableSubtitles(list: List<String>) = list.filter {
        val p = pathOf(it)
        p.endsWith(".vtt") || p.endsWith(".srt")
    }

    private fun pathOf(url: String) = url.substringBefore('#').substringBefore('?').lowercase()
}

object CastManager {
    private const val TAG = "ButacaCast"

    var available by mutableStateOf(false); private set
    var connected by mutableStateOf(false); private set
    var connecting by mutableStateOf(false); private set
    var deviceName by mutableStateOf(""); private set
    var media by mutableStateOf<CastMedia?>(null); private set
    var state by mutableStateOf(CastPlayState.IDLE); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var volume by mutableDoubleStateOf(1.0); private set
    var muted by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    var subtitlesOn by mutableStateOf(false); private set
    /** Para no mostrar la barrita cuando ya está abierto el reproductor */
    var playerOnScreen by mutableStateOf(false)
    /** Última posición conocida al cortarse la transmisión (para seguir en el teléfono) */
    var lastStoppedAt by mutableLongStateOf(-1L)
    /** Se pidió pasar al siguiente capítulo en la tele: el próximo video se manda solo */
    var castNextPending by mutableStateOf(false)

    val devices = mutableStateListOf<CastDevice>()

    private var appContext: Context? = null
    private var castContext: CastContext? = null
    private var router: MediaRouter? = null
    private var selector: MediaRouteSelector? = null
    private var session: CastSession? = null
    private var pending: Pair<CastMedia, Long>? = null
    private var lastReport = 0L
    private var loadStartedAtMs = 0L
    private var currentStrategy = CastStrategy.DIRECT
    private var triedStrategies = mutableSetOf<CastStrategy>()
    private var activeLoadSeq = 0L

    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext == null) appContext = app
        if (castContext != null) return
        val ctx = runCatching { CastContext.getSharedInstance(app) }.onFailure { Log.w(TAG, "Cast no disponible", it) }.getOrNull() ?: return
        castContext = ctx
        available = true
        router = MediaRouter.getInstance(app)
        selector = MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
        ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
        // Si la app se abrió con una transmisión ya en curso
        ctx.sessionManager.currentCastSession?.let { if (it.isConnected) attach(it) }
    }

    // ---------------------------------------------------------- Buscar teles

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteSelected(r: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refreshRoutes()
        override fun onRouteUnselected(r: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refreshRoutes()
    }

    fun startScan() {
        val r = router ?: return
        val s = selector ?: return
        r.addCallback(s, routerCallback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refreshRoutes()
    }

    fun stopScan() {
        runCatching { router?.removeCallback(routerCallback) }
    }

    private fun refreshRoutes() {
        val r = router ?: return
        val s = selector ?: return
        val list = r.routes
            .filter { !it.isDefault && it.isEnabled && it.matchesSelector(s) }
            .map {
                CastDevice(
                    id = it.id,
                    name = it.name.ifBlank { "Televisor" },
                    description = it.description.orEmpty(),
                    connecting = it.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
                )
            }
            .sortedBy { it.name.lowercase() }
        devices.clear(); devices.addAll(list)
    }

    /** Conecta con la tele elegida; cuando conecte se manda [toLoad] */
    fun connect(deviceId: String, toLoad: CastMedia?, startPos: Long) {
        val r = router ?: return
        val route = r.routes.firstOrNull { it.id == deviceId } ?: return
        error = null
        pending = toLoad?.let { it to startPos }
        connecting = true
        r.selectRoute(route)
    }

    /** Ya hay tele conectada: mandar este video */
    fun cast(m: CastMedia, startPos: Long) {
        val s = session
        if (s == null || !s.isConnected) { pending = m to startPos; return }
        load(s, m, startPos)
    }

    fun disconnect() {
        lastStoppedAt = position
        runCatching { castContext?.sessionManager?.endCurrentSession(true) }
        runCatching { router?.unselect(MediaRouter.UNSELECT_REASON_STOPPED) }
    }

    // ---------------------------------------------------------- Controles

    private val rmc: RemoteMediaClient? get() = session?.remoteMediaClient

    fun togglePlay() {
        val c = rmc ?: return
        when {
            state == CastPlayState.ENDED -> seekTo(0)
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun seekTo(ms: Long) {
        val c = rmc ?: return
        val target = if (duration > 0) ms.coerceIn(0, duration) else ms.coerceAtLeast(0)
        position = target
        c.seek(MediaSeekOptions.Builder().setPosition(target).setResumeState(MediaSeekOptions.RESUME_STATE_UNCHANGED).build())
        if (state == CastPlayState.ENDED) c.play()
    }

    fun skip(deltaMs: Long) = seekTo(position + deltaMs)

    fun setVolumeLevel(v: Double) {
        val s = session ?: return
        volume = v.coerceIn(0.0, 1.0)
        runCatching { s.volume = volume }
        if (muted && v > 0) setMute(false)
    }

    fun setMute(on: Boolean) {
        val s = session ?: return
        muted = on
        runCatching { s.isMute = on }
    }

    fun setSubtitles(on: Boolean) {
        val c = rmc ?: return
        val tracks = c.mediaInfo?.mediaTracks.orEmpty().filter { it.type == MediaTrack.TYPE_TEXT }
        if (tracks.isEmpty()) return
        c.setActiveMediaTracks(if (on) longArrayOf(tracks.first().id) else longArrayOf())
        subtitlesOn = on
    }

    val hasSubtitles: Boolean get() = media?.subtitles?.isNotEmpty() == true

    // ---------------------------------------------------------- Sesión

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(s: CastSession) { connecting = true }
        override fun onSessionStarted(s: CastSession, sessionId: String) = attach(s)
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = attach(s)
        override fun onSessionResuming(s: CastSession, sessionId: String) { connecting = true }
        override fun onSessionStartFailed(s: CastSession, code: Int) {
            connecting = false
            pending = null
            error = "No se pudo conectar con la tele (código $code). Revisá que esté encendida y en la misma Wi‑Fi."
        }
        override fun onSessionResumeFailed(s: CastSession, code: Int) { connecting = false }
        override fun onSessionSuspended(s: CastSession, reason: Int) { connecting = true }
        override fun onSessionEnding(s: CastSession) { lastStoppedAt = position }
        override fun onSessionEnded(s: CastSession, code: Int) = detach()
    }

    private val castListener = object : Cast.Listener() {
        override fun onVolumeChanged() {
            session?.let { volume = it.volume; muted = it.isMute }
        }
    }

    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = readStatus()
        override fun onMetadataUpdated() = readStatus()
    }

    private val progress = RemoteMediaClient.ProgressListener { pos, dur ->
        if (pos >= 0) position = pos
        if (dur > 0) duration = dur
        reportProgress()
    }

    private fun attach(s: CastSession) {
        if (session !== s) {
            session?.let { old -> runCatching { old.removeCastListener(castListener) } }
            session = s
            runCatching { s.addCastListener(castListener) }
            s.remoteMediaClient?.registerCallback(mediaCallback)
            s.remoteMediaClient?.addProgressListener(progress, 1_000)
        }
        connected = true
        connecting = false
        deviceName = s.castDevice?.friendlyName.orEmpty().ifBlank { "la tele" }
        volume = runCatching { s.volume }.getOrDefault(1.0)
        muted = runCatching { s.isMute }.getOrDefault(false)
        lastStoppedAt = -1L
        readStatus()
        pending?.let { (m, pos) -> pending = null; load(s, m, pos) }
    }

    private fun detach() {
        session?.let { s ->
            runCatching { s.removeCastListener(castListener) }
            s.remoteMediaClient?.unregisterCallback(mediaCallback)
            s.remoteMediaClient?.removeProgressListener(progress)
        }
        reportProgress(force = true)
        session = null
        connected = false
        connecting = false
        deviceName = ""
        media = null
        state = CastPlayState.IDLE
        subtitlesOn = false
        appContext?.let { CastProxyService.stop(it) }
    }

    private fun readStatus() {
        val c = rmc ?: return
        val st = c.mediaStatus
        val prevState = state
        state = when (st?.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> {
                if (loadStartedAtMs > 0L) {
                    val elapsed = System.currentTimeMillis() - loadStartedAtMs
                    loadStartedAtMs = 0L
                    Log.d(TAG, "TV comenzó a reproducir en ${elapsed}ms (strategy=$currentStrategy)")
                }
                CastPlayState.PLAYING
            }
            MediaStatus.PLAYER_STATE_PAUSED -> CastPlayState.PAUSED
            MediaStatus.PLAYER_STATE_BUFFERING -> CastPlayState.BUFFERING
            MediaStatus.PLAYER_STATE_LOADING -> CastPlayState.LOADING
            MediaStatus.PLAYER_STATE_IDLE -> when (st.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> CastPlayState.ENDED
                MediaStatus.IDLE_REASON_ERROR -> {
                    val diagReason = CastLocalProxy.lastFailureReason
                    Log.w(TAG, "TV reportó IDLE_REASON_ERROR (strategy=$currentStrategy, proxyReason=$diagReason) para ${CastDiagnostics.redactUrl(media?.url.orEmpty())}")
                    val next = CastDiagnostics.nextFallbackStrategy(currentStrategy)
                    val curMedia = media
                    val curSession = session
                    if (next != null && next !in triedStrategies && curMedia != null && curSession != null && curSession.isConnected) {
                        Log.d(TAG, "Reintentando en TV con estrategia alternativa: $next")
                        loadWithStrategy(curSession, curMedia, position, next, activeLoadSeq)
                        CastPlayState.LOADING
                    } else {
                        error = diagReason?.userMessage ?: CastFailureReason.RECEIVER_ERROR.userMessage
                        CastPlayState.IDLE
                    }
                }
                else -> if (state == CastPlayState.LOADING) CastPlayState.LOADING else CastPlayState.IDLE
            }
            else -> state
        }
        c.mediaInfo?.streamDuration?.takeIf { it > 0 }?.let { duration = it }
        if (state != prevState) {
            Log.d(TAG, "TV state: $prevState -> $state (playerState=${st?.playerState}, idle=${st?.idleReason}, pos=$position, dur=$duration)")
        }
        // Algo que se mandó desde otro teléfono o se retomó una sesión: armar la info desde la tele
        val info = c.mediaInfo
        val infoOrigUrl = info?.customData?.optString("origUrl")?.takeIf { it.isNotBlank() } ?: info?.contentId
        if (info != null && (media == null || media?.url != infoOrigUrl)) {
            val md = info.metadata
            media = CastMedia(
                url = infoOrigUrl ?: info.contentUrl.orEmpty(),
                mime = info.contentType.orEmpty(),
                title = md?.getString(MediaMetadata.KEY_TITLE).orEmpty(),
                subtitle = md?.getString(MediaMetadata.KEY_SUBTITLE).orEmpty(),
                poster = md?.images?.getOrNull(0)?.url?.toString().orEmpty(),
                backdrop = md?.images?.getOrNull(1)?.url?.toString().orEmpty(),
                key = info.customData?.optString("key").orEmpty(),
                subtitles = info.mediaTracks.orEmpty().filter { it.type == MediaTrack.TYPE_TEXT }.mapNotNull { it.contentId },
            )
        }
        subtitlesOn = st?.activeTrackIds?.isNotEmpty() == true
    }

    private fun load(s: CastSession, m: CastMedia, startPos: Long) {
        error = null
        media = m
        state = CastPlayState.LOADING
        position = startPos
        duration = 0
        triedStrategies.clear()
        val seq = ++activeLoadSeq
        loadStartedAtMs = System.currentTimeMillis()

        ButacaApp.instance.appScope.launch(Dispatchers.IO) {
            val analysis = CastDiagnostics.analyzeStream(
                url = m.url,
                hintMime = m.mime,
                headers = m.headers,
                hasSubtitles = m.subtitles.isNotEmpty(),
            )
            withContext(Dispatchers.Main) {
                if (seq != activeLoadSeq || !s.isConnected) return@withContext
                val effectiveMedia = m.copy(
                    url = analysis.finalUrl.ifBlank { m.url },
                    mime = analysis.resolvedMime.ifBlank { m.mime },
                    needsProxy = m.needsProxy || analysis.strategy != CastStrategy.DIRECT,
                )
                media = effectiveMedia
                val initialStrategy = if (effectiveMedia.needsProxy && analysis.strategy == CastStrategy.DIRECT) {
                    CastStrategy.PROXY_FULL_HEADERS
                } else {
                    analysis.strategy
                }
                loadWithStrategy(s, effectiveMedia, startPos, initialStrategy, seq)
            }
        }
    }

    private fun headersForStrategy(headers: Map<String, String>, strategy: CastStrategy, url: String): Map<String, String> =
        when (strategy) {
            CastStrategy.DIRECT -> emptyMap()
            CastStrategy.PROXY_FULL_HEADERS -> headers
            CastStrategy.PROXY_CLEAN_HEADERS -> headers.filterKeys { k ->
                !k.equals("Cookie", true) && !k.startsWith("Sec-", true)
            }
            CastStrategy.PROXY_ORIGIN_REFERER -> buildMap {
                headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { put("User-Agent", it.value) }
                val rawRef = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
                val origin = rawRef?.let {
                    runCatching {
                        val u = java.net.URI(it)
                        "${u.scheme}://${u.host}/"
                    }.getOrNull()
                }
                if (!origin.isNullOrBlank()) put("Referer", origin)
                else runCatching {
                    val u = java.net.URI(url)
                    put("Referer", "${u.scheme}://${u.host}/")
                }
            }
        }

    private fun loadWithStrategy(
        s: CastSession,
        m: CastMedia,
        startPos: Long,
        strategy: CastStrategy,
        seq: Long,
    ) {
        if (seq != activeLoadSeq) return
        val c = s.remoteMediaClient ?: return
        currentStrategy = strategy
        triedStrategies.add(strategy)

        val useProxy = strategy != CastStrategy.DIRECT
        val ctx = appContext
        val localIp = if (useProxy && ctx != null) CastLocalProxy.localWifiIpAddress(ctx) else null
        val effectiveHeaders = headersForStrategy(m.headers, strategy, m.url)
        val (playbackUrl, playbackSubtitles) = if (useProxy && ctx != null && !localIp.isNullOrBlank()) {
            val port = CastProxyService.ensureRunning(ctx)
            val sid = CastLocalProxy.registerSession(effectiveHeaders)
            val proxiedVideo = CastLocalProxy.buildProxyUrl(localIp, port, sid, m.url)
            val proxiedSubs = m.subtitles.map { CastLocalProxy.buildProxyUrl(localIp, port, sid, it) }
            Log.d(TAG, "Transmitiendo vía proxy local ($strategy) http://$localIp:$port (sid=$sid)")
            proxiedVideo to proxiedSubs
        } else {
            Log.d(TAG, "Transmitiendo directo ($strategy) ${CastDiagnostics.redactUrl(m.url)}")
            m.url to m.subtitles
        }

        val md = MediaMetadata(if (m.subtitle.isNotBlank()) MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, m.title)
            if (m.subtitle.isNotBlank()) putString(MediaMetadata.KEY_SUBTITLE, m.subtitle)
            if (m.poster.isNotBlank()) addImage(WebImage(Uri.parse(m.poster)))
            if (m.backdrop.isNotBlank()) addImage(WebImage(Uri.parse(m.backdrop)))
        }
        val tracks = playbackSubtitles.mapIndexed { i, subUrl ->
            val origUrl = m.subtitles.getOrElse(i) { subUrl }
            val (label, lang) = com.osbin.butaca.util.IframeStreamExtractor.inferSubtitleLabelAndLang(origUrl, i)
            MediaTrack.Builder((i + 1).toLong(), MediaTrack.TYPE_TEXT)
                .setName(label)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(subUrl)
                .setContentType("text/vtt")
                .setLanguage(lang)
                .build()
        }
        val info = MediaInfo.Builder(playbackUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(m.mime)
            .setMetadata(md)
            .setMediaTracks(tracks)
            .setCustomData(
                org.json.JSONObject()
                    .put("key", m.key)
                    .put("origUrl", m.url),
            )
            .build()
        val req = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(startPos.coerceAtLeast(0))
            .apply { if (tracks.isNotEmpty()) setActiveTrackIds(longArrayOf(1L)) }
            .build()
        c.load(req).setResultCallback { r ->
            if (seq != activeLoadSeq) return@setResultCallback
            if (r.status.isSuccess) {
                Log.d(TAG, "load OK en TV (${m.mime}, strategy=$strategy)")
            } else {
                Log.w(TAG, "load falló ($strategy): ${r.status}")
                val next = CastDiagnostics.nextFallbackStrategy(strategy)
                if (next != null && next !in triedStrategies && s.isConnected) {
                    loadWithStrategy(s, m, startPos, next, seq)
                } else {
                    state = CastPlayState.IDLE
                    error = CastLocalProxy.lastFailureReason?.userMessage
                        ?: "La tele no pudo abrir este video. Puede que el servidor no permita reproducirlo fuera de la app."
                }
            }
        }
        subtitlesOn = tracks.isNotEmpty()
    }

    /** "Visto" y "Seguir viendo" también cuentan lo que se ve en la tele */
    private fun reportProgress(force: Boolean = false) {
        val key = media?.key.orEmpty()
        if (key.isBlank() || position <= 0) return
        val now = System.currentTimeMillis()
        if (!force && now - lastReport < 5_000) return
        lastReport = now
        val pos = position; val dur = duration
        runCatching {
            ButacaApp.instance.appScope.launch { ButacaApp.watchOrNull()?.report(key, pos, dur) }
        }
    }
}
