package com.osbin.butaca.data.party

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ChildEventListener
import com.osbin.butaca.BuildConfig
import com.osbin.butaca.data.ButacaApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/* =====================================================================
 *  Watch Party: ver lo mismo con otras personas, sincronizado.
 *  Compatible con enlaces directos de WordPress, Proveedores, Anime
 *  y enlaces directos extraídos automáticamente desde iframes.
 *
 *  Realtime Database:
 *   parties/{CODE}/meta       {hostId, hostName, createdAt, url, type, title, key, control, headersJson, subtitlesJson, mimeType, sourceUrl}
 *   parties/{CODE}/state      {playing, pos, at(server), speed, by}
 *   parties/{CODE}/members/{uid}  {name, joinedAt}
 *   parties/{CODE}/chat/{id}      {uid, name, text, at}
 *   parties/{CODE}/reactions/{id} {uid, name, emoji, at}
 * ===================================================================== */

/** Lo que el reproductor necesita saber para ofrecer / unirse a un party */
data class PartyArgs(
    val url: String,
    val type: String,
    val title: String,
    val key: String,
    val joinCode: String = "",
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<String> = emptyList(),
    val mimeType: String = "",
    val sourceUrl: String = "",
)

val LocalPartyArgs = staticCompositionLocalOf<PartyArgs?> { null }

data class PartyMeta(
    val code: String,
    val hostId: String,
    val hostName: String,
    val url: String,
    val type: String,
    val title: String,
    val key: String,
    val control: String, // "all" | "host"
    val createdAt: Long,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<String> = emptyList(),
    val mimeType: String = "",
    val sourceUrl: String = "",
)

data class PartyState(
    val playing: Boolean,
    val pos: Long,
    val at: Long,
    val speed: Float,
    val by: String,
)

data class PartyMember(
    val uid: String,
    val name: String,
    val joinedAt: Long,
    /** Está cargando el video (buffering) */
    val buffering: Boolean = false,
    /** Minimizó la app */
    val background: Boolean = false,
)
data class PartyMessage(val id: String, val uid: String, val name: String, val text: String, val at: Long)
data class PartyReaction(val id: String, val uid: String, val name: String, val emoji: String, val at: Long)

/** Matemática de sincronización (sin Firebase, se puede probar) */
object PartyMath {
    /** Umbral a partir del cual se corrige la posición de un invitado */
    const val DRIFT_MS = 850L
    const val ROOM_TTL_MS = 24 * 60 * 60 * 1000L
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // sin 0/O ni 1/I

    fun newCode(random: kotlin.random.Random = kotlin.random.Random.Default): String =
        "NX-" + (1..4).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** Acepta "nx4k7p", "NX 4K7P", "4k7p"… y devuelve "NX-4K7P" o null */
    fun normalizeCode(raw: String): String? {
        val clean = raw.uppercase().filter { it.isLetterOrDigit() }.removePrefix("NX")
        if (clean.length != 4 || clean.any { it !in ALPHABET }) return null
        return "NX-$clean"
    }

    /** Dónde debería ir el video ahora según el estado compartido */
    fun expectedPosition(state: PartyState, serverNow: Long, duration: Long = 0L): Long {
        val p = if (state.playing) state.pos + ((serverNow - state.at).coerceAtLeast(0L) * state.speed).toLong() else state.pos
        val clamped = p.coerceAtLeast(0L)
        return if (duration > 0) clamped.coerceAtMost(duration) else clamped
    }

    fun needsSeek(local: Long, expected: Long, threshold: Long = DRIFT_MS) = abs(local - expected) > threshold

    /** Compatible con enlaces directos nativos de WordPress, Proveedores, Anime y extraídos de iframes */
    fun isShareable(type: String, key: String, url: String = ""): Boolean {
        if (type != "direct") return false
        val validKey = key.isNotBlank() && !key.contains('/') && key.length <= 128
        val validUrl = url.isEmpty() || url.startsWith("http://", true) || url.startsWith("https://", true)
        return validKey && validUrl
    }

    /** Filtra cabeceras privadas (como cookies de sesión) antes de publicarlas en la sala */
    fun sanitizeShareableHeaders(headers: Map<String, String>): Map<String, String> {
        if (headers.isEmpty()) return emptyMap()
        return headers.filterKeys { k ->
            !k.equals("Cookie", ignoreCase = true) && !k.equals("Authorization", ignoreCase = true)
        }
    }

    fun isExpired(createdAt: Long, now: Long) = createdAt > 0 && now - createdAt > ROOM_TTL_MS

    /** Quién queda de anfitrión cuando el actual se va: el que lleva más tiempo en la sala */
    fun pickNextHost(members: List<PartyMember>, leavingUid: String): PartyMember? =
        members.filter { it.uid != leavingUid }.minByOrNull { it.joinedAt }

    fun formatClock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /**
     * Texto corto para avisar qué hizo otra persona ("⏸ Ana pausó").
     * prev = estado anterior, now = nuevo; serverNow para calcular dónde iba.
     */
    fun describeChange(prev: PartyState?, now: PartyState, who: String, serverNow: Long): String? {
        if (prev == null) return null
        if (prev.playing != now.playing) {
            return if (now.playing) "▶ $who reanudó" else "⏸ $who pausó en ${formatClock(now.pos)}"
        }
        if (prev.speed != now.speed) return "⚡ $who puso velocidad ${String.format(java.util.Locale.US, "%.2f", now.speed).trimEnd('0').trimEnd('.')}x"
        val wasAt = expectedPosition(prev, now.at.takeIf { it > 0 } ?: serverNow)
        val jump = now.pos - wasAt
        if (abs(jump) > 4_000) {
            return (if (jump > 0) "⏩ " else "⏪ ") + "$who saltó a ${formatClock(now.pos)}"
        }
        return null
    }
}

/** Nombre que ven los demás en el party */
class PartyProfile(context: Context) {
    private val prefs = context.getSharedPreferences("party_profile", Context.MODE_PRIVATE)
    var name: String
        get() = prefs.getString("name", "").orEmpty()
        set(v) { prefs.edit().putString("name", v.trim().take(24)).apply() }
    /** Ocultar los mensajes del chat que flotan sobre el video */
    var hideBubbles: Boolean
        get() = prefs.getBoolean("hide_bubbles", false)
        set(v) { prefs.edit().putBoolean("hide_bubbles", v).apply() }
}

class PartyException(message: String) : Exception(message)

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { t ->
        if (t.isSuccessful) cont.resume(t.result)
        else cont.resumeWithException(t.exception ?: PartyException("Error de Firebase"))
    }
}

object PartyRepository {

    private val db: FirebaseDatabase by lazy {
        val url = BuildConfig.PARTY_DB_URL
        if (url.isNotBlank()) FirebaseDatabase.getInstance(url) else FirebaseDatabase.getInstance()
    }
    private fun room(code: String): DatabaseReference = db.getReference("parties").child(code)

    /** Sesión anónima: cada teléfono tiene su uid, sin cuentas ni contraseñas */
    suspend fun ensureUser(): String {
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { return it.uid }
        val res = try {
            auth.signInAnonymously().awaitTask()
        } catch (e: Exception) {
            throw PartyException("No se pudo iniciar sesión anónima. Activá \"Anónimo\" en Firebase Authentication.")
        }
        return res.user?.uid ?: throw PartyException("Firebase no devolvió usuario")
    }

    suspend fun create(args: PartyArgs, hostName: String, startPos: Long, playing: Boolean): PartyMeta {
        if (!PartyMath.isShareable(args.type, args.key, args.url)) throw PartyException("Este video no se puede compartir en un party")
        val uid = ensureUser()
        // Busca un código libre (choque muy improbable)
        var code = PartyMath.newCode()
        for (i in 0 until 5) {
            if (!room(code).child("meta").get().awaitTask().exists()) break
            code = PartyMath.newCode()
        }
        val safeHeaders = PartyMath.sanitizeShareableHeaders(args.headers)
        val headersJson = if (safeHeaders.isNotEmpty()) {
            ButacaApi.json.encodeToString(MapSerializer(String.serializer(), String.serializer()), safeHeaders)
        } else ""
        val subtitlesJson = if (args.subtitles.isNotEmpty()) {
            ButacaApi.json.encodeToString(ListSerializer(String.serializer()), args.subtitles)
        } else ""

        val meta = buildMap<String, Any> {
            put("hostId", uid)
            put("hostName", hostName)
            put("createdAt", ServerValue.TIMESTAMP)
            put("url", args.url)
            put("type", args.type)
            put("title", args.title)
            put("key", args.key)
            put("control", "all")
            if (headersJson.isNotBlank()) put("headersJson", headersJson)
            if (subtitlesJson.isNotBlank()) put("subtitlesJson", subtitlesJson)
            if (args.mimeType.isNotBlank()) put("mimeType", args.mimeType)
            if (args.sourceUrl.isNotBlank()) put("sourceUrl", args.sourceUrl)
        }
        room(code).child("meta").setValue(meta).awaitTask()
        join(code, hostName)
        pushState(code, playing, startPos, 1f)
        return PartyMeta(
            code = code,
            hostId = uid,
            hostName = hostName,
            url = args.url,
            type = args.type,
            title = args.title,
            key = args.key,
            control = "all",
            createdAt = System.currentTimeMillis(),
            headers = safeHeaders,
            subtitles = args.subtitles,
            mimeType = args.mimeType,
            sourceUrl = args.sourceUrl,
        )
    }

    suspend fun fetchMeta(code: String): PartyMeta? {
        ensureUser()
        val snap = room(code).child("meta").get().awaitTask()
        return snap.toMeta(code)
    }

    /** Entra (o vuelve a entrar tras perder conexión, conservando su lugar en la fila) */
    suspend fun join(code: String, name: String, joinedAt: Long = 0L) {
        val uid = ensureUser()
        val me = room(code).child("members").child(uid)
        me.onDisconnect().removeValue().awaitTask()
        me.setValue(
            mapOf(
                "name" to name,
                "joinedAt" to (if (joinedAt > 0) joinedAt else ServerValue.TIMESTAMP),
                "status" to mapOf("buf" to false, "bg" to false),
            )
        ).awaitTask()
    }

    fun setStatus(code: String, buffering: Boolean, background: Boolean) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        room(code).child("members").child(uid).child("status").setValue(mapOf("buf" to buffering, "bg" to background))
    }

    /** El anfitrión se va pero la sala sigue: pasa la corona al siguiente */
    fun transferHost(code: String, to: PartyMember): Task<Void> =
        room(code).child("meta").updateChildren(mapOf("hostId" to to.uid, "hostName" to to.name))

    /** Si el anfitrión desapareció (se le murió la app), el más antiguo toma el control */
    fun claimHost(code: String, uid: String, name: String): Task<Void> =
        room(code).child("meta").updateChildren(mapOf("hostId" to uid, "hostName" to name))

    fun kick(code: String, uid: String) {
        room(code).child("kicked").child(uid).setValue(true)
        room(code).child("members").child(uid).removeValue()
    }

    fun kicked(code: String, uid: String): Flow<Boolean> =
        valueFlow(room(code).child("kicked").child(uid)) { it.getValue(Boolean::class.java) == true }

    /** true cuando hay conexión con Firebase */
    fun connected(): Flow<Boolean> =
        valueFlow(db.getReference(".info/connected")) { it.getValue(Boolean::class.java) == true }

    /** Cierra la sala para todos (solo el anfitrión) */
    suspend fun close(code: String) {
        runCatching { room(code).removeValue().awaitTask() }
    }

    /**
     * Sale del party. Si es el anfitrión y queda gente, la corona pasa al siguiente;
     * si era el último, la sala se borra.
     */
    suspend fun leave(code: String, isHost: Boolean, members: List<PartyMember> = emptyList()) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        runCatching {
            val next = PartyMath.pickNextHost(members, uid)
            if (isHost && next == null) {
                room(code).removeValue().awaitTask()
                return@runCatching
            }
            if (isHost && next != null) transferHost(code, next).awaitTask()
            val me = room(code).child("members").child(uid)
            me.onDisconnect().cancel()
            me.removeValue().awaitTask()
        }
    }

    fun pushState(code: String, playing: Boolean, pos: Long, speed: Float): Task<Void> {
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        return room(code).child("state").setValue(
            mapOf("playing" to playing, "pos" to pos.coerceAtLeast(0L), "at" to ServerValue.TIMESTAMP, "speed" to speed.toDouble(), "by" to uid)
        )
    }

    fun setControl(code: String, control: String) {
        room(code).child("meta").child("control").setValue(control)
    }

    fun sendChat(code: String, name: String, text: String) {
        val t = text.trim().take(300)
        if (t.isEmpty()) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        room(code).child("chat").push().setValue(mapOf("uid" to uid, "name" to name, "text" to t, "at" to ServerValue.TIMESTAMP))
    }

    fun sendReaction(code: String, name: String, emoji: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        room(code).child("reactions").push().setValue(mapOf("uid" to uid, "name" to name, "emoji" to emoji, "at" to ServerValue.TIMESTAMP))
    }

    // ------------------------------------------------------------- Flujos en vivo

    fun serverOffset(): Flow<Long> = valueFlow(db.getReference(".info/serverTimeOffset")) {
        (it.value as? Number)?.toLong() ?: 0L
    }

    fun meta(code: String): Flow<PartyMeta?> = valueFlow(room(code).child("meta")) { it.toMeta(code) }

    fun state(code: String): Flow<PartyState?> = valueFlow(room(code).child("state")) { s ->
        if (!s.exists()) null else PartyState(
            playing = s.child("playing").getValue(Boolean::class.java) ?: false,
            pos = s.child("pos").num(),
            at = s.child("at").num(),
            speed = (s.child("speed").value as? Number)?.toFloat() ?: 1f,
            by = s.child("by").str(),
        )
    }

    fun members(code: String): Flow<List<PartyMember>> = valueFlow(room(code).child("members")) { s ->
        s.children.map {
            PartyMember(
                uid = it.key.orEmpty(),
                name = it.child("name").str().ifBlank { "Invitado" },
                joinedAt = it.child("joinedAt").num(),
                buffering = it.child("status/buf").getValue(Boolean::class.java) == true,
                background = it.child("status/bg").getValue(Boolean::class.java) == true,
            )
        }
            .sortedBy { it.joinedAt }
    }

    /** Solo mensajes nuevos desde que entrás (los viejos no se repiten) */
    fun chat(code: String, since: Long): Flow<PartyMessage> = childAdded(room(code).child("chat").orderByChild("at").startAt(since.toDouble())) { s ->
        PartyMessage(s.key.orEmpty(), s.child("uid").str(), s.child("name").str(), s.child("text").str(), s.child("at").num())
    }

    fun reactions(code: String, since: Long): Flow<PartyReaction> = childAdded(room(code).child("reactions").orderByChild("at").startAt(since.toDouble())) { s ->
        PartyReaction(s.key.orEmpty(), s.child("uid").str(), s.child("name").str(), s.child("emoji").str(), s.child("at").num())
    }

    // ------------------------------------------------------------- utilidades

    private fun DataSnapshot.toMeta(code: String): PartyMeta? {
        if (!exists()) return null
        val headersJson = child("headersJson").str()
        val headers = if (headersJson.isNotBlank()) {
            runCatching {
                ButacaApi.json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), headersJson)
            }.getOrDefault(emptyMap())
        } else emptyMap()
        val subtitlesJson = child("subtitlesJson").str()
        val subtitles = if (subtitlesJson.isNotBlank()) {
            runCatching {
                ButacaApi.json.decodeFromString(ListSerializer(String.serializer()), subtitlesJson)
            }.getOrDefault(emptyList())
        } else emptyList()

        return PartyMeta(
            code = code,
            hostId = child("hostId").str(),
            hostName = child("hostName").str(),
            url = child("url").str(),
            type = child("type").str(),
            title = child("title").str(),
            key = child("key").str(),
            control = child("control").str().ifBlank { "all" },
            createdAt = child("createdAt").num(),
            headers = headers,
            subtitles = subtitles,
            mimeType = child("mimeType").str(),
            sourceUrl = child("sourceUrl").str(),
        )
    }

    private fun DataSnapshot.str(): String = value?.toString().orEmpty()
    private fun DataSnapshot.num(): Long = (value as? Number)?.toLong() ?: 0L

    private fun <T> valueFlow(ref: com.google.firebase.database.Query, map: (DataSnapshot) -> T): Flow<T> = callbackFlow {
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { trySend(map(snapshot)) }
            override fun onCancelled(error: DatabaseError) { close(PartyException(error.message)) }
        }
        ref.addValueEventListener(l)
        awaitClose { ref.removeEventListener(l) }
    }

    private fun <T> childAdded(ref: com.google.firebase.database.Query, map: (DataSnapshot) -> T): Flow<T> = callbackFlow {
        val l = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) { trySend(map(snapshot)) }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) { close(PartyException(error.message)) }
        }
        ref.addChildEventListener(l)
        awaitClose { ref.removeEventListener(l) }
    }
}
