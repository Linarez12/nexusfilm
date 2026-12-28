package com.osbin.butaca.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.osbin.butaca.ui.party.PartyLayer
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.AppSettings
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Accent2
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.OnAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/* Colores fijos del reproductor: siempre oscuro, el acento viene del tema */
private val Glass = Color(0x99141210)
private val GlassStrong = Color(0xE6141210)
private val Faint = Color(0x33FFFFFF)
private val SoftText = Color(0xCCFFFFFF)

private enum class Panel { NONE, SETTINGS, SUBTITLES }
private enum class Fit(val label: String, val mode: Int) {
    FIT("Ajustar", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Rellenar", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("Estirar", AspectRatioFrameLayout.RESIZE_MODE_FILL),
}

/**
 * Interfaz del reproductor nativo de Butaca sobre ExoPlayer:
 * controles propios, gestos (doble toque, brillo y volumen), bloqueo,
 * velocidad, calidad, audio, subtítulos y ajuste de pantalla.
 * Todo toma el color de acento que el usuario eligió en Ajustes.
 */
@OptIn(UnstableApi::class)
@Composable
fun ButacaPlayerUi(
    player: Player,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    extraTopAction: (@Composable () -> Unit)? = null,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }
    val settings by remember { ButacaApp.settingsFlow() }.collectAsState(initial = AppSettings())
    val skipMs = settings.playerSkipSeconds * 1000L

    // ---------- Estado del reproductor
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
    var tracks by remember { mutableStateOf(player.currentTracks) }
    var ended by remember { mutableStateOf(false) }
    var pausedAt by remember { mutableLongStateOf(0L) }
    var videoAspect by remember { mutableStateOf<android.util.Rational?>(null) }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) { isPlaying = p; if (!p) pausedAt = System.currentTimeMillis() }
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                if (v.width > 0 && v.height > 0) videoAspect = android.util.Rational(v.width, v.height)
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) duration = player.duration.coerceAtLeast(0L)
            }
            override fun onTracksChanged(t: Tracks) { tracks = t }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    // ---------- UI
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var fit by remember { mutableStateOf(Fit.FIT) }
    var scrubbing by remember { mutableStateOf<Long?>(null) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    fun poke() { lastInteraction = System.currentTimeMillis(); BingeCounter.autoplayed = 0 }
    // Watch Party (enlaces directos de WordPress, Proveedores, Anime o extraídos de iframes)
    val partyArgs = com.osbin.butaca.data.party.LocalPartyArgs.current
    var partyPanel by remember { mutableStateOf(false) }
    var inParty by remember { mutableStateOf(false) }
    // Solo los toques de la persona se comparten en el party (no pausas automáticas ni "continuar")
    val partyActions = remember { com.osbin.butaca.ui.party.PartyUserActions() }

    // ---------- Extras: siguiente capítulo, temporizador, PiP, volumen extra
    val nextEp = LocalNextEpisode.current
    val effectiveNext: (() -> Unit)? = onNext ?: nextEp?.play
    val inPip = rememberInPip(activity)
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var sleepMinutes by remember { mutableIntStateOf(0) }   // 0 apagado · -1 al terminar
    var sleepEndAt by remember { mutableLongStateOf(0L) }
    var sleepFired by remember { mutableStateOf(false) }
    var boost by remember { mutableIntStateOf(100) }
    var nextDismissed by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(-1) }
    var askStillWatching by remember { mutableStateOf(false) }
    VolumeBoostEffect(player, boost)

    // ---------- Transmitir a la tele
    val castSrc = com.osbin.butaca.cast.LocalCastSource.current
    val castMeta = com.osbin.butaca.data.LocalContinueMeta.current
    val castKey = com.osbin.butaca.data.LocalWatchKey.current
    var castPicker by remember { mutableStateOf(false) }
    val castMedia = remember(castSrc, title, subtitle, castMeta, castKey) {
        castSrc?.let {
            com.osbin.butaca.cast.CastMedia(
                url = it.url,
                mime = com.osbin.butaca.cast.CastMime.resolve(it.url, it.mime),
                title = title,
                subtitle = subtitle,
                poster = castMeta?.poster.orEmpty(),
                backdrop = "",
                key = castKey,
                subtitles = com.osbin.butaca.cast.CastMime.castableSubtitles(it.subtitles),
                headers = it.headers,
                needsProxy = it.needsHeaders || it.headers.isNotEmpty(),
            )
        }
    }
    val castingThis = com.osbin.butaca.cast.CastManager.connected && castMedia != null &&
        com.osbin.butaca.cast.CastManager.media?.url == castMedia.url
    LaunchedEffect(Unit) { com.osbin.butaca.cast.CastManager.init(context) }
    DisposableEffect(Unit) {
        com.osbin.butaca.cast.CastManager.playerOnScreen = true
        onDispose { com.osbin.butaca.cast.CastManager.playerOnScreen = false }
    }
    // Se pidió el siguiente capítulo en la tele: mandarlo apenas esté listo
    LaunchedEffect(castMedia) {
        val cm = com.osbin.butaca.cast.CastManager
        if (cm.castNextPending && castMedia != null) {
            cm.castNextPending = false
            player.pause()
            if (cm.connected) cm.cast(castMedia, 0L)
            else android.widget.Toast.makeText(context, "Este capítulo no se puede transmitir; sigue en el teléfono", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    // Al terminar en la tele: siguiente capítulo con cuenta regresiva
    var castCountdown by remember { mutableIntStateOf(-1) }
    LaunchedEffect(castingThis, com.osbin.butaca.cast.CastManager.state, nextEp) {
        castCountdown = -1
        if (!castingThis || nextEp == null || !settings.autoplayNext) return@LaunchedEffect
        if (com.osbin.butaca.cast.CastManager.state != com.osbin.butaca.cast.CastPlayState.ENDED) return@LaunchedEffect
        for (i in settings.autoplayCountdown.coerceAtLeast(0) downTo 1) { castCountdown = i; delay(1_000) }
        castCountdown = -1
        com.osbin.butaca.cast.CastManager.castNextPending = true
        nextEp.play()
    }

    // Mientras se transmite, el control se usa en vertical (como un control remoto)
    DisposableEffect(castingThis, activity) {
        val act = activity
        if (castingThis && act != null) {
            val before = act.requestedOrientation
            act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            onDispose { act.requestedOrientation = before }
        } else onDispose { }
    }

    // Mientras se ve en la tele, el teléfono no reproduce
    var wasCasting by remember { mutableStateOf(false) }
    LaunchedEffect(castingThis) {
        if (castingThis) {
            wasCasting = true
            player.pause()
            controls = false; panel = Panel.NONE
        } else if (wasCasting) {
            // Se cortó la transmisión: seguir en el teléfono donde iba la tele
            wasCasting = false
            val at = com.osbin.butaca.cast.CastManager.lastStoppedAt
            if (at > 0) player.seekTo(at)
            android.widget.Toast.makeText(context, "Se dejó de transmitir. Seguís en el teléfono", android.widget.Toast.LENGTH_SHORT).show()
            controls = true; poke()
        }
    }
    AutoPipEffect(activity, settings.autoPip, isPlaying, videoAspect)

    // Velocidad por defecto (no en un party: ahí manda la sala)
    LaunchedEffect(player) {
        val def = ButacaApp.settingsFlow().first().defaultSpeed
        if (partyArgs?.joinCode.isNullOrBlank() && def != 1f && player.playbackParameters.speed == 1f) {
            player.setPlaybackSpeed(def); speed = def
        }
    }
    // Ahorro de datos: con datos móviles máximo 480p
    LaunchedEffect(player, settings.dataSaver) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val metered = runCatching { cm?.isActiveNetworkMetered == true }.getOrDefault(false)
        val b = player.trackSelectionParameters.buildUpon()
        if (settings.dataSaver && metered) b.setMaxVideoSize(854, 480) else b.clearVideoSizeConstraints()
        player.trackSelectionParameters = b.build()
    }
    // Temporizador para dormir
    LaunchedEffect(sleepEndAt) {
        if (sleepEndAt <= 0L) return@LaunchedEffect
        while (System.currentTimeMillis() < sleepEndAt) delay(1_000)
        player.pause(); sleepFired = true; sleepMinutes = 0; sleepEndAt = 0L
    }
    // En ventana flotante no hay controles ni paneles
    LaunchedEffect(inPip) { if (inPip) { controls = false; panel = Panel.NONE; partyPanel = false } }
    // Si se cierra la ventana flotante, se pausa
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val inPipNow by androidx.compose.runtime.rememberUpdatedState(inPip)
    var lastPipAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(inPip) { if (inPip) lastPipAt = System.currentTimeMillis() else if (lastPipAt > 0) lastPipAt = System.currentTimeMillis() }
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && (inPipNow || System.currentTimeMillis() - lastPipAt < 1_500)) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Posición en vivo
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            buffered = player.bufferedPosition.coerceAtLeast(0L)
            if (player.duration > 0) duration = player.duration
            clock = System.currentTimeMillis()
            delay(250)
        }
    }
    // ---------- Capítulos vistos y Seguir viendo: guardar progreso y ofrecer continuar
    val watchKey = com.osbin.butaca.data.LocalWatchKey.current
    val continueMeta = com.osbin.butaca.data.LocalContinueMeta.current
    val explicitResumeMs = com.osbin.butaca.data.LocalResumePosMs.current
    var resumeOffer by remember { mutableStateOf<Long?>(null) }
    if (watchKey.isNotBlank() || continueMeta != null) {
        val store = remember { ButacaApp.watchOrNull() }
        val continueStore = remember { ButacaApp.continueWatchingOrNull() }
        LaunchedEffect(player, watchKey, continueMeta, explicitResumeMs) {
            val savedPos = when {
                explicitResumeMs > 2_000L -> explicitResumeMs
                watchKey.isNotBlank() -> store?.get(watchKey)?.takeIf { !it.watched && it.pos >= 15_000L }?.pos ?: 0L
                continueMeta != null -> continueStore?.get(continueMeta.slug)?.lastPositionMs?.takeIf { it >= 5_000L } ?: 0L
                else -> 0L
            }
            if (savedPos < 2_000L) return@LaunchedEffect
            if (!partyArgs?.joinCode.isNullOrBlank()) return@LaunchedEffect
            val dur = androidx.compose.runtime.snapshotFlow { duration }.first { it > 0 }
            if (savedPos < dur * 0.92) {
                player.seekTo(savedPos)
                resumeOffer = savedPos
            }
        }
        LaunchedEffect(player, watchKey, continueMeta) {
            while (true) {
                delay(5_000)
                // Si se está viendo en la tele, cuenta lo de la tele (no el teléfono en pausa)
                val cm = com.osbin.butaca.cast.CastManager
                val onTv = cm.connected && watchKey.isNotBlank() && cm.media?.key == watchKey
                val p = if (onTv) cm.position else position
                val d = if (onTv) cm.duration else duration
                if (d > 0 && p > 2_000L) {
                    if (watchKey.isNotBlank()) store?.report(watchKey, p, d)
                    if (continueMeta != null) continueStore?.saveFromMeta(continueMeta, p, d)
                }
            }
        }
        LaunchedEffect(ended) {
            if (ended && duration > 0) {
                if (watchKey.isNotBlank()) store?.report(watchKey, duration, duration)
                if (continueMeta != null) continueStore?.remove(continueMeta.slug)
            }
        }
        // Al salir del reproductor se guarda el último punto
        val lastPos = androidx.compose.runtime.rememberUpdatedState(position)
        val lastDur = androidx.compose.runtime.rememberUpdatedState(duration)
        DisposableEffect(watchKey, continueMeta) {
            onDispose {
                val cm = com.osbin.butaca.cast.CastManager
                val onTv = cm.connected && watchKey.isNotBlank() && cm.media?.key == watchKey
                val p = if (onTv) cm.position else lastPos.value
                val d = if (onTv) cm.duration else lastDur.value
                if (d > 0 && p > 2_000L) {
                    ButacaApp.instance.appScope.launch {
                        if (watchKey.isNotBlank()) store?.report(watchKey, p, d)
                        if (continueMeta != null) {
                            if (p >= d * 0.92 || d - p < 120_000L) {
                                continueStore?.remove(continueMeta.slug)
                            } else {
                                continueStore?.saveFromMeta(continueMeta, p, d)
                            }
                        }
                    }
                }
            }
        }
        LaunchedEffect(resumeOffer) { if (resumeOffer != null) { delay(7_000); resumeOffer = null } }
    }

    // Ocultar controles solos
    LaunchedEffect(controls, isPlaying, panel, lastInteraction, scrubbing, partyPanel) {
        if (controls && isPlaying && panel == Panel.NONE && scrubbing == null && !partyPanel) {
            delay(3800)
            controls = false
        }
    }

    // ---------- Gestos: brillo / volumen
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol.toFloat()) }
    var brightness by remember {
        mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f)
    }
    var hud by remember { mutableStateOf<Pair<ImageVector, Float>?>(null) }
    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }

    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * maxVol).toInt(), 0)
    }
    fun setBrightness(b: Float) {
        brightness = b.coerceIn(0.02f, 1f)
        activity?.window?.let { w ->
            val attrs = w.attributes
            attrs.screenBrightness = brightness
            w.attributes = attrs
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { w ->
                val attrs = w.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = attrs
            }
        }
    }

    // Doble toque: indicador de salto acumulado
    var seekBubble by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // (adelante?, segundos)
    LaunchedEffect(seekBubble) { if (seekBubble != null) { delay(750); seekBubble = null } }
    fun seekBy(ms: Long) {
        val target = (player.currentPosition + ms).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
        player.seekTo(target)
        position = target
        partyActions.emit()
        val fwd = ms > 0
        val prev = seekBubble
        seekBubble = fwd to ((if (prev != null && prev.first == fwd) prev.second else 0) + (abs(ms) / 1000).toInt())
    }
    fun togglePlay() {
        if (ended) { player.seekTo(0); player.play() }
        else if (player.isPlaying) player.pause()
        else {
            val back = settings.rewindOnResume * 1000L
            if (back > 0 && pausedAt > 0 && System.currentTimeMillis() - pausedAt > 5_000) {
                player.seekTo((player.currentPosition - back).coerceAtLeast(0L))
            }
            player.play()
        }
        sleepFired = false
        partyActions.emit()
        poke()
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        // Video (en las vistas previas de Android Studio no existe PlayerView: se dibuja un fondo de ejemplo)
        if (androidx.compose.ui.platform.LocalInspectionMode.current) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2B3A4A), Color(0xFF6B4A3A), Color(0xFF1A1414)))))
        } else AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    subtitleView?.apply {
                        setApplyEmbeddedStyles(false)
                        setFractionalTextSize(0.058f)
                        setStyle(
                            CaptionStyleCompat(
                                android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null,
                            )
                        )
                    }
                }
            },
            update = {
                it.resizeMode = fit.mode
                it.subtitleView?.apply {
                    setFractionalTextSize(PlayerExtras.subtitleFraction(settings.subSize) * (if (inPip) 1.6f else 1f))
                    setStyle(PlayerExtras.captionStyle(settings.subColor, settings.subBg))
                }
            },
        )

        // Capa de gestos
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(locked, skipMs) {
                        detectTapGestures(
                            onTap = {
                                if (panel != Panel.NONE) panel = Panel.NONE
                                else { controls = !controls; poke() }
                            },
                            onDoubleTap = { o ->
                                if (locked) return@detectTapGestures
                                when {
                                    o.x < w * 0.38f -> seekBy(-skipMs)
                                    o.x > w * 0.62f -> seekBy(skipMs)
                                    else -> togglePlay()
                                }
                            },
                        )
                    }
                    .pointerInput(locked) {
                        if (locked) return@pointerInput
                        var leftSide = false
                        detectVerticalDragGestures(
                            onDragStart = { leftSide = it.x < w / 2 },
                            onVerticalDrag = { _, dy ->
                                val delta = -dy / (h * 0.85f)
                                if (leftSide) { setBrightness(brightness + delta); hud = Icons.Filled.BrightnessMedium to brightness }
                                else { setVolume(volume + delta); hud = Icons.AutoMirrored.Filled.VolumeUp to volume }
                            },
                        )
                    }
                    .pointerInput(locked, duration) {
                        if (locked || duration <= 0) return@pointerInput
                        // Arrastrar de lado a lado = adelantar / atrasar
                        var start = 0L
                        var acc = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { start = player.currentPosition; acc = 0f; controls = true },
                            onHorizontalDrag = { _, dx ->
                                acc += dx
                                val target = (start + (acc / w) * 120_000L).toLong().coerceIn(0L, duration)
                                scrubbing = target
                            },
                            onDragEnd = { scrubbing?.let { player.seekTo(it); position = it; partyActions.emit() }; scrubbing = null; poke() },
                            onDragCancel = { scrubbing = null },
                        )
                    },
            )
        }

        // Indicador de doble toque
        seekBubble?.let { (fwd, secs) ->
            Box(Modifier.fillMaxSize(), contentAlignment = if (fwd) Alignment.CenterEnd else Alignment.CenterStart) {
                Column(
                    Modifier.padding(horizontal = 56.dp).clip(RoundedCornerShape(50)).background(Glass).padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(if (fwd) Icons.Filled.Forward else Icons.Filled.Replay, null, tint = Accent, modifier = Modifier.size(26.dp))
                    Text("${if (fwd) "+" else "−"}$secs s", color = Color.White, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        // Indicador de brillo / volumen
        hud?.let { (icon, v) ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Row(
                    Modifier.padding(top = 36.dp).clip(RoundedCornerShape(50)).background(GlassStrong).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (icon == Icons.AutoMirrored.Filled.VolumeUp && v <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else icon, null, tint = Accent)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.width(150.dp).height(6.dp).clip(RoundedCornerShape(50)).background(Faint)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceIn(0f, 1f)).background(AccentGradient))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("${(v * 100).toInt()}%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(40.dp))
                }
            }
        }

        // Aviso de continuar
        AnimatedVisibility(
            visible = resumeOffer != null && !inParty,
            enter = fadeIn() + scaleIn(initialScale = .9f),
            exit = fadeOut() + scaleOut(targetScale = .9f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp),
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(GlassStrong)
                    .border(1.dp, Accent.copy(alpha = .5f), RoundedCornerShape(50))
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Continuando desde ${formatTime(resumeOffer ?: 0)}", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Desde el inicio",
                    color = OnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient)
                        .clickable { player.seekTo(0); position = 0; resumeOffer = null }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        // Cargando (cuando los controles están ocultos)
        if (buffering && !controls) {
            CircularProgressIndicator(color = Accent, strokeWidth = 4.dp, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        // Modo bloqueado: solo el candado
        if (locked) {
            AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart)) {
                RoundIconButton(Icons.Filled.Lock, "Desbloquear", Modifier.padding(start = 28.dp), size = 54.dp, highlighted = true) {
                    locked = false; poke()
                }
            }
        }

        // ---------- Controles
        AnimatedVisibility(
            visible = controls && !locked,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Sombras arriba y abajo para leer sobre cualquier video
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .78f), 0.28f to Color.Transparent,
                            0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = .85f),
                        )
                    )
                )

                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                    // Barra superior
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", highlighted = true, onClick = onBack)
                        Spacer(Modifier.width(12.dp))
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(com.osbin.butaca.R.drawable.logo_app),
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (subtitle.isNotBlank()) Text(subtitle, color = SoftText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            extraTopAction?.invoke()
                            if (sleepMinutes != 0) {
                                Text(
                                    if (sleepMinutes == -1) "⏾ al terminar" else "⏾ ${PlayerExtras.formatRemaining(sleepEndAt - clock)}",
                                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Glass)
                                        .clickable { panel = Panel.SETTINGS; poke() }.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                            if (castSrc != null && com.osbin.butaca.cast.CastManager.available) {
                                com.osbin.butaca.cast.CastTopButton {
                                    poke()
                                    when {
                                        inParty -> android.widget.Toast.makeText(context, "Salí del party para transmitir a la tele", android.widget.Toast.LENGTH_SHORT).show()
                                        else -> castPicker = true
                                    }
                                }
                            }
                            if (partyArgs != null) {
                                com.osbin.butaca.ui.party.PartyTopButton(active = partyPanel, inParty = inParty) {
                                    partyPanel = !partyPanel; panel = Panel.NONE; poke()
                                }
                            }
                            if (tracks.containsType(C.TRACK_TYPE_TEXT)) {
                                PillIconButton(Icons.Filled.ClosedCaption, "Subtítulos", active = panel == Panel.SUBTITLES) {
                                    panel = if (panel == Panel.SUBTITLES) Panel.NONE else Panel.SUBTITLES; poke()
                                }
                            }
                            PillIconButton(Icons.Filled.Settings, "Ajustes", active = panel == Panel.SETTINGS) {
                                panel = if (panel == Panel.SETTINGS) Panel.NONE else Panel.SETTINGS; poke()
                            }
                            PillIconButton(Icons.Filled.LockOpen, "Bloquear") { locked = true; panel = Panel.NONE; poke() }
                        }
                    }

                    // Centro
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(54.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SkipButton(forward = false, seconds = settings.playerSkipSeconds) { seekBy(-skipMs); poke() }
                        PlayPauseButton(isPlaying = isPlaying, buffering = buffering, ended = ended) { togglePlay() }
                        SkipButton(forward = true, seconds = settings.playerSkipSeconds) { seekBy(skipMs); poke() }
                    }

                    // Barra de progreso
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(scrubbing ?: position), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.widthIn(min = 52.dp))
                        SeekBar(
                            position = scrubbing ?: position,
                            buffered = buffered,
                            duration = duration,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                            onScrub = { scrubbing = it; poke() },
                            onScrubEnd = { player.seekTo(it); position = it; scrubbing = null; partyActions.emit(); poke() },
                        )
                        Text(
                            if (duration > 0) formatTime(duration) else "--:--",
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.widthIn(min = 52.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    // Panel inferior
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Glass)
                            .border(1.dp, Accent.copy(alpha = .28f), RoundedCornerShape(22.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (volume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            "Volumen", tint = Color.White,
                            modifier = Modifier.size(26.dp).clickable { setVolume(if (volume > 0.01f) 0f else 0.5f); poke() },
                        )
                        MiniSlider(volume, Modifier.width(130.dp).padding(start = 10.dp)) { setVolume(it); poke() }

                        Spacer(Modifier.weight(1f))
                        if (onPrevious != null) PlainIcon(Icons.Filled.SkipPrevious, "Anterior") { onPrevious() }
                        if (onPrevious != null && effectiveNext != null) Spacer(Modifier.width(36.dp))
                        if (effectiveNext != null) PlainIcon(Icons.Filled.SkipNext, nextEp?.label?.let { "Siguiente: $it" } ?: "Siguiente") { effectiveNext() }
                        Spacer(Modifier.weight(1f))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ChipButton(formatSpeed(speed)) {
                                val opts = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)
                                val next = opts[(opts.indexOfFirst { it == speed } + 1).mod(opts.size)]
                                player.setPlaybackSpeed(next); speed = next; partyActions.emit(); poke()
                            }
                            PillIconButton(Icons.Filled.AspectRatio, fit.label) {
                                fit = Fit.entries[(fit.ordinal + 1) % Fit.entries.size]; poke()
                            }
                            if (activity?.supportsPip() == true) {
                                PillIconButton(Icons.Filled.PictureInPictureAlt, "Ventana flotante") {
                                    activity.enterPip(videoAspect); poke()
                                }
                            }
                            PillIconButton(Icons.Filled.ScreenRotation, "Girar") {
                                activity?.let {
                                    it.requestedOrientation =
                                        if (it.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                }
                                poke()
                            }
                        }
                    }
                }
            }
        }

        // ---------- Panel lateral (ajustes / subtítulos)
        AnimatedVisibility(
            visible = panel != Panel.NONE && !locked,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            SidePanel(
                panel = panel,
                player = player,
                tracks = tracks,
                speed = speed,
                fit = fit,
                onSpeed = { player.setPlaybackSpeed(it); speed = it; partyActions.emit() },
                onFit = { fit = it },
                onClose = { panel = Panel.NONE },
                sleepMinutes = sleepMinutes,
                onSleep = { m ->
                    sleepMinutes = m
                    sleepEndAt = if (m > 0) System.currentTimeMillis() + m * 60_000L else 0L
                },
                boost = boost,
                onBoost = { boost = it },
                settings = settings,
            )
        }

        // ---------- Siguiente capítulo / temporizador / ¿Seguís viendo?
        if (!inPip && !locked) {
            val remaining = if (duration > 0) duration - position else Long.MAX_VALUE
            val showNext = nextEp != null && !nextDismissed && !askStillWatching &&
                (ended || (duration > 120_000 && remaining in 1..25_000))
            AnimatedVisibility(
                visible = showNext,
                enter = fadeIn() + slideInHorizontally { it / 2 }, exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding()
                    .padding(end = 18.dp, bottom = if (controls) 120.dp else 24.dp),
            ) {
                if (nextEp != null) NextEpisodeCard(
                    info = nextEp,
                    countdown = countdown,
                    onPlay = { countdown = -1; nextEp.play() },
                    onCancel = { nextDismissed = true; countdown = -1 },
                )
            }
            if (sleepFired) {
                CenterNotice(
                    title = "⏾ Se pausó por el temporizador",
                    body = "Que descansés. Cuando quieras seguís donde te quedaste.",
                    primary = "Seguir viendo" to { sleepFired = false; player.play() },
                    secondary = "Salir" to onBack,
                )
            }
            if (askStillWatching) {
                CenterNotice(
                    title = "¿Seguís viendo?",
                    body = "Ya pasaron varios capítulos seguidos sin que tocaras nada.",
                    primary = "Seguir viendo" to { askStillWatching = false; BingeCounter.autoplayed = 0; nextEp?.play() },
                    secondary = "Salir" to onBack,
                )
            }
        }
        // Al terminar: cuenta regresiva y siguiente capítulo solo (no dentro de un party)
        LaunchedEffect(ended, nextEp, nextDismissed) {
            if (!ended || nextEp == null || nextDismissed) return@LaunchedEffect
            if (sleepMinutes == -1) { sleepMinutes = 0; sleepFired = true; return@LaunchedEffect }
            if (inParty || !settings.autoplayNext) return@LaunchedEffect
            if (settings.stillWatchingAfter > 0 && BingeCounter.autoplayed >= settings.stillWatchingAfter) {
                askStillWatching = true; return@LaunchedEffect
            }
            for (i in settings.autoplayCountdown.coerceAtLeast(0) downTo 1) { countdown = i; delay(1_000) }
            countdown = -1
            BingeCounter.autoplayed++
            nextEp.play()
        }
        // Sin siguiente capítulo: el temporizador "al terminar" también pausa
        LaunchedEffect(ended) { if (ended && nextEp == null && sleepMinutes == -1) { sleepMinutes = 0; sleepFired = true } }

        // ---------- Pantalla de control mientras se ve en la tele
        if (castingThis) {
            com.osbin.butaca.cast.CastControllerScreen(
                onClose = onBack,
                onWatchOnPhone = {
                    com.osbin.butaca.cast.CastManager.disconnect()
                },
                nextLabel = nextEp?.let { "${it.label} · ${it.episodeTitle}" },
                onNext = nextEp?.let { n -> { com.osbin.butaca.cast.CastManager.castNextPending = true; n.play() } },
                nextCountdown = castCountdown,
            )
        }
        if (castPicker && castMedia != null) {
            com.osbin.butaca.cast.CastDevicePicker(
                toCast = castMedia,
                startPos = { player.currentPosition },
                onDismiss = { castPicker = false },
                onCasting = { castPicker = false; player.pause() },
            )
        }

        // ---------- Watch Party
        if (partyArgs != null) {
                PartyLayer(
                    hidden = locked || inPip,
                    player = player,
                    args = partyArgs,
                    actions = partyActions,
                    panelOpen = partyPanel,
                    onPanelOpen = { partyPanel = it; if (it) panel = Panel.NONE; poke() },
                    controlsVisible = controls,
                    onInParty = { inParty = it },
                )
        }
    }
}

/* ======================================================================
 * Piezas
 * ==================================================================== */

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (highlighted) Accent.copy(alpha = .28f) else Glass)
            .border(1.5.dp, if (highlighted) Accent else Faint, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(size * 0.5f)) }
}

@Composable
private fun PillIconButton(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 50.dp, height = 40.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) Accent else Glass)
            .border(1.5.dp, if (active) Accent else Accent.copy(alpha = .55f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (active) OnAccent else Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun ChipButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.height(40.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(14.dp)).background(Glass)
            .border(1.5.dp, Accent.copy(alpha = .55f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
}

@Composable
private fun PlainIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Icon(icon, label, tint = Color.White, modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick).padding(2.dp))
}

@Composable
private fun SkipButton(forward: Boolean, seconds: Int, onClick: () -> Unit) {
    val accent = Accent
    Box(
        Modifier.size(64.dp).clip(CircleShape).background(Glass).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            // Aro con una abertura arriba y un punto que indica el sentido del salto
            drawArc(accent, startAngle = -60f, sweepAngle = 300f, useCenter = false,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            val r = size.minDimension / 2
            val angle = Math.toRadians(if (forward) -60.0 else -120.0)
            drawCircle(
                accent, radius = 3.5.dp.toPx(),
                center = Offset(center.x + r * kotlin.math.cos(angle).toFloat(), center.y + r * kotlin.math.sin(angle).toFloat()),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (forward) Icons.Filled.Forward else Icons.Filled.Replay, null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text("$seconds", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun PlayPauseButton(isPlaying: Boolean, buffering: Boolean, ended: Boolean, onClick: () -> Unit) {
    val accent = Accent
    val scale by animateFloatAsState(if (isPlaying) 1f else 1.06f, label = "pp")
    Box(
        Modifier
            .size(96.dp * scale)
            .shadow(28.dp, CircleShape, ambientColor = accent, spotColor = accent)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(accent.copy(alpha = .35f), Color.Black.copy(alpha = .55f))))
            .border(3.dp, accent, CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(92.dp * scale))
        }
        Icon(
            when { ended -> Icons.Filled.Replay; isPlaying -> Icons.Filled.Pause; else -> Icons.Filled.PlayArrow },
            if (isPlaying) "Pausar" else "Reproducir",
            tint = Color.White,
            modifier = Modifier.size(52.dp),
        )
    }
}

@Composable
private fun SeekBar(
    position: Long,
    buffered: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    onScrub: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
) {
    val accent = Accent
    val accent2 = Accent2
    var dragging by remember { mutableStateOf(false) }
    var last by remember { mutableLongStateOf(0L) }
    val thumb by animateFloatAsState(if (dragging) 11f else 8f, label = "thumb")
    BoxWithConstraints(modifier.height(36.dp)) {
        val w = constraints.maxWidth.toFloat()
        fun at(x: Float) = if (duration > 0) ((x / w).coerceIn(0f, 1f) * duration).toLong() else 0L
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(duration) {
                    detectTapGestures { o -> if (duration > 0) onScrubEnd(at(o.x)) }
                }
                .pointerInput(duration) {
                    detectDragGestures(
                        onDragStart = { o -> dragging = true; last = at(o.x); onScrub(last) },
                        onDrag = { change, _ -> last = at(change.position.x); onScrub(last) },
                        onDragEnd = { dragging = false; onScrubEnd(last) },
                        onDragCancel = { dragging = false; onScrubEnd(last) },
                    )
                },
        ) {
            val cy = size.height / 2
            val trackH = if (dragging) 7.dp.toPx() else 5.dp.toPx()
            val rad = CornerRadius(trackH / 2)
            val p = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val b = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
            drawRoundRect(Color(0x40FFFFFF), Offset(0f, cy - trackH / 2), Size(size.width, trackH), rad)
            drawRoundRect(Color(0x66FFFFFF), Offset(0f, cy - trackH / 2), Size(size.width * b, trackH), rad)
            drawRoundRect(
                Brush.horizontalGradient(listOf(accent, accent2), 0f, size.width * p.coerceAtLeast(0.001f)),
                Offset(0f, cy - trackH / 2), Size(size.width * p, trackH), rad,
            )
            val tx = size.width * p
            drawCircle(accent.copy(alpha = .35f), radius = thumb.dp.toPx() + 6.dp.toPx(), center = Offset(tx, cy))
            drawCircle(Color.White, radius = thumb.dp.toPx(), center = Offset(tx, cy))
            drawCircle(accent, radius = thumb.dp.toPx() * 0.45f, center = Offset(tx, cy))
        }
        if (dragging && duration > 0) {
            val density = LocalDensity.current
            val x = with(density) { (w * (position.toFloat() / duration)).toDp() }
            Text(
                formatTime(position),
                color = OnAccent, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp,
                modifier = Modifier.offset(x = x - 28.dp, y = (-30).dp).clip(RoundedCornerShape(8.dp))
                    .background(AccentGradient).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun MiniSlider(value: Float, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val accent = Accent
    BoxWithConstraints(modifier.height(28.dp)) {
        val w = constraints.maxWidth.toFloat()
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onChange(it.x / w) } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> onChange(change.position.x / w) } },
        ) {
            val cy = size.height / 2
            val th = 5.dp.toPx()
            val v = value.coerceIn(0f, 1f)
            drawRoundRect(Color(0x40FFFFFF), Offset(0f, cy - th / 2), Size(size.width, th), CornerRadius(th / 2))
            drawRoundRect(accent, Offset(0f, cy - th / 2), Size(size.width * v, th), CornerRadius(th / 2))
            drawCircle(Color.White, 7.dp.toPx(), Offset(size.width * v, cy))
            drawCircle(accent, 3.dp.toPx(), Offset(size.width * v, cy))
        }
    }
}

/* ---------- Panel lateral con velocidad, calidad, audio, subtítulos y ajuste ---------- */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SidePanel(
    panel: Panel,
    player: Player,
    tracks: Tracks,
    speed: Float,
    fit: Fit,
    onSpeed: (Float) -> Unit,
    onFit: (Fit) -> Unit,
    onClose: () -> Unit,
    sleepMinutes: Int = 0,
    onSleep: (Int) -> Unit = {},
    boost: Int = 100,
    onBoost: (Int) -> Unit = {},
    settings: AppSettings = AppSettings(),
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun store() = runCatching { ButacaApp.instance.settings }.getOrNull()
    Column(
        Modifier
            .fillMaxHeight()
            .width(340.dp)
            .background(Brush.horizontalGradient(listOf(Color.Transparent, GlassStrong, Color(0xF2100E0C)), startX = 0f, endX = 60f))
            .safeDrawingPadding()
            .padding(start = 28.dp, end = 18.dp, top = 16.dp, bottom = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (panel == Panel.SUBTITLES) "Subtítulos" else "Ajustes", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            Text("Cerrar", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
        }

        val textOptions = trackOptions(tracks, C.TRACK_TYPE_TEXT)
        if (panel == Panel.SUBTITLES) {
            val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            OptionRow("Desactivados", disabled || textOptions.none { it.selected }) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            }
            textOptions.forEach { o ->
                OptionRow(o.label, !disabled && o.selected) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(o.group, o.index))
                        .build()
                }
            }
            // Estilo (se guarda para todos los videos)
            PanelTitle("Tamaño", Icons.Filled.ClosedCaption)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerExtras.SubSizeLabels.forEachIndexed { i, l -> SelectChip(l, settings.subSize == i) { scope.launch { store()?.setSubSize(i) } } }
            }
            PanelTitle("Color", Icons.Filled.ClosedCaption)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerExtras.SubColorLabels.forEachIndexed { i, l -> SelectChip(l, settings.subColor == i) { scope.launch { store()?.setSubColor(i) } } }
            }
            PanelTitle("Fondo", Icons.Filled.ClosedCaption)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerExtras.SubBgLabels.forEachIndexed { i, l -> SelectChip(l, settings.subBg == i) { scope.launch { store()?.setSubBg(i) } } }
            }
            return@Column
        }

        PanelTitle("Temporizador para dormir", Icons.Filled.Bedtime)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerExtras.SleepOptions.forEach { (m, l) -> SelectChip(l, sleepMinutes == m) { onSleep(m) } }
        }

        PanelTitle("Volumen extra", Icons.AutoMirrored.Filled.VolumeUp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(100, 125, 150, 200).forEach { v -> SelectChip("$v%", boost == v) { onBoost(v) } }
        }

        PanelTitle("Velocidad", Icons.Filled.Speed)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                SelectChip(formatSpeed(s), speed == s) { onSpeed(s) }
            }
        }

        val videoOptions = trackOptions(tracks, C.TRACK_TYPE_VIDEO)
        if (videoOptions.size > 1) {
            PanelTitle("Calidad", Icons.Filled.Settings)
            val auto = !player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("Auto", auto) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                }
                videoOptions.sortedByDescending { it.height }.forEach { o ->
                    SelectChip(o.label, !auto && o.selected) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setOverrideForType(TrackSelectionOverride(o.group, o.index)).build()
                    }
                }
            }
        }

        val audioOptions = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
        if (audioOptions.size > 1) {
            PanelTitle("Audio", Icons.AutoMirrored.Filled.VolumeUp)
            audioOptions.forEach { o ->
                OptionRow(o.label, o.selected) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setOverrideForType(TrackSelectionOverride(o.group, o.index)).build()
                }
            }
        }

        if (textOptions.isNotEmpty()) {
            PanelTitle("Subtítulos", Icons.Filled.ClosedCaption)
            val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("No", disabled || textOptions.none { it.selected }) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                }
                textOptions.forEach { o ->
                    SelectChip(o.label, !disabled && o.selected) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(o.group, o.index)).build()
                    }
                }
            }
        }

        PanelTitle("Pantalla", Icons.Filled.AspectRatio)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fit.entries.forEach { f -> SelectChip(f.label, fit == f) { onFit(f) } }
        }
    }
}

@Composable
private fun PanelTitle(text: String, icon: ImageVector) {
    Row(Modifier.padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text.uppercase(), color = SoftText, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 1.2.sp)
    }
}

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) AccentGradient else Brush.linearGradient(listOf(Color(0x1FFFFFFF), Color(0x1FFFFFFF))))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        color = if (selected) OnAccent else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
    )
}

@Composable
private fun OptionRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent.copy(alpha = .2f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Filled.Check, null, tint = Accent)
    }
}

/* ---------- Utilidades ---------- */
private data class TrackOption(
    val group: androidx.media3.common.TrackGroup,
    val index: Int,
    val label: String,
    val selected: Boolean,
    val height: Int,
)

@OptIn(UnstableApi::class)
private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
    val out = mutableListOf<TrackOption>()
    var n = 1
    tracks.groups.filter { it.type == type }.forEach { g ->
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val lang = f.language?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale("es")).replaceFirstChar { c -> c.uppercase() } }
            val label = when (type) {
                C.TRACK_TYPE_VIDEO -> if (f.height > 0) "${f.height}p" else "Pista ${n}"
                else -> listOfNotNull(f.label, lang).distinct().joinToString(" · ").ifBlank { "Pista $n" }
            }
            out += TrackOption(g.mediaTrackGroup, i, label, g.isTrackSelected(i), f.height)
            n++
        }
    }
    return out.distinctBy { it.label + it.height }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

private fun formatSpeed(s: Float) = if (s % 1f == 0f) "${s.toInt()}.0x" else "${s}x"

private fun Context.findActivityOrNull(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}


/** Tarjeta "Siguiente capítulo" con cuenta regresiva */
@Composable
private fun NextEpisodeCard(info: NextEpisodeInfo, countdown: Int, onPlay: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.width(300.dp).clip(RoundedCornerShape(18.dp)).background(GlassStrong)
            .border(1.dp, Accent.copy(alpha = .6f), RoundedCornerShape(18.dp)).padding(14.dp),
    ) {
        Text("Siguiente capítulo", color = SoftText, fontSize = 12.sp)
        Text("${info.label} · ${info.episodeTitle}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Accent).clickable(onClick = onPlay)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = OnAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (countdown > 0) "Ver en $countdown" else "Ver ahora", color = OnAccent, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(10.dp))
            Text("Cancelar", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onCancel).padding(9.dp))
        }
    }
}

/** Aviso centrado con dos botones (temporizador, ¿seguís viendo?) */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CenterNotice(
    title: String,
    body: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).clickable(enabled = false) { }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 380.dp).clip(RoundedCornerShape(22.dp)).background(GlassStrong)
                .border(1.dp, Accent.copy(alpha = .5f), RoundedCornerShape(22.dp)).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            Spacer(Modifier.height(6.dp))
            Text(body, color = SoftText, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    primary.first, color = OnAccent, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).clickable(onClick = primary.second).padding(horizontal = 18.dp, vertical = 11.dp),
                )
                Text(
                    secondary.first, color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Glass).clickable(onClick = secondary.second).padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
        }
    }
}
