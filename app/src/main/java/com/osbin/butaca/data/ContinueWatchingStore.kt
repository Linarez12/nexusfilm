package com.osbin.butaca.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.continueStore by preferencesDataStore(name = "butaca_continue_watching")

/**
 * Registro enriquecido de "Seguir viendo" (importado y adaptado de Nexus):
 * guarda título, póster, episodio/temporada, servidor directo y milisegundos vistos
 * tanto para contenido de WordPress como de Proveedores y Anime.
 */
@Serializable
data class ContinueWatchingEntry(
    val slug: String,            // "wp:123" | "prov:<providerId>:<url>" | "anime:<url>"
    val sourceKind: String = "wp", // "wp" | "provider" | "anime"
    val wpId: Int = 0,
    val providerId: String = "",
    val contentUrl: String = "",
    val title: String,
    val poster: String = "",
    val type: String = "pelicula", // "pelicula" | "serie" | "anime"
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val serverName: String = "",
    val serverLink: String = "",
    val serverType: String = "embed",
    val headers: Map<String, String> = emptyMap(),
    val watchKey: String = "",
    val lastUpdated: Long = 0L,
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val isSeriesLike: Boolean
        get() = season != null || episode != null || type.equals("serie", true) || type.equals("anime", true)

    fun subtitleLabel(): String {
        return if (isSeriesLike) {
            val s = season ?: 1
            val e = episode ?: 1
            val epTxt = episodeTitle?.takeIf { it.isNotBlank() } ?: "Episodio"
            "T$s E$e • $epTxt"
        } else {
            val minLeft = if (durationMs > lastPositionMs && durationMs > 0) {
                ((durationMs - lastPositionMs) / 60_000L).toInt().coerceAtLeast(1)
            } else 0
            if (minLeft > 0) "Película • quedan $minLeft min" else "Película"
        }
    }
}

data class ContinueWatchingMeta(
    val slug: String,
    val sourceKind: String = "wp",
    val wpId: Int = 0,
    val providerId: String = "",
    val contentUrl: String = "",
    val title: String,
    val poster: String = "",
    val type: String = "pelicula",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val serverName: String = "",
    val serverLink: String = "",
    val serverType: String = "embed",
    val headers: Map<String, String> = emptyMap(),
    val watchKey: String = "",
)

class ContinueWatchingStore(private val context: Context) {
    private val key = stringPreferencesKey("items")
    private val serializer = ListSerializer(ContinueWatchingEntry.serializer())

    private fun decode(raw: String?): List<ContinueWatchingEntry> =
        raw?.let { runCatching { ButacaApi.json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    val entries: Flow<List<ContinueWatchingEntry>> = context.continueStore.data.map { prefs ->
        decode(prefs[key]).sortedByDescending { it.lastUpdated }
    }

    suspend fun get(slug: String): ContinueWatchingEntry? = entries.first().find { it.slug == slug }

    suspend fun upsert(entry: ContinueWatchingEntry) {
        if (entry.slug.isBlank() || entry.title.isBlank()) return
        context.continueStore.edit { prefs ->
            val current = decode(prefs[key]).filterNot { it.slug == entry.slug }.toMutableList()
            current.add(0, entry.copy(lastUpdated = if (entry.lastUpdated > 0L) entry.lastUpdated else System.currentTimeMillis()))
            prefs[key] = ButacaApi.json.encodeToString(serializer, current.take(50))
        }
    }

    suspend fun saveFromMeta(meta: ContinueWatchingMeta, pos: Long, dur: Long) {
        if (meta.slug.isBlank()) return
        context.continueStore.edit { prefs ->
            val list = decode(prefs[key]).toMutableList()
            val prev = list.find { it.slug == meta.slug }
            val updated = ContinueWatchingEntry(
                slug = meta.slug,
                sourceKind = meta.sourceKind,
                wpId = meta.wpId,
                providerId = meta.providerId,
                contentUrl = meta.contentUrl,
                title = meta.title,
                poster = meta.poster.ifBlank { prev?.poster.orEmpty() },
                type = meta.type,
                season = meta.season ?: prev?.season,
                episode = meta.episode ?: prev?.episode,
                episodeTitle = meta.episodeTitle ?: prev?.episodeTitle,
                lastPositionMs = if (pos > 0L) pos else prev?.lastPositionMs ?: 0L,
                durationMs = if (dur > 0L) dur else prev?.durationMs ?: 0L,
                serverName = meta.serverName.ifBlank { prev?.serverName.orEmpty() },
                serverLink = meta.serverLink.ifBlank { prev?.serverLink.orEmpty() },
                serverType = meta.serverType.ifBlank { prev?.serverType ?: "embed" },
                headers = meta.headers.ifEmpty { prev?.headers ?: emptyMap() },
                watchKey = meta.watchKey.ifBlank { prev?.watchKey.orEmpty() },
                lastUpdated = System.currentTimeMillis(),
            )
            list.removeAll { it.slug == meta.slug }
            list.add(0, updated)
            prefs[key] = ButacaApi.json.encodeToString(serializer, list.take(50))
        }
    }

    suspend fun remove(slug: String) {
        context.continueStore.edit { prefs ->
            val kept = decode(prefs[key]).filterNot { it.slug == slug }
            prefs[key] = ButacaApi.json.encodeToString(serializer, kept)
        }
    }

    suspend fun retainOnlyWordPress(existingIds: Set<Int>, checkedIds: Set<Int>) {
        context.continueStore.edit { prefs ->
            val list = decode(prefs[key])
            val kept = list.filter { entry ->
                entry.sourceKind != "wp" || entry.wpId <= 0 || entry.wpId !in checkedIds || entry.wpId in existingIds
            }
            if (kept.size != list.size) {
                prefs[key] = ButacaApi.json.encodeToString(serializer, kept)
            }
        }
    }

    suspend fun clear() {
        context.continueStore.edit { it.remove(key) }
    }
}
