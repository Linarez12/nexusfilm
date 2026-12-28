package com.osbin.butaca.data.availability

import com.osbin.butaca.data.linking.TitleNormalizer
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.tmdb.TmdbMediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Índice persistente de disponibilidad real por TMDB ID.
 * Permite consultar qué películas y series tienen al menos una fuente utilizable
 * en proveedores activos sin consultar a todos los proveedores al abrir la app.
 */
class AvailabilityIndexStore(
    private val backingFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class DiskPayload(
        val version: Int = 1,
        val lastSyncMs: Long = 0L,
        val records: Map<String, AvailabilityRecord> = emptyMap(),
        val pending: Map<String, PendingProviderTitle> = emptyMap(),
        val processedKeys: Map<String, Long> = emptyMap(),
    )

    private val records = ConcurrentHashMap<String, AvailabilityRecord>()
    private val pending = ConcurrentHashMap<String, PendingProviderTitle>()
    private val processedKeys = ConcurrentHashMap<String, Long>()
    private var lastSyncMs: Long = 0L
    private var syncPhase: SyncPhase = SyncPhase.IDLE
    private var lastError: String? = null

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val _snapshot = MutableStateFlow(AvailabilitySnapshot())
    val snapshot: StateFlow<AvailabilitySnapshot> = _snapshot.asStateFlow()

    init {
        loadFromDisk()
        emitSnapshot()
    }

    fun key(mediaType: TmdbMediaType, tmdbId: Int): String = "${mediaType.name}_$tmdbId"

    fun setSyncState(phase: SyncPhase, error: String? = null, syncTimeMs: Long? = null) {
        syncPhase = phase
        lastError = error
        if (syncTimeMs != null) {
            lastSyncMs = syncTimeMs
            saveToDisk()
        }
        emitSnapshot()
    }

    fun isRecentlyProcessed(processedKey: String, ttlMs: Long): Boolean {
        val ts = processedKeys[processedKey] ?: return false
        return (clockMs() - ts) < ttlMs
    }

    fun markProcessed(processedKey: String) {
        processedKeys[processedKey] = clockMs()
    }

    fun addPending(item: PendingProviderTitle) {
        val k = "${item.providerId}:${item.providerUrl}"
        pending[k] = item
        saveToDisk()
        emitSnapshot()
    }

    fun removePending(providerId: String, providerUrl: String) {
        if (pending.remove("$providerId:$providerUrl") != null) {
            saveToDisk()
            emitSnapshot()
        }
    }

    fun pendingTitles(): List<PendingProviderTitle> = pending.values.toList()

    /**
     * Registra o actualiza la disponibilidad comprobada de un título TMDB a partir
     * de las fuentes reales devueltas por los proveedores.
     *
     * Reglas:
     * - Ignora fuentes caducadas o marcadas UNAVAILABLE.
     * - Conserva fuentes que requieren WebView o verificación humana (son utilizables).
     * - Para series, actualiza la disponibilidad explícita de (season, episode).
     */
    fun upsertFromSources(
        tmdbId: Int,
        mediaType: TmdbMediaType,
        title: String,
        originalTitle: String = "",
        posterUrl: String? = null,
        backdropUrl: String? = null,
        releaseYear: Int? = null,
        rating: Double = 0.0,
        genreIds: List<Int> = emptyList(),
        overview: String = "",
        sources: List<NormalizedSource>,
        checkedProviderIds: Set<String>,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
    ): AvailabilityRecord {
        val now = clockMs()
        val k = key(mediaType, tmdbId)
        val existing = records[k]

        val validSources = sources.filter { src ->
            src.url.isNotBlank() &&
                !src.isExpired(now) &&
                src.availability != SourceAvailability.UNAVAILABLE
        }

        val updatedProviders = (existing?.providers ?: emptyMap()).toMutableMap()
        // Actualizar cada proveedor que fue realmente consultado en esta comprobación
        for (pid in checkedProviderIds) {
            val forProvider = validSources.filter { it.providerId == pid }
            if (forProvider.isNotEmpty()) {
                updatedProviders[pid] = ProviderAvailabilityInfo(
                    providerId = pid,
                    providerName = forProvider.first().providerName.ifBlank { pid },
                    sourceCount = forProvider.size,
                    checkedAtMs = now,
                )
            } else {
                updatedProviders.remove(pid)
            }
        }

        val updatedEpisodes = if (mediaType == TmdbMediaType.TV && seasonNumber != null && episodeNumber != null) {
            val curList = (existing?.availableEpisodes ?: emptyList()).toMutableList()
            curList.removeAll { it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber }
            if (validSources.isNotEmpty()) {
                curList.add(
                    EpisodeAvailability(
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        providerIds = validSources.map { it.providerId }.distinct(),
                        sourceCount = validSources.size,
                    )
                )
            }
            curList.sortedWith(compareBy<EpisodeAvailability> { it.seasonNumber }.thenBy { it.episodeNumber })
        } else {
            existing?.availableEpisodes ?: emptyList()
        }

        val hasAny = if (mediaType == TmdbMediaType.TV) {
            updatedEpisodes.any { it.sourceCount > 0 } || updatedProviders.values.any { it.sourceCount > 0 }
        } else {
            updatedProviders.values.any { it.sourceCount > 0 }
        }

        val record = AvailabilityRecord(
            tmdbId = tmdbId,
            mediaType = mediaType,
            title = title.ifBlank { existing?.title.orEmpty() },
            originalTitle = originalTitle.ifBlank { existing?.originalTitle.orEmpty() },
            posterUrl = posterUrl ?: existing?.posterUrl,
            backdropUrl = backdropUrl ?: existing?.backdropUrl,
            releaseYear = releaseYear ?: existing?.releaseYear,
            rating = if (rating > 0.0) rating else (existing?.rating ?: 0.0),
            genreIds = if (genreIds.isNotEmpty()) genreIds else (existing?.genreIds ?: emptyList()),
            overview = overview.ifBlank { existing?.overview.orEmpty() },
            providers = updatedProviders,
            availableEpisodes = updatedEpisodes,
            lastCheckedMs = now,
            status = if (hasAny) AvailabilityStatus.AVAILABLE else AvailabilityStatus.UNAVAILABLE,
        )

        records[k] = record
        saveToDisk()
        emitSnapshot()
        return record
    }

    fun getRecord(mediaType: TmdbMediaType, tmdbId: Int): AvailabilityRecord? =
        records[key(mediaType, tmdbId)]

    fun isKnownUnavailable(
        mediaType: TmdbMediaType,
        tmdbId: Int,
        activeProviderIds: Set<String>,
        maxAgeMs: Long = 30 * 60_000L,
    ): Boolean {
        val rec = records[key(mediaType, tmdbId)] ?: return false
        if (clockMs() - rec.lastCheckedMs > maxAgeMs) return false
        return !rec.isAvailableFor(activeProviderIds)
    }

    fun getAvailableRecords(
        activeProviderIds: Set<String>,
        mediaType: TmdbMediaType? = null,
        genreId: Int? = null,
        query: String? = null,
    ): List<AvailabilityRecord> {
        val normQ = TitleNormalizer.normalize(query)
        return records.values
            .asSequence()
            .filter { it.isAvailableFor(activeProviderIds) }
            .filter { mediaType == null || it.mediaType == mediaType }
            .filter { genreId == null || genreId in it.genreIds }
            .filter {
                if (normQ.isBlank()) true
                else TitleNormalizer.normalize(it.title).contains(normQ) ||
                    TitleNormalizer.normalize(it.originalTitle).contains(normQ)
            }
            .sortedByDescending { it.lastCheckedMs }
            .toList()
    }

    fun invalidate(mediaType: TmdbMediaType, tmdbId: Int) {
        if (records.remove(key(mediaType, tmdbId)) != null) {
            saveToDisk()
            emitSnapshot()
        }
    }

    fun clear() {
        records.clear()
        pending.clear()
        processedKeys.clear()
        lastSyncMs = 0L
        backingFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        emitSnapshot()
    }

    private fun emitSnapshot() {
        _snapshot.value = AvailabilitySnapshot(
            records = records.toMap(),
            pendingCount = pending.size,
            lastSyncMs = lastSyncMs,
            syncPhase = syncPhase,
            lastError = lastError,
        )
    }

    private fun loadFromDisk() {
        val file = backingFile ?: return
        if (!file.exists()) return
        runCatching {
            val payload = json.decodeFromString<DiskPayload>(file.readText())
            if (payload.version == 1) {
                records.putAll(payload.records)
                pending.putAll(payload.pending)
                processedKeys.putAll(payload.processedKeys)
                lastSyncMs = payload.lastSyncMs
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
                    lastSyncMs = lastSyncMs,
                    records = records.toMap(),
                    pending = pending.toMap(),
                    processedKeys = processedKeys.toMap(),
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
