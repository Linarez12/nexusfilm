package com.osbin.butaca.ui.party

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.party.PartyArgs
import com.osbin.butaca.data.party.PartyMath
import com.osbin.butaca.data.party.PartyMember
import com.osbin.butaca.data.party.PartyMessage
import com.osbin.butaca.data.party.PartyMeta
import com.osbin.butaca.data.party.PartyProfile
import com.osbin.butaca.data.party.PartyRepository
import com.osbin.butaca.data.party.PartyState
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.OnAccent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private val PGlass = Color(0x99141210)
private val PGlassStrong = Color(0xEE141210)
private val PSoft = Color(0xCCFFFFFF)
private val Danger = Color(0xFFFF8A80)
private val Reactions = listOf("😂", "😱", "🔥", "😍", "👏", "😢", "🍿", "💀")
private val MemberColors = listOf(
    Color(0xFFFF7A2F), Color(0xFF4FC3F7), Color(0xFF81C784), Color(0xFFFFD54F),
    Color(0xFFBA68C8), Color(0xFFF06292), Color(0xFF4DB6AC), Color(0xFFE57373),
)
private fun colorFor(uid: String) = MemberColors[(uid.hashCode() and 0x7fffffff) % MemberColors.size]

private data class Floating(val id: String, val emoji: String, val name: String, val x: Float)
private data class Bubble(val msg: PartyMessage, val shownAt: Long)

/**
 * Lo que la persona toca en los controles (play, pausa, saltar, barra, velocidad).
 * Solo eso se comparte: nada de pausas automáticas, recargas ni "continuar desde".
 */
class PartyUserActions {
    internal var listener: (() -> Unit)? = null
    fun emit() { listener?.invoke() }
}

/**
 * Sala activa en este proceso. Si la pantalla del reproductor se vuelve a crear
 * (cambia el modo, Android recrea la actividad…) se retoma sin salir del party.
 */
private object PartyActive {
    var code: String? = null
    var key: String = ""
    var joinedAt: Long = 0L
    var leaveJob: Job? = null
    fun clear() { code = null; key = ""; joinedAt = 0L; leaveJob = null }
}

/** Mensajes sin leer, para el globito del botón de la barra superior */
private object PartyBadge {
    var unread by mutableIntStateOf(0)
}

/** Estado del party mientras el reproductor está abierto */
private class PartySession {
    var code by mutableStateOf<String?>(null)
    var meta by mutableStateOf<PartyMeta?>(null)
    var state by mutableStateOf<PartyState?>(null)
    var members by mutableStateOf<List<PartyMember>>(emptyList())
    var offset by mutableLongStateOf(0L)
    var myUid by mutableStateOf("")
    var joinedAt by mutableLongStateOf(0L)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)
    var synced by mutableStateOf(false)
    var connected by mutableStateOf(true)
    var unread by mutableIntStateOf(0)
    val chat = mutableStateListOf<PartyMessage>()
    val bubbles = mutableStateListOf<Bubble>()
    val floating = mutableStateListOf<Floating>()

    val isHost get() = meta != null && meta?.hostId == myUid
    val canControl get() = meta?.control != "host" || isHost
    fun serverNow() = System.currentTimeMillis() + offset
    fun nameOf(uid: String) = members.firstOrNull { it.uid == uid }?.name
        ?: if (uid == meta?.hostId) meta?.hostName.orEmpty().ifBlank { "Alguien" } else "Alguien"

    fun reset() {
        code = null; meta = null; state = null; members = emptyList(); synced = false; unread = 0
        bubbles.clear(); floating.clear()
    }
}

/** Botón del grupo para la barra superior del reproductor */
@Composable
fun PartyTopButton(active: Boolean, inParty: Boolean, onClick: () -> Unit) {
    Box {
        Box(
            Modifier.size(width = 50.dp, height = 40.dp).clip(RoundedCornerShape(14.dp))
                .background(if (active || inParty) Accent else PGlass)
                .border(1.5.dp, if (active || inParty) Accent else Accent.copy(alpha = .55f), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Groups, "Ver en grupo", tint = if (active || inParty) OnAccent else Color.White, modifier = Modifier.size(22.dp)) }
        val unread = PartyBadge.unread
        if (unread > 0 && !active) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(18.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) { Text(if (unread > 9) "9+" else "$unread", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/**
 * Capa del Watch Party sobre ButacaPlayerUi: sincroniza play/pausa/posición/velocidad
 * con Firebase y muestra el código, miembros, chat y reacciones.
 */
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.PartyLayer(
    player: Player,
    args: PartyArgs,
    actions: PartyUserActions,
    panelOpen: Boolean,
    onPanelOpen: (Boolean) -> Unit,
    controlsVisible: Boolean,
    onInParty: (Boolean) -> Unit,
    /** Pantalla bloqueada o ventana flotante: la sala sigue, solo no se dibuja */
    hidden: Boolean = false,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val profile = remember { PartyProfile(context) }
    val s = remember { PartySession() }
    var askName by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var hideBubbles by remember { mutableStateOf(profile.hideBubbles) }
    var quickReact by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }

    LaunchedEffect(s.code) { onInParty(s.code != null) }
    LaunchedEffect(s.toast) { if (s.toast != null) { delay(2800); s.toast = null } }
    LaunchedEffect(panelOpen) { if (panelOpen) s.unread = 0 }
    LaunchedEffect(s.unread) { PartyBadge.unread = s.unread }
    LaunchedEffect(quickReact) { if (quickReact) { delay(5_000); quickReact = false } }

    // Para no tomar como "del usuario" lo que hace la propia sincronización
    var suppressUntil by remember { mutableLongStateOf(0L) }
    fun suppress(ms: Long = 1_200L) { suppressUntil = SystemClock.uptimeMillis() + ms }

    fun applyState(st: PartyState, force: Boolean = false) {
        // Si todavía no cargó, la corrección periódica lo aplica cuando esté listo
        if (player.playbackState == Player.STATE_IDLE && player.duration <= 0) return
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        val expected = PartyMath.expectedPosition(st, s.serverNow(), dur)
        suppress()
        if (player.playbackParameters.speed != st.speed) player.playbackParameters = PlaybackParameters(st.speed)
        val shouldSeek = if (force) kotlin.math.abs(player.currentPosition - expected) > 350L
        else PartyMath.needsSeek(player.currentPosition, expected)
        if (shouldSeek) player.seekTo(expected)
        if (player.playWhenReady != st.playing) player.playWhenReady = st.playing
        s.synced = true
    }

    fun withName(action: () -> Unit) {
        if (profile.name.isBlank()) { pendingAction = action; askName = true } else action()
    }

    fun start(code: String, joinedAt: Long) {
        PartyActive.leaveJob?.cancel()
        PartyActive.code = code; PartyActive.key = args.key; PartyActive.joinedAt = joinedAt
        s.joinedAt = joinedAt
        s.chat.clear(); s.bubbles.clear(); s.floating.clear(); s.unread = 0
        s.code = code
    }

    fun endSession(message: String? = null) {
        if (PartyActive.code == s.code) PartyActive.clear()
        s.reset()
        if (message != null) s.toast = message
    }

    fun create() = withName {
        scope.launch {
            s.busy = true; s.error = null
            runCatching {
                s.myUid = PartyRepository.ensureUser()
                PartyRepository.create(args, profile.name, player.currentPosition, player.playWhenReady)
            }.onSuccess { m ->
                s.meta = m; s.synced = true; start(m.code, 0L)
                s.toast = "Party creado: ${m.code}"
            }.onFailure { s.error = it.message ?: "No se pudo crear el party" }
            s.busy = false
        }
    }

    /** silent = volver a la misma sala sin avisos (reconexión / pantalla recreada) */
    fun join(rawCode: String, silent: Boolean = false, keepJoinedAt: Long = 0L) = withName {
        val code = PartyMath.normalizeCode(rawCode)
        if (code == null) { s.error = "Código inválido (ej. NX-4K7P)"; return@withName }
        scope.launch {
            s.busy = true; s.error = null
            runCatching {
                s.myUid = PartyRepository.ensureUser()
                val m = PartyRepository.fetchMeta(code) ?: error("Ese party ya no existe")
                if (PartyMath.isExpired(m.createdAt, System.currentTimeMillis())) error("Ese party ya expiró")
                if (m.key != args.key) error("Ese party está viendo «${m.title}». Unite desde Inicio → Unirse a un party.")
                PartyRepository.join(code, profile.name, keepJoinedAt)
                m
            }.onSuccess { m ->
                s.meta = m; s.synced = false; start(code, keepJoinedAt)
                if (!silent) s.toast = "Te uniste al party de ${m.hostName.ifBlank { "tu amigo" }}"
            }.onFailure {
                if (silent) { PartyActive.clear(); s.toast = it.message }
                s.error = it.message ?: "No se pudo unir"
            }
            s.busy = false
        }
    }

    // Llegó con código (desde Inicio) o la pantalla se recreó estando en una sala
    LaunchedEffect(args.joinCode, args.key) {
        if (s.code != null) return@LaunchedEffect
        val resume = PartyActive.code
        when {
            resume != null && PartyActive.key == args.key -> {
                PartyActive.leaveJob?.cancel()
                join(resume, silent = true, keepJoinedAt = PartyActive.joinedAt)
            }
            args.joinCode.isNotBlank() -> {
                if (profile.name.isBlank()) onPanelOpen(true)
                join(args.joinCode)
            }
        }
    }

    fun leave() {
        val code = s.code ?: return
        val host = s.isHost
        val members = s.members
        ButacaApp.instance.appScope.launch { PartyRepository.leave(code, host, members) }
        endSession()
    }

    fun closeForAll() {
        val code = s.code ?: return
        ButacaApp.instance.appScope.launch { PartyRepository.close(code) }
        endSession("Cerraste el party")
    }

    /*
     * Al cerrar el reproductor se sale del party (con 3 s de gracia por si la pantalla
     * solo se está recreando). Si Android destruye la actividad en segundo plano, no se
     * sale: al volver se retoma la misma sala.
     */
    DisposableEffect(Unit) {
        onDispose {
            val code = s.code ?: return@onDispose
            val alive = (activity as? ComponentActivity)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
            val finishing = activity?.isFinishing == true
            PartyBadge.unread = 0
            if (!alive && !finishing) return@onDispose
            val host = s.isHost
            val members = s.members
            PartyActive.leaveJob?.cancel()
            PartyActive.leaveJob = ButacaApp.instance.appScope.launch {
                delay(3_000)
                if (PartyActive.code == code) {
                    PartyRepository.leave(code, host, members)
                    PartyActive.clear()
                }
            }
        }
    }

    val panelOpenNow = rememberUpdatedState(panelOpen)
    var buffering by remember { mutableStateOf(false) }
    var inBackground by remember { mutableStateOf(false) }

    // ---------------- Flujos en vivo
    val code = s.code
    if (code != null) {
        LaunchedEffect(code) {
            PartyRepository.serverOffset().catch { }.collect { s.offset = it }
        }
        // Conexión: al volver la señal se vuelve a entrar a la sala con el mismo lugar
        LaunchedEffect(code) {
            var was = true
            PartyRepository.connected().catch { }.collect { c ->
                s.connected = c
                if (c && !was) {
                    runCatching { PartyRepository.join(code, profile.name, s.joinedAt) }
                    s.state?.let { applyState(it) }
                }
                was = c
            }
        }
        LaunchedEffect(code) {
            val uid = s.myUid.ifBlank { runCatching { PartyRepository.ensureUser() }.getOrDefault("") }
            if (uid.isBlank()) return@LaunchedEffect
            PartyRepository.kicked(code, uid).catch { }.collect { k ->
                if (k) endSession("El anfitrión te sacó del party")
            }
        }
        LaunchedEffect(code) {
            var seen = false
            PartyRepository.meta(code).catch { s.error = it.message }.collect { m ->
                if (m == null) {
                    if (seen || s.meta != null) endSession("El party se cerró")
                } else {
                    val old = s.meta
                    if (old != null && old.control != m.control && m.hostId != s.myUid) {
                        s.toast = if (m.control == "host") "👑 Ahora solo el anfitrión controla" else "Todos pueden controlar"
                    }
                    if (old != null && old.hostId != m.hostId) {
                        s.toast = if (m.hostId == s.myUid) "👑 Ahora sos el anfitrión" else "👑 ${m.hostName} ahora es el anfitrión"
                    }
                    seen = true; s.meta = m
                }
            }
        }
        LaunchedEffect(code) {
            PartyRepository.state(code).catch { }.collect { st ->
                if (st != null) {
                    val prev = s.state
                    if (st.by != s.myUid && s.synced) {
                        PartyMath.describeChange(prev, st, s.nameOf(st.by), s.serverNow())?.let { s.toast = it }
                    }
                    s.state = st
                    applyState(st)
                }
            }
        }
        LaunchedEffect(code) {
            var known = emptySet<String>()
            var lastRejoin = 0L
            PartyRepository.members(code).catch { }.collect { list ->
                val ids = list.map { it.uid }.toSet()
                if (known.isNotEmpty()) {
                    list.firstOrNull { it.uid !in known && it.uid != s.myUid }?.let { s.toast = "${it.name} se unió 🎉" }
                    s.members.firstOrNull { it.uid !in ids && it.uid != s.myUid }?.let { s.toast = "${it.name} salió" }
                }
                list.firstOrNull { it.uid == s.myUid }?.let { me ->
                    if (me.joinedAt > 0) { s.joinedAt = me.joinedAt; PartyActive.joinedAt = me.joinedAt }
                }
                // El servidor nos sacó (se cortó la señal un momento) pero seguimos aquí: volver a entrar
                val now = SystemClock.uptimeMillis()
                if (s.connected && s.myUid.isNotBlank() && s.myUid !in ids && s.code == code && now - lastRejoin > 5_000) {
                    lastRejoin = now
                    launch { runCatching { PartyRepository.join(code, profile.name, s.joinedAt) } }
                }
                known = ids; s.members = list
            }
        }
        LaunchedEffect(code) {
            PartyRepository.chat(code, s.serverNow() - 2_000).catch { }.collect { m ->
                if (s.chat.none { it.id == m.id }) {
                    s.chat.add(m); if (s.chat.size > 80) s.chat.removeAt(0)
                    if (!panelOpenNow.value && m.uid != s.myUid) {
                        s.unread++
                        s.bubbles.add(Bubble(m, SystemClock.uptimeMillis())); if (s.bubbles.size > 4) s.bubbles.removeAt(0)
                    }
                }
            }
        }
        LaunchedEffect(code) {
            PartyRepository.reactions(code, s.serverNow() - 2_000).catch { }.collect { r ->
                if (s.floating.none { it.id == r.id }) {
                    s.floating.add(Floating(r.id, r.emoji, r.name, kotlin.random.Random.nextFloat()))
                    if (s.floating.size > 16) s.floating.removeAt(0)
                }
            }
        }
        // Limpieza de mensajes flotantes, corrección de desfase y anfitrión perdido
        LaunchedEffect(code) {
            var hostMissingSince = 0L
            while (true) {
                delay(1_200)
                val now = SystemClock.uptimeMillis()
                s.bubbles.removeAll { now - it.shownAt > 7_000 }

                val st = s.state
                if (st != null && player.playbackState == Player.STATE_READY && now > suppressUntil) {
                    val dur = player.duration.takeIf { it > 0 } ?: 0L
                    val expected = PartyMath.expectedPosition(st, s.serverNow(), dur)
                    if (!s.synced || PartyMath.needsSeek(player.currentPosition, expected, 1_000L) || player.playWhenReady != st.playing) {
                        applyState(st)
                    }
                }

                val m = s.meta
                val hostHere = m != null && s.members.any { it.uid == m.hostId }
                if (m == null || hostHere || s.members.isEmpty() || !s.connected) {
                    hostMissingSince = 0L
                } else if (hostMissingSince == 0L) {
                    hostMissingSince = now
                } else if (now - hostMissingSince > 15_000) {
                    if (PartyMath.pickNextHost(s.members, m.hostId)?.uid == s.myUid) {
                        PartyRepository.claimHost(code, s.myUid, profile.name)
                    }
                    hostMissingSince = 0L
                }
            }
        }
        // Lo que esta persona toca en los controles se comparte con los demás
        DisposableEffect(actions, code) {
            actions.listener = {
                if (SystemClock.uptimeMillis() >= suppressUntil && s.synced) {
                    if (!s.canControl) {
                        s.toast = "👑 Solo ${s.meta?.hostName ?: "el anfitrión"} controla la reproducción"
                        s.state?.let { applyState(it, force = true) }
                    } else {
                        PartyRepository.pushState(code, player.playWhenReady, player.currentPosition, player.playbackParameters.speed)
                    }
                }
            }
            onDispose { actions.listener = null }
        }
        // Estado propio que ven los demás: cargando / en segundo plano
        DisposableEffect(player) {
            var wasBuffering = false
            val l = object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    val isBuf = state == Player.STATE_BUFFERING
                    if (wasBuffering && state == Player.STATE_READY && SystemClock.uptimeMillis() > suppressUntil) {
                        s.state?.let { st ->
                            val dur = player.duration.takeIf { it > 0 } ?: 0L
                            val expected = PartyMath.expectedPosition(st, s.serverNow(), dur)
                            if (PartyMath.needsSeek(player.currentPosition, expected, 1_200L)) {
                                applyState(st, force = false)
                            }
                        }
                    }
                    wasBuffering = isBuf
                    buffering = isBuf
                }
            }
            player.addListener(l)
            onDispose { player.removeListener(l) }
        }
        LaunchedEffect(code, buffering, inBackground) {
            if (buffering) delay(1_200)
            PartyRepository.setStatus(code, buffering, inBackground)
        }
    }

    // Minimizar la app: no se sale, solo avisa; al volver se resincroniza
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> inBackground = true
                Lifecycle.Event.ON_START -> {
                    inBackground = false
                    s.state?.let { applyState(it) }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // ---------------- Interfaz
    if (hidden) return
    val config = LocalConfiguration.current
    val compact = config.screenHeightDp < 480 // horizontal en teléfono

    if (code != null) {
        Column(
            Modifier.align(Alignment.TopCenter).safeDrawingPadding()
                .padding(top = if (controlsVisible) 66.dp else 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(PGlass)
                        .border(1.dp, if (s.connected) Accent.copy(alpha = .7f) else Danger, RoundedCornerShape(50))
                        .clickable { onPanelOpen(true) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (s.connected) "🎉" else "📡", fontSize = 14.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(code, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    Text(
                        if (s.connected) "  ·  ${s.members.size.coerceAtLeast(1)}" else "  ·  reconectando…",
                        color = if (s.connected) PSoft else Danger, fontSize = 13.sp,
                    )
                    if (s.connected) Icon(Icons.Filled.Groups, null, tint = PSoft, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    if (s.unread > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "💬 ${s.unread}", color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                // Reacción rápida sin abrir el panel
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(if (quickReact) Accent else PGlass)
                        .clickable { quickReact = !quickReact },
                    contentAlignment = Alignment.Center,
                ) { Text("😀", fontSize = 16.sp) }
            }
            AnimatedVisibility(visible = quickReact, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                Row(
                    Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).background(PGlassStrong).padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Reactions.forEach { e ->
                        Text(e, fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable {
                            PartyRepository.sendReaction(code, profile.name, e)
                        }.padding(5.dp))
                    }
                }
            }
        }
    }

    // Mensajes flotantes
    if (!hideBubbles && !panelOpen) {
        Column(
            Modifier.align(Alignment.BottomStart).safeDrawingPadding()
                .padding(start = 18.dp, bottom = if (controlsVisible) (if (compact) 118.dp else 130.dp) else 20.dp)
                .widthIn(max = if (compact) 300.dp else 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            s.bubbles.takeLast(if (compact) 3 else 4).forEach { b ->
                androidx.compose.runtime.key(b.msg.id) { ChatBubble(b.msg) { onPanelOpen(true) } }
            }
        }
    }

    // Reacciones que suben (la altura se adapta a horizontal / vertical)
    val rise = (config.screenHeightDp * 0.62f).dp
    Box(
        Modifier.align(Alignment.BottomEnd)
            .padding(end = if (panelOpen) (if (compact && code != null) widePanelWidth(config.screenWidthDp) + 10.dp else 360.dp) else 24.dp, bottom = if (compact) 60.dp else 90.dp)
            .width(140.dp).height(rise + 60.dp),
    ) {
        s.floating.forEach { f ->
            androidx.compose.runtime.key(f.id) {
                RisingEmoji(f, rise) { s.floating.remove(f) }
            }
        }
    }

    // Aviso corto
    AnimatedVisibility(
        visible = s.toast != null,
        enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding()
            .padding(top = (if (controlsVisible) 106.dp else 48.dp) + (if (quickReact) 46.dp else 0.dp)),
    ) {
        Text(
            s.toast.orEmpty(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(PGlassStrong).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }

    // Panel lateral
    AnimatedVisibility(
        visible = panelOpen,
        enter = slideInHorizontally { it } + fadeIn(),
        exit = slideOutHorizontally { it } + fadeOut(),
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        PartyPanel(
            s = s,
            args = args,
            name = profile.name,
            compact = compact,
            hideBubbles = hideBubbles,
            onHideBubbles = { hideBubbles = it; profile.hideBubbles = it },
            onClose = { onPanelOpen(false) },
            onCreate = ::create,
            onJoin = { join(it) },
            onLeave = ::leave,
            onCloseForAll = { confirmClose = true },
            onEditName = { askName = true },
            onToggleHostOnly = { on -> s.code?.let { PartyRepository.setControl(it, if (on) "host" else "all") } },
            onSend = { text -> s.code?.let { PartyRepository.sendChat(it, profile.name, text) } },
            onReact = { e -> s.code?.let { PartyRepository.sendReaction(it, profile.name, e) } },
            onShare = { c -> shareCode(context, c, args.title) },
            onCopy = { c -> copyCode(context, c); s.toast = "Código copiado" },
            onResync = {
                s.state?.let { st ->
                    val dur = player.duration.takeIf { it > 0 } ?: 0L
                    val expected = PartyMath.expectedPosition(st, s.serverNow(), dur)
                    applyState(st, force = true)
                    s.toast = "Sincronizado en ${PartyMath.formatClock(expected)}"
                }
            },
            onBringAll = {
                s.code?.let { c ->
                    PartyRepository.pushState(c, player.playWhenReady, player.currentPosition, player.playbackParameters.speed)
                    s.toast = "Todos van a tu punto: ${PartyMath.formatClock(player.currentPosition)}"
                }
            },
            onKick = { m -> s.code?.let { PartyRepository.kick(it, m.uid); s.toast = "Sacaste a ${m.name}" } },
            onMakeHost = { m -> s.code?.let { PartyRepository.transferHost(it, m) } },
        )
    }

    if (askName) {
        NameDialog(
            initial = profile.name,
            onDismiss = { askName = false; pendingAction = null },
            onSave = { n ->
                val changed = n.trim() != profile.name
                profile.name = n
                askName = false
                if (changed) s.code?.let { c -> scope.launch { runCatching { PartyRepository.join(c, profile.name, s.joinedAt) } } }
                pendingAction?.invoke(); pendingAction = null
            },
        )
    }

    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("¿Cerrar el party?") },
            text = { Text("Se termina para todos. Si solo querés irte, usá \"Salir\" y otro queda de anfitrión.") },
            confirmButton = { TextButton(onClick = { confirmClose = false; closeForAll() }) { Text("Cerrar para todos") } },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Cancelar") } },
        )
    }
}

/** Ancho del panel en horizontal: deja ver parte del video */
private fun widePanelWidth(screenWidthDp: Int): Dp = (screenWidthDp * 0.72f).coerceAtMost(600f).dp

@Composable
private fun ChatBubble(m: PartyMessage, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(PGlassStrong).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(m.name, color = colorFor(m.uid), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text(m.text, color = Color.White, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BoxScope.RisingEmoji(f: Floating, rise: Dp, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(f.id) {
        progress.animateTo(1f, tween(2800, easing = LinearEasing))
        onDone()
    }
    val p = progress.value
    Column(
        Modifier.align(Alignment.BottomStart)
            .offset(x = (f.x * 90).dp + (kotlin.math.sin(p * 9f + f.x * 6f) * 10f).dp, y = -(rise * p))
            .alpha(if (p < .75f) 1f else (1f - p) * 4f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(f.emoji, fontSize = 34.sp)
        Text(f.name, color = PSoft, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun PartyPanel(
    s: PartySession,
    args: PartyArgs,
    name: String,
    compact: Boolean,
    hideBubbles: Boolean,
    onHideBubbles: (Boolean) -> Unit,
    onClose: () -> Unit,
    onCreate: () -> Unit,
    onJoin: (String) -> Unit,
    onLeave: () -> Unit,
    onCloseForAll: () -> Unit,
    onEditName: () -> Unit,
    onToggleHostOnly: (Boolean) -> Unit,
    onSend: (String) -> Unit,
    onReact: (String) -> Unit,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onResync: () -> Unit,
    onBringAll: () -> Unit,
    onKick: (PartyMember) -> Unit,
    onMakeHost: (PartyMember) -> Unit,
) {
    val code = s.code
    // En horizontal: panel ancho de dos columnas (info | chat) para que todo quepa
    val screenW = LocalConfiguration.current.screenWidthDp
    val width = if (compact && code != null) widePanelWidth(screenW) else 350.dp
    Column(
        Modifier.fillMaxHeight().width(width).background(PGlassStrong)
            .safeDrawingPadding().imePadding().padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Groups, null, tint = Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Ver en grupo", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                Text(
                    if (name.isBlank()) "Elegí un nombre para que te reconozcan" else "Sos: $name  ·  cambiar",
                    color = PSoft, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onEditName),
                )
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
        }
        Spacer(Modifier.height(6.dp))

        if (code == null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                NotInPartyContent(s, args, onCreate, onJoin)
            }
            return@Column
        }

        if (compact) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    RoomInfo(s, code, true, hideBubbles, onHideBubbles, onToggleHostOnly, onShare, onCopy, onResync, onBringAll, onKick, onMakeHost)
                    LeaveButtons(s, onLeave, onCloseForAll)
                }
                Column(Modifier.weight(1.1f).fillMaxHeight()) {
                    ChatArea(s, onSend, onReact)
                }
            }
        } else {
            RoomInfo(s, code, false, hideBubbles, onHideBubbles, onToggleHostOnly, onShare, onCopy, onResync, onBringAll, onKick, onMakeHost)
            Column(Modifier.weight(1f)) { ChatArea(s, onSend, onReact) }
            LeaveButtons(s, onLeave, onCloseForAll)
        }
    }
}

@Composable
private fun NotInPartyContent(s: PartySession, args: PartyArgs, onCreate: () -> Unit, onJoin: (String) -> Unit) {
    Text(
        "Creá una sala y pasales el código. Todos ven «${args.title}» al mismo tiempo: si alguien pausa o adelanta, se mueve para todos. Hay chat y reacciones.",
        color = PSoft, fontSize = 13.sp,
    )
    Spacer(Modifier.height(14.dp))
    AccentButton(if (s.busy) "Creando…" else "Crear party", enabled = !s.busy, modifier = Modifier.fillMaxWidth(), onClick = onCreate)
    Spacer(Modifier.height(16.dp))
    Text("¿Ya tenés un código?", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    Spacer(Modifier.height(6.dp))
    var typed by remember { mutableStateOf(args.joinCode) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        PartyField(typed, { typed = it.take(8) }, "NX-4K7P", Modifier.weight(1f), caps = true, onDone = { onJoin(typed) })
        Spacer(Modifier.width(8.dp))
        AccentButton("Unirse", enabled = !s.busy && typed.isNotBlank()) { onJoin(typed) }
    }
    if (s.busy) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp)); Text("Conectando…", color = PSoft, fontSize = 13.sp)
    }
    s.error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
}

@Composable
private fun RoomInfo(
    s: PartySession,
    code: String,
    compact: Boolean,
    hideBubbles: Boolean,
    onHideBubbles: (Boolean) -> Unit,
    onToggleHostOnly: (Boolean) -> Unit,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onResync: () -> Unit,
    onBringAll: () -> Unit,
    onKick: (PartyMember) -> Unit,
    onMakeHost: (PartyMember) -> Unit,
) {
    // Código
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = .16f))
            .border(1.dp, Accent.copy(alpha = .6f), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Código", color = PSoft, fontSize = 11.sp)
            Text(code, color = Color.White, fontWeight = FontWeight.Black, fontSize = if (compact) 22.sp else 26.sp, letterSpacing = 2.sp)
        }
        SmallAction(Icons.Filled.ContentCopy, "Copiar") { onCopy(code) }
        Spacer(Modifier.width(6.dp))
        SmallAction(Icons.Filled.Share, "Invitar") { onShare(code) }
    }
    if (!s.connected) {
        Text("📡 Sin conexión, reconectando…", color = Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(8.dp))

    // Miembros
    Text("En la sala (${s.members.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        s.members.take(if (compact) 12 else 5).forEach { m ->
            MemberRow(
                m = m,
                isHost = m.uid == s.meta?.hostId,
                isMe = m.uid == s.myUid,
                canManage = s.isHost && m.uid != s.myUid,
                onKick = { onKick(m) },
                onMakeHost = { onMakeHost(m) },
            )
        }
        if (!compact && s.members.size > 5) Text("y ${s.members.size - 5} más", color = PSoft, fontSize = 12.sp)
    }

    // Controles
    if (s.isHost) {
        ToggleRow("Solo yo controlo", s.meta?.control == "host", onToggleHostOnly)
    } else if (s.meta?.control == "host") {
        Text("👑 Solo ${s.meta?.hostName ?: "el anfitrión"} controla la reproducción", color = PSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    ToggleRow("Ocultar mensajes sobre el video", hideBubbles, onHideBubbles)
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallAction(Icons.Filled.Sync, "Resincronizar", onClick = onResync)
        if (s.canControl) SmallAction(Icons.Filled.Groups, "Traer a todos aquí", onClick = onBringAll)
    }
}

@Composable
private fun MemberRow(m: PartyMember, isHost: Boolean, isMe: Boolean, canManage: Boolean, onKick: () -> Unit, onMakeHost: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(colorFor(m.uid)), contentAlignment = Alignment.Center) {
            Text(if (isHost) "👑" else m.name.take(1).uppercase(), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                m.name + (if (isMe) " (vos)" else ""), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                m.background -> "📱 minimizó la app"
                m.buffering -> "⏳ cargando…"
                else -> "● viendo"
            }
            Text(status, color = if (m.buffering || m.background) Color(0xFFFFD54F) else Color(0xFF81C784), fontSize = 11.sp)
        }
        if (canManage) {
            Text("👑", fontSize = 16.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onMakeHost).padding(6.dp))
            IconButton(onClick = onKick, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.PersonRemove, "Sacar", tint = Danger, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
        )
    }
}

@Composable
private fun ColumnScope.ChatArea(s: PartySession, onSend: (String) -> Unit, onReact: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Reactions.forEach { e ->
            Text(e, fontSize = 22.sp, modifier = Modifier.clip(CircleShape).clickable { onReact(e) }.padding(3.dp))
        }
    }
    val list = rememberLazyListState()
    LaunchedEffect(s.chat.size) { if (s.chat.isNotEmpty()) list.animateScrollToItem(s.chat.size - 1) }
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .04f)).padding(8.dp),
        state = list,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (s.chat.isEmpty()) item { Text("Todavía no hay mensajes. ¡Saludá! 👋", color = PSoft, fontSize = 13.sp) }
        items(s.chat, key = { it.id }) { m ->
            Column {
                Text(if (m.uid == s.myUid) "Vos" else m.name, color = colorFor(m.uid), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(m.text, color = Color.White, fontSize = 14.sp)
            }
        }
    }
    var msg by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        PartyField(msg, { msg = it.take(300) }, "Escribí algo…", Modifier.weight(1f), onDone = { onSend(msg); msg = "" })
        IconButton(onClick = { onSend(msg); msg = "" }, enabled = msg.isNotBlank()) {
            Icon(Icons.AutoMirrored.Filled.Send, "Enviar", tint = if (msg.isNotBlank()) Accent else PSoft)
        }
    }
}

@Composable
private fun LeaveButtons(s: PartySession, onLeave: () -> Unit, onCloseForAll: () -> Unit) {
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Salir del party", color = Danger, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onLeave).padding(8.dp),
        )
        if (s.isHost) Text(
            "Cerrar para todos", color = Danger.copy(alpha = .8f), fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onCloseForAll).padding(8.dp),
        )
    }
}

@Composable
private fun AccentButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(if (enabled) Accent else Accent.copy(alpha = .4f))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = OnAccent, fontWeight = FontWeight.ExtraBold) }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(PGlass).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PartyField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    caps: Boolean = false,
    onDone: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint, color = PSoft.copy(alpha = .6f)) },
        singleLine = true,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.Sentences,
            imeAction = if (caps) ImeAction.Done else ImeAction.Send,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }, onSend = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = Accent, unfocusedBorderColor = Color.White.copy(alpha = .3f), cursorColor = Accent,
        ),
    )
}

@Composable
fun NameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Cómo te llamás?") },
        text = {
            Column {
                Text("Así te verán los demás en el party.")
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(name, { name = it.take(24) }, singleLine = true, placeholder = { Text("Tu nombre") })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Listo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun copyCode(context: Context, code: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Código del party", code))
}

private fun shareCode(context: Context, code: String, title: String) {
    val text = "¡Veamos «$title» juntos en NexusFilm! 🍿\nAbrí la app → Unirse a un party → código: $code"
    val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
    context.startActivity(Intent.createChooser(send, "Invitar al party").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Diálogo de Inicio: escribir el código, revisar la sala y entrar al reproductor */
@Composable
fun JoinPartyDialog(onDismiss: () -> Unit, onJoined: (PartyMeta) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun go() {
        val c = PartyMath.normalizeCode(code)
        if (c == null) { error = "Código inválido (ej. NX-4K7P)"; return }
        scope.launch {
            busy = true; error = null
            runCatching {
                val m = PartyRepository.fetchMeta(c) ?: error("No existe ningún party con ese código")
                if (PartyMath.isExpired(m.createdAt, System.currentTimeMillis())) error("Ese party ya expiró")
                if (!PartyMath.isShareable(m.type, m.key, m.url)) error("Ese party no se puede abrir en esta app")
                m
            }.onSuccess(onJoined).onFailure { error = it.message ?: "No se pudo conectar" }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Groups, null) },
        title = { Text("Unirse a un party") },
        text = {
            Column {
                Text("Pedile el código a tu amigo y vean lo mismo al mismo tiempo, con chat y reacciones.")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(8); error = null },
                    singleLine = true,
                    placeholder = { Text("NX-4K7P") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                    isError = error != null,
                )
                if (busy) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp)); Text("Buscando la sala…")
                }
                error?.let { Text(it, color = Color(0xFFE53935), modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = ::go, enabled = !busy && code.isNotBlank()) { Text("Entrar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
