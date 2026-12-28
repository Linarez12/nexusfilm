package com.osbin.butaca.data

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Progreso de un capítulo o película */
@Serializable
data class WatchEntry(
    val pos: Long = 0,        // milisegundos vistos
    val dur: Long = 0,        // duración total (0 si no se conoce, p. ej. reproductor web)
    val watched: Boolean = false,
    val at: Long = 0,         // última vez que se tocó
) {
    val fraction: Float get() = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val inProgress: Boolean get() = !watched && dur > 0 && pos > 15_000
    val remainingMin: Int get() = if (dur > 0) ((dur - pos) / 60_000).toInt().coerceAtLeast(1) else 0
}

/** Claves: película = "123", capítulo = "123:1:5" (id del título : temporada : episodio) */
object WatchKeys {
    fun movie(id: Int) = "$id"
    fun episode(id: Int, season: Int, episode: Int) = "$id:$season:$episode"
}

/** Clave del capítulo que se está reproduciendo (la pone PlayerScreen, la lee el reproductor) */
val LocalWatchKey = staticCompositionLocalOf { "" }
val LocalContinueMeta = staticCompositionLocalOf<ContinueWatchingMeta?> { null }
val LocalResumePosMs = staticCompositionLocalOf { 0L }

private val Context.watchStore by preferencesDataStore(name = "butaca_watch")

class WatchStore(private val context: Context) {
    private val key = stringPreferencesKey("progress")
    private val serializer = MapSerializer(String.serializer(), WatchEntry.serializer())

    private fun decode(raw: String?): Map<String, WatchEntry> =
        raw?.let { runCatching { ButacaApi.json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyMap()

    val all: Flow<Map<String, WatchEntry>> = context.watchStore.data.map { decode(it[key]) }

    suspend fun get(k: String): WatchEntry? = all.first()[k]

    private suspend fun update(block: (MutableMap<String, WatchEntry>) -> Unit) {
        context.watchStore.edit { prefs ->
            val map = decode(prefs[key]).toMutableMap()
            block(map)
            // No guardar para siempre: solo los 3000 más recientes
            val trimmed = if (map.size > 3000) map.entries.sortedByDescending { it.value.at }.take(3000).associate { it.key to it.value } else map
            prefs[key] = ButacaApi.json.encodeToString(serializer, trimmed)
        }
    }

    /** El reproductor reporta por dónde va. Se marca visto al 90% o si faltan menos de 2 min (créditos). */
    suspend fun report(k: String, pos: Long, dur: Long) {
        if (k.isBlank() || pos <= 0) return
        update { map ->
            val old = map[k]
            val done = dur > 0 && (pos >= dur * 0.9 || dur - pos < 120_000)
            // Volver a ver algo que ya estaba visto no lo desmarca
            map[k] = WatchEntry(pos = pos, dur = dur, watched = done || old?.watched == true, at = System.currentTimeMillis())
        }
    }

    suspend fun setWatched(k: String, watched: Boolean) = update { map ->
        val old = map[k]
        map[k] = (old ?: WatchEntry()).copy(watched = watched, pos = if (watched) old?.dur ?: 0 else 0, at = System.currentTimeMillis())
    }

    suspend fun setManyWatched(keys: Collection<String>, watched: Boolean) = update { map ->
        val now = System.currentTimeMillis()
        keys.forEach { k ->
            val old = map[k]
            map[k] = (old ?: WatchEntry()).copy(watched = watched, pos = if (watched) old?.dur ?: 0 else 0, at = now)
        }
    }
}
