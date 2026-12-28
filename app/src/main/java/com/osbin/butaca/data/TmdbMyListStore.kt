package com.osbin.butaca.data

import com.osbin.butaca.data.linking.StrictTitleMatcher
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.components.TmdbCatalogCard
import com.osbin.butaca.ui.components.TmdbContentRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class TmdbMyListEntry(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val releaseYear: Int? = null,
    val rating: Double = 0.0,
    val overview: String = "",
    val addedAtMs: Long = 0L,
    val migratedFromWpId: Int? = null,
) {
    val stableKey: String get() = "${mediaType.name}_$tmdbId"

    fun toCatalogCard(): TmdbCatalogCard = TmdbCatalogCard(
        tmdbId = tmdbId,
        mediaType = mediaType,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = releaseYear,
        rating = rating,
        overview = overview,
        badgeLabel = if (mediaType == TmdbMediaType.TV) "Serie" else "Película",
    )

    fun toContentRef(): TmdbContentRef = TmdbContentRef(
        tmdbId = tmdbId,
        mediaType = mediaType,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = releaseYear,
        rating = rating,
        overview = overview,
    )
}

/**
 * Almacenamiento local persistente de "Mi lista" basado en TMDB ID + mediaType.
 * - Funciona completamente sin conexión a internet y es independiente de los proveedores activos.
 * - Previene duplicados por clave `${mediaType.name}_$tmdbId`.
 * - Incluye migración segura (no destructiva) desde favoritos antiguos de WordPress.
 */
class TmdbMyListStore(
    private val backingFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class DiskPayload(
        val version: Int = 1,
        val legacyMigrated: Boolean = false,
        val entries: List<TmdbMyListEntry> = emptyList(),
    )

    private val map = ConcurrentHashMap<String, TmdbMyListEntry>()
    private var legacyMigrated: Boolean = false

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val _entries = MutableStateFlow<List<TmdbMyListEntry>>(emptyList())
    val entries: StateFlow<List<TmdbMyListEntry>> = _entries.asStateFlow()

    init {
        loadFromDisk()
        emitSorted()
    }

    fun key(mediaType: TmdbMediaType, tmdbId: Int): String = "${mediaType.name}_$tmdbId"

    fun contains(mediaType: TmdbMediaType, tmdbId: Int): Boolean =
        map.containsKey(key(mediaType, tmdbId))

    fun add(entry: TmdbMyListEntry): Boolean {
        if (entry.tmdbId <= 0) return false
        if (entry.mediaType != TmdbMediaType.MOVIE && entry.mediaType != TmdbMediaType.TV) return false
        val k = key(entry.mediaType, entry.tmdbId)
        if (map.containsKey(k)) return false
        val stamped = entry.copy(
            addedAtMs = if (entry.addedAtMs > 0L) entry.addedAtMs else clockMs(),
        )
        map[k] = stamped
        saveToDisk()
        emitSorted()
        return true
    }

    fun remove(mediaType: TmdbMediaType, tmdbId: Int): Boolean {
        val removed = map.remove(key(mediaType, tmdbId)) != null
        if (removed) {
            saveToDisk()
            emitSorted()
        }
        return removed
    }

    /** Devuelve true si quedó guardado, false si se quitó. */
    fun toggle(entry: TmdbMyListEntry): Boolean {
        return if (contains(entry.mediaType, entry.tmdbId)) {
            remove(entry.mediaType, entry.tmdbId)
            false
        } else {
            add(entry)
            true
        }
    }

    fun clear() {
        map.clear()
        legacyMigrated = false
        backingFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        emitSorted()
    }

    /**
     * Migra favoritos antiguos de WordPress hacia TMDB de forma segura:
     * - Nunca asume que wpId == tmdbId.
     * - Usa tmdbId explícito si existe, o coincidencia estricta por título/año/tipo.
     * - Conserva los registros originales en FavoritesStore sin borrarlos.
     */
    suspend fun migrateLegacyFavorites(
        legacyItems: List<ItemSummary>,
        tmdb: TmdbRepository,
    ): Int {
        if (legacyMigrated || legacyItems.isEmpty()) return 0
        var migratedCount = 0

        for (item in legacyItems) {
            val isSeries = item.type.trim().lowercase() in setOf("serie", "series", "tv")
            val mediaType = if (isSeries) TmdbMediaType.TV else TmdbMediaType.MOVIE
            val explicitTmdbId = item.tmdbId?.takeIf { it > 0 }

            if (explicitTmdbId != null) {
                if (!contains(mediaType, explicitTmdbId)) {
                    val added = add(
                        TmdbMyListEntry(
                            tmdbId = explicitTmdbId,
                            mediaType = mediaType,
                            title = item.title,
                            posterUrl = item.poster.takeIf { it.isNotBlank() },
                            backdropUrl = item.backdrop.takeIf { it.isNotBlank() },
                            releaseYear = item.year.takeIf { it > 0 },
                            rating = item.rating,
                            migratedFromWpId = item.id,
                        )
                    )
                    if (added) migratedCount++
                }
                continue
            }

            val cleanTitle = item.title.trim()
            if (cleanTitle.isBlank()) continue
            val year = item.year.takeIf { it > 0 }

            if (!isSeries) {
                val res = tmdb.searchMovies(cleanTitle, page = 1, year = year).getOrNull() ?: continue
                val candidates = res.items.map {
                    StrictTitleMatcher.Candidate(
                        id = it.tmdbId.toString(),
                        title = it.title,
                        isSeries = false,
                        year = it.year,
                        tmdbId = it.tmdbId,
                    )
                }
                val (best, _) = StrictTitleMatcher.selectBest(
                    tmdbId = null,
                    title = cleanTitle,
                    isSeries = false,
                    releaseYear = year,
                    candidates = candidates,
                )
                val matched = best?.id?.toIntOrNull()?.let { id -> res.items.firstOrNull { it.tmdbId == id } } ?: continue
                if (!contains(TmdbMediaType.MOVIE, matched.tmdbId)) {
                    val added = add(
                        TmdbMyListEntry(
                            tmdbId = matched.tmdbId,
                            mediaType = TmdbMediaType.MOVIE,
                            title = matched.title,
                            posterUrl = matched.posterUrl ?: item.poster.takeIf { it.isNotBlank() },
                            backdropUrl = matched.backdropUrl ?: item.backdrop.takeIf { it.isNotBlank() },
                            releaseYear = matched.year ?: year,
                            rating = matched.rating,
                            overview = matched.overview,
                            migratedFromWpId = item.id,
                        )
                    )
                    if (added) migratedCount++
                }
            } else {
                val res = tmdb.searchTv(cleanTitle, page = 1, year = year).getOrNull() ?: continue
                val candidates = res.items.map {
                    StrictTitleMatcher.Candidate(
                        id = it.tmdbId.toString(),
                        title = it.title,
                        isSeries = true,
                        year = it.year,
                        tmdbId = it.tmdbId,
                    )
                }
                val (best, _) = StrictTitleMatcher.selectBest(
                    tmdbId = null,
                    title = cleanTitle,
                    isSeries = true,
                    releaseYear = year,
                    candidates = candidates,
                )
                val matched = best?.id?.toIntOrNull()?.let { id -> res.items.firstOrNull { it.tmdbId == id } } ?: continue
                if (!contains(TmdbMediaType.TV, matched.tmdbId)) {
                    val added = add(
                        TmdbMyListEntry(
                            tmdbId = matched.tmdbId,
                            mediaType = TmdbMediaType.TV,
                            title = matched.title,
                            posterUrl = matched.posterUrl ?: item.poster.takeIf { it.isNotBlank() },
                            backdropUrl = matched.backdropUrl ?: item.backdrop.takeIf { it.isNotBlank() },
                            releaseYear = matched.year ?: year,
                            rating = matched.rating,
                            overview = matched.overview,
                            migratedFromWpId = item.id,
                        )
                    )
                    if (added) migratedCount++
                }
            }
        }

        legacyMigrated = true
        saveToDisk()
        return migratedCount
    }

    private fun emitSorted() {
        _entries.value = map.values.sortedByDescending { it.addedAtMs }
    }

    private fun loadFromDisk() {
        val file = backingFile ?: return
        if (!file.exists()) return
        runCatching {
            val payload = json.decodeFromString<DiskPayload>(file.readText())
            if (payload.version == 1) {
                legacyMigrated = payload.legacyMigrated
                payload.entries.forEach { e ->
                    if (e.tmdbId > 0) map[key(e.mediaType, e.tmdbId)] = e
                }
            }
        }
    }

    private fun saveToDisk() {
        val file = backingFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val content = json.encodeToString(
                DiskPayload(
                    version = 1,
                    legacyMigrated = legacyMigrated,
                    entries = map.values.sortedByDescending { it.addedAtMs },
                )
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    file.writeText(content)
                    tmp.delete()
                }
            }
        }
    }
}
