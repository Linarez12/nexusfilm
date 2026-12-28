package com.osbin.butaca.cast

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.OnAccent
import kotlinx.coroutines.delay

private val Glass = Color(0x99141210)
private val GlassStrong = Color(0xEE141210)
private val Soft = Color(0xCCFFFFFF)

/** Botón de transmitir para la barra del reproductor */
@Composable
fun CastTopButton(onClick: () -> Unit) {
    val on = CastManager.connected
    val pulse = rememberInfiniteTransition(label = "cast")
    val a by pulse.animateFloat(.45f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Box(
        Modifier.size(width = 50.dp, height = 40.dp).clip(RoundedCornerShape(14.dp))
            .background(if (on) Accent else Glass)
            .border(1.5.dp, if (on) Accent else Accent.copy(alpha = .55f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (on) Icons.Filled.CastConnected else Icons.Filled.Cast, "Transmitir a la tele",
            tint = if (on) OnAccent else Color.White,
            modifier = Modifier.size(22.dp).alpha(if (CastManager.connecting) a else 1f),
        )
    }
}

/**
 * Elegir tele. Si ya hay una conectada ofrece mandar el video o desconectar.
 * [toCast] = lo que se va a mandar (null si solo se quiere conectar).
 */
@Composable
fun CastDevicePicker(toCast: CastMedia?, startPos: () -> Long, onDismiss: () -> Unit, onCasting: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { CastManager.init(context) }
    DisposableEffect(Unit) {
        CastManager.startScan()
        onDispose { CastManager.stopScan() }
    }
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(8_000); waited = true }
    // Al conectar y empezar a cargar, cerrar
    LaunchedEffect(CastManager.connected, CastManager.media) {
        if (CastManager.connected && toCast != null && CastManager.media?.url == toCast.url) onCasting()
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(24.dp)).background(GlassStrong)
                .border(1.dp, Accent.copy(alpha = .4f), RoundedCornerShape(24.dp)).padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Cast, null, tint = Accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Text("Transmitir a la tele", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            }

            if (!CastManager.available) {
                Text(
                    "Este teléfono no tiene los Servicios de Google Play actualizados, que son los que se usan para transmitir.",
                    color = Soft, fontSize = 14.sp,
                )
                return@Column
            }

            if (CastManager.connected) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = .18f)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CastConnected, null, tint = Accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Conectado a", color = Soft, fontSize = 12.sp)
                        Text(CastManager.deviceName, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (toCast != null) {
                    BigButton("Mandar este video a la tele", Icons.Filled.Tv) {
                        CastManager.cast(toCast, startPos()); onCasting()
                    }
                    Spacer(Modifier.height(8.dp))
                }
                BigButton("Dejar de transmitir", Icons.Filled.Close, primary = false) { CastManager.disconnect(); onDismiss() }
                return@Column
            }

            Text("Teles en tu Wi‑Fi", color = Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CastManager.devices.forEach { d ->
                    val busy = d.connecting || (CastManager.connecting && pickedId == d.id)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .06f))
                            .clickable(enabled = !CastManager.connecting) {
                                pickedId = d.id
                                CastManager.connect(d.id, toCast, startPos())
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Tv, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (d.description.isNotBlank()) Text(d.description, color = Soft, fontSize = 12.sp, maxLines = 1)
                        }
                        if (busy) CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    }
                }
                if (CastManager.devices.isEmpty()) {
                    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Buscando teles…", color = Color.White)
                    }
                }
                if (waited && CastManager.devices.isEmpty()) {
                    Text(
                        "¿No aparece? Revisá que:\n• La tele (Chromecast, Google TV, Android TV o con Chromecast integrado) esté encendida.\n• El teléfono y la tele estén en la misma red Wi‑Fi (no datos móviles).\n• El Wi‑Fi no sea de invitados o de un hotel que bloquee aparatos.",
                        color = Soft, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                }
            }
            CastManager.error?.let {
                Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

private var pickedId by mutableStateOf("")

@Composable
private fun BigButton(text: String, icon: ImageVector, primary: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (primary) Accent else Color.White.copy(alpha = .08f))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (primary) OnAccent else Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (primary) OnAccent else Color.White, fontWeight = FontWeight.ExtraBold)
    }
}

/**
 * Pantalla tipo control remoto mientras se ve en la tele:
 * póster, título, barra de tiempo, play/pausa, ±10 s, volumen de la tele, subtítulos.
 */
@Composable
fun CastControllerScreen(
    onClose: () -> Unit,
    onWatchOnPhone: (() -> Unit)? = null,
    nextLabel: String? = null,
    onNext: (() -> Unit)? = null,
    nextCountdown: Int = -1,
) {
    val m = CastManager.media
    BackHandler(onBack = onClose)
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0B0A0F))
            .pointerInput(Unit) { detectTapGestures { } }, // que no pasen toques al video de abajo
    ) {
        // Fondo: imagen grande desenfocada
        val bg = m?.backdrop?.ifBlank { m.poster } ?: ""
        if (bg.isNotBlank()) {
            AsyncImage(
                model = bg, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(28.dp) else Modifier).alpha(.55f),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC0B0A0F), Color(0xFF0B0A0F))),
            ),
        )

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            // Barra superior
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Minimizar", tint = Color.White, modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Glass).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CastConnected, null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("En ${CastManager.deviceName}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }

            if (landscape) {
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Poster(m, Modifier.fillMaxWidth(.22f))
                    Column(Modifier.weight(1f)) { ControllerBody(m, onWatchOnPhone, nextLabel, onNext, nextCountdown) }
                }
            } else {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(18.dp))
                    Poster(m, Modifier.fillMaxWidth(.62f))
                    Spacer(Modifier.height(22.dp))
                    ControllerBody(m, onWatchOnPhone, nextLabel, onNext, nextCountdown)
                }
            }
        }
    }
}

@Composable
private fun Poster(m: CastMedia?, modifier: Modifier) {
    Box(
        modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .06f))
            .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Tv, null, tint = Soft, modifier = Modifier.size(56.dp))
        if (!m?.poster.isNullOrBlank()) {
            AsyncImage(model = m!!.poster, contentDescription = m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (CastManager.state == CastPlayState.LOADING || CastManager.state == CastPlayState.BUFFERING) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
        }
    }
}

@Composable
private fun ControllerBody(
    m: CastMedia?,
    onWatchOnPhone: (() -> Unit)?,
    nextLabel: String?,
    onNext: (() -> Unit)?,
    nextCountdown: Int,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            m?.title.orEmpty().ifBlank { "Transmitiendo" }, color = Color.White, fontWeight = FontWeight.ExtraBold,
            fontSize = 22.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (!m?.subtitle.isNullOrBlank()) Text(m!!.subtitle, color = Soft, fontSize = 15.sp, textAlign = TextAlign.Center)
        val status = when (CastManager.state) {
            CastPlayState.LOADING -> "Abriendo en la tele…"
            CastPlayState.BUFFERING -> "Cargando…"
            CastPlayState.PAUSED -> "En pausa"
            CastPlayState.ENDED -> "Terminó"
            CastPlayState.IDLE -> if (CastManager.error != null) "" else "Listo"
            CastPlayState.PLAYING -> ""
        }
        if (status.isNotBlank()) Text(status, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        CastManager.error?.let {
            Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }

        // Barra de tiempo
        Spacer(Modifier.height(18.dp))
        var dragging by remember { mutableStateOf(false) }
        var dragValue by remember { mutableFloatStateOf(0f) }
        val dur = CastManager.duration.coerceAtLeast(1L)
        val shown = if (dragging) dragValue else (CastManager.position.toFloat() / dur).coerceIn(0f, 1f)
        Slider(
            value = shown,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { CastManager.seekTo((dragValue * dur).toLong()); dragging = false },
            enabled = CastManager.duration > 0,
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Color.White.copy(alpha = .25f)),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(if (dragging) (dragValue * dur).toLong() else CastManager.position), color = Soft, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(if (CastManager.duration > 0) "-" + fmt(CastManager.duration - CastManager.position) else "--:--", color = Soft, fontSize = 13.sp)
        }

        // Controles
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            RoundIcon(Icons.Filled.Replay10, "Atrás 10 s", 56.dp) { CastManager.skip(-10_000) }
            val playing = CastManager.state == CastPlayState.PLAYING
            Box(
                Modifier.size(82.dp).clip(CircleShape).background(Accent).clickable { CastManager.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        CastManager.state == CastPlayState.ENDED -> Icons.Filled.Replay
                        playing -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    },
                    if (playing) "Pausar" else "Reproducir", tint = OnAccent, modifier = Modifier.size(44.dp),
                )
            }
            RoundIcon(Icons.Filled.Forward10, "Adelante 10 s", 56.dp) { CastManager.skip(10_000) }
        }

        // Volumen de la tele
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { CastManager.setMute(!CastManager.muted) }) {
                Icon(if (CastManager.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Silenciar", tint = Color.White)
            }
            var vol by remember { mutableFloatStateOf(CastManager.volume.toFloat()) }
            LaunchedEffect(CastManager.volume) { vol = CastManager.volume.toFloat() }
            Slider(
                value = if (CastManager.muted) 0f else vol,
                onValueChange = { vol = it; CastManager.setVolumeLevel(it.toDouble()) },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = .25f)),
            )
        }

        // Siguiente capítulo en la tele
        if (nextLabel != null && onNext != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = if (CastManager.state == CastPlayState.ENDED) 1f else .18f))
                    .clickable(onClick = onNext).padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val strong = CastManager.state == CastPlayState.ENDED
                Icon(Icons.Filled.SkipNext, null, tint = if (strong) OnAccent else Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Siguiente: $nextLabel" + if (nextCountdown > 0) " · en $nextCountdown" else "",
                    color = if (strong) OnAccent else Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Acciones
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (CastManager.hasSubtitles) {
                Chip(if (CastManager.subtitlesOn) "Subtítulos: sí" else "Subtítulos: no", Icons.Filled.ClosedCaption, CastManager.subtitlesOn) {
                    CastManager.setSubtitles(!CastManager.subtitlesOn)
                }
            }
            if (onWatchOnPhone != null) Chip("Ver en el teléfono", Icons.Filled.PhoneAndroid, false, onWatchOnPhone)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Dejar de transmitir", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { CastManager.disconnect() }.padding(12.dp),
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(Glass).border(1.dp, Color.White.copy(alpha = .15f), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(size * .5f))
    }
}

@Composable
private fun Chip(text: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Glass).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (on) OnAccent else Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = if (on) OnAccent else Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

private fun fmt(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val mm = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, mm, s) else "%d:%02d".format(mm, s)
}

/**
 * Barrita de "transmitiendo" en toda la app (cuando salís del reproductor la tele sigue).
 * Al tocarla se abre la pantalla de control.
 */
@Composable
fun BoxScope.CastMiniHost(bottomPadding: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { CastManager.init(context) }
    var expanded by remember { mutableStateOf(false) }
    val show = CastManager.connected && CastManager.media != null && !CastManager.playerOnScreen
    AnimatedVisibility(
        visible = show && !expanded,
        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottomPadding, start = 12.dp, end = 12.dp),
    ) {
        val m = CastManager.media
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(GlassStrong)
                .border(1.dp, Accent.copy(alpha = .45f), RoundedCornerShape(18.dp))
                .clickable { expanded = true }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 40.dp, height = 56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = .08f))) {
                if (!m?.poster.isNullOrBlank()) AsyncImage(model = m!!.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(m?.title.orEmpty(), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CastConnected, null, tint = Accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(CastManager.deviceName, color = Soft, fontSize = 12.sp, maxLines = 1)
                }
            }
            IconButton(onClick = { CastManager.togglePlay() }) {
                Icon(if (CastManager.state == CastPlayState.PLAYING) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir o pausar", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = { CastManager.disconnect() }) {
                Icon(Icons.Filled.Close, "Dejar de transmitir", tint = Soft)
            }
        }
    }
    if (expanded && show) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            CastControllerScreen(onClose = { expanded = false })
        }
    } else if (expanded) {
        expanded = false
    }
}
