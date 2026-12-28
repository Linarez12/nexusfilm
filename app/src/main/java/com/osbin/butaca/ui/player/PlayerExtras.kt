package com.osbin.butaca.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.CaptionStyleCompat
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.WatchKeys

/* =====================================================================
 *  Extras del reproductor: siguiente capítulo, temporizador, PiP,
 *  estilo de subtítulos y volumen extra.
 * ===================================================================== */

/** Siguiente capítulo disponible (lo pone PlayerScreen, lo muestra ButacaPlayerUi) */
data class NextEpisodeInfo(
    val label: String,
    val episodeTitle: String,
    val thumb: String,
    val play: () -> Unit,
)

val LocalNextEpisode = staticCompositionLocalOf<NextEpisodeInfo?> { null }

/** Capítulos que se pasaron solos sin que nadie tocara nada (para "¿Seguís viendo?") */
internal object BingeCounter {
    var autoplayed = 0
}

object PlayerExtras {

    /** "123:2:5" → (123, 2, 5) */
    fun parseEpisodeKey(key: String): Triple<Int, Int, Int>? {
        val p = key.split(":")
        if (p.size != 3) return null
        val id = p[0].toIntOrNull() ?: return null
        val s = p[1].toIntOrNull() ?: return null
        val e = p[2].toIntOrNull() ?: return null
        return Triple(id, s, e)
    }

    data class Next(val playable: Playable, val season: Int, val episode: Int, val episodeTitle: String, val thumb: String)

    /**
     * Busca el capítulo que sigue (pasa de temporada si hace falta).
     * Prefiere el mismo servidor que se estaba usando.
     */
    fun nextEpisode(d: ItemDetail, key: String, currentServer: String = "", currentMeta: ContinueWatchingMeta? = null): Next? {
        val (id, season, episode) = parseEpisodeKey(key) ?: return null
        if (id != d.id) return null
        val flat = d.seasons.sortedBy { it.number }.flatMap { s ->
            s.episodes.sortedBy { it.number }.filter { it.availableServers().isNotEmpty() }.map { s.number to it }
        }
        val idx = flat.indexOfFirst { it.first == season && it.second.number == episode }
        if (idx < 0 || idx + 1 >= flat.size) return null
        val (sn, ep) = flat[idx + 1]
        val servers = ep.availableServers()
        val srv = servers.firstOrNull { currentServer.isNotBlank() && it.server.equals(currentServer, true) } ?: servers.first()
        val wk = WatchKeys.episode(d.id, sn, ep.number)
        val type = srv.type.ifBlank { ep.videoType }
        val epTitle = ep.title.ifBlank { "Episodio ${ep.number}" }
        val meta = currentMeta?.copy(
            season = sn,
            episode = ep.number,
            episodeTitle = epTitle,
            poster = ep.thumb.ifBlank { currentMeta.poster },
            serverName = srv.server,
            serverLink = srv.url,
            serverType = type,
            watchKey = wk,
        )
        return Next(
            playable = Playable(url = srv.url, type = type, title = "${d.title} · T$sn E${ep.number}", key = wk, continueMeta = meta),
            season = sn, episode = ep.number, episodeTitle = epTitle, thumb = ep.thumb.ifBlank { d.backdrop },
        )
    }

    // ---------------- Subtítulos
    val SubSizeLabels = listOf("Pequeño", "Normal", "Grande", "Enorme")
    val SubColorLabels = listOf("Blanco", "Amarillo", "Celeste", "Verde")
    val SubBgLabels = listOf("Contorno", "Fondo suave", "Fondo negro")
    private val subColors = listOf(0xFFFFFFFF.toInt(), 0xFFFFE34D.toInt(), 0xFF7FE3FF.toInt(), 0xFF8CFF9B.toInt())

    fun subtitleFraction(size: Int) = listOf(0.045f, 0.058f, 0.072f, 0.09f)[size.coerceIn(0, 3)]
    fun subtitleColor(color: Int) = subColors[color.coerceIn(0, 3)]

    @OptIn(UnstableApi::class)
    fun captionStyle(color: Int, bg: Int): CaptionStyleCompat {
        val fg = subtitleColor(color)
        return when (bg) {
            1 -> CaptionStyleCompat(fg, 0x99000000.toInt(), 0, CaptionStyleCompat.EDGE_TYPE_NONE, 0, null)
            2 -> CaptionStyleCompat(fg, 0xFF000000.toInt(), 0, CaptionStyleCompat.EDGE_TYPE_NONE, 0, null)
            else -> CaptionStyleCompat(fg, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, 0xFF000000.toInt(), null)
        }
    }

    // ---------------- Volumen extra
    /** 100 % = normal, 150 % ≈ +3.5 dB, 200 % ≈ +6 dB (en milibeles) */
    fun boostGainMb(percent: Int): Int = when {
        percent <= 100 -> 0
        else -> (2000 * kotlin.math.log10(percent / 100.0)).toInt()
    }

    val SleepOptions = listOf(0 to "Apagado", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hora", 90 to "1 h 30", -1 to "Al terminar")

    fun formatRemaining(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(t / 60, t % 60)
    }
}

// ---------------- Picture-in-Picture

fun Activity.supportsPip(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

fun Activity.enterPip(aspect: Rational?): Boolean {
    if (!supportsPip() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return runCatching {
        val b = PictureInPictureParams.Builder()
        aspect?.let { b.setAspectRatio(clampAspect(it)) }
        enterPictureInPictureMode(b.build())
    }.getOrDefault(false)
}

/** Android solo acepta entre 1:2.39 y 2.39:1 */
private fun clampAspect(r: Rational): Rational {
    val v = r.toFloat()
    return when {
        v > 2.39f -> Rational(239, 100)
        v < 1 / 2.39f -> Rational(100, 239)
        else -> r
    }
}

/** true mientras la app está en ventana flotante */
@Composable
fun rememberInPip(activity: Activity?): Boolean {
    var inPip by remember { mutableStateOf(activity?.let { Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && it.isInPictureInPictureMode } ?: false) }
    val ca = activity as? ComponentActivity
    DisposableEffect(ca) {
        if (ca == null) return@DisposableEffect onDispose { }
        val l = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        ca.addOnPictureInPictureModeChangedListener(l)
        onDispose { ca.removeOnPictureInPictureModeChangedListener(l) }
    }
    return inPip
}

/**
 * Entra solo a PiP al salir de la app (botón Inicio) mientras se reproduce.
 * Android 12+: auto-enter nativo; antes: al detectar que el usuario sale.
 */
@Composable
fun AutoPipEffect(activity: Activity?, enabled: Boolean, playing: Boolean, aspect: Rational?) {
    val ca = activity as? ComponentActivity ?: return
    if (!ca.supportsPip()) return
    val shouldPip by rememberUpdatedState(enabled && playing)
    val aspectNow by rememberUpdatedState(aspect)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisposableEffect(enabled, playing, aspect) {
            runCatching {
                val b = PictureInPictureParams.Builder().setAutoEnterEnabled(enabled && playing)
                aspect?.let { b.setAspectRatio(clampAspect(it)) }
                ca.setPictureInPictureParams(b.build())
            }
            onDispose { }
        }
        DisposableEffect(Unit) {
            onDispose { runCatching { ca.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) } }
        }
    } else {
        DisposableEffect(ca) {
            val r = Runnable { if (shouldPip) ca.enterPip(aspectNow) }
            ca.addOnUserLeaveHintListener(r)
            onDispose { ca.removeOnUserLeaveHintListener(r) }
        }
    }
}

// ---------------- Volumen extra

@OptIn(UnstableApi::class)
@Composable
fun VolumeBoostEffect(player: Player, percent: Int) {
    val exo = player as? ExoPlayer ?: return
    DisposableEffect(exo, percent) {
        if (percent <= 100) return@DisposableEffect onDispose { }
        val enhancer = runCatching {
            LoudnessEnhancer(exo.audioSessionId).apply {
                setTargetGain(PlayerExtras.boostGainMb(percent))
                enabled = true
            }
        }.getOrNull()
        onDispose { runCatching { enhancer?.release() } }
    }
}

/** Para usar desde otras pantallas (Ajustes) */
fun supportsPipOf(activity: Activity): Boolean = activity.supportsPip()
