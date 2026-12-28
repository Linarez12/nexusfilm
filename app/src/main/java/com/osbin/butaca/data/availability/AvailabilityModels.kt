package com.osbin.butaca.data.availability

import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.ui.components.TmdbCatalogCard
import kotlinx.serialization.Serializable

@Serializable
enum class AvailabilityStatus {
    AVAILABLE,
    UNAVAILABLE,
}

@Serializable
data class ProviderAvailabilityInfo(
    val providerId: String,
    val providerName: String,
    val sourceCount: Int,
    val checkedAtMs: Long,
)

@Serializable
data class EpisodeAvailability(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val providerIds: List<String> = emptyList(),
    val sourceCount: Int = 0,
)

@Serializable
data class AvailabilityRecord(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val originalTitle: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val releaseYear: Int? = null,
    val rating: Double = 0.0,
    val genreIds: List<Int> = emptyList(),
    val overview: String = "",
    val providers: Map<String, ProviderAvailabilityInfo> = emptyMap(),
    val availableEpisodes: List<EpisodeAvailability> = emptyList(),
    val lastCheckedMs: Long = 0L,
    val status: AvailabilityStatus = AvailabilityStatus.UNAVAILABLE,
) {
    val stableKey: String get() = "${mediaType.name}_$tmdbId"

    fun totalSourcesFor(activeProviderIds: Set<String>): Int =
        providers.values
            .filter { it.providerId in activeProviderIds && it.sourceCount > 0 }
            .sumOf { it.sourceCount }

    fun isAvailableFor(activeProviderIds: Set<String>): Boolean {
        if (status != AvailabilityStatus.AVAILABLE) return false
        if (mediaType == TmdbMediaType.TV) {
            return availableEpisodes.any { ep ->
                ep.sourceCount > 0 && ep.providerIds.any { it in activeProviderIds }
            } || totalSourcesFor(activeProviderIds) > 0
        }
        return totalSourcesFor(activeProviderIds) > 0
    }

    fun hasSeasonAvailable(seasonNumber: Int, activeProviderIds: Set<String>): Boolean =
        availableEpisodes.any { ep ->
            ep.seasonNumber == seasonNumber && ep.sourceCount > 0 && ep.providerIds.any { it in activeProviderIds }
        }

    fun hasEpisodeAvailable(seasonNumber: Int, episodeNumber: Int, activeProviderIds: Set<String>): Boolean =
        availableEpisodes.any { ep ->
            ep.seasonNumber == seasonNumber &&
                ep.episodeNumber == episodeNumber &&
                ep.sourceCount > 0 &&
                ep.providerIds.any { it in activeProviderIds }
        }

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
}

@Serializable
data class PendingProviderTitle(
    val providerId: String,
    val providerUrl: String,
    val title: String,
    val isSeries: Boolean,
    val detectedAtMs: Long,
)

enum class SyncPhase {
    IDLE,
    SYNCING,
    OFFLINE_STALE,
}

data class AvailabilitySnapshot(
    val records: Map<String, AvailabilityRecord> = emptyMap(),
    val pendingCount: Int = 0,
    val lastSyncMs: Long = 0L,
    val syncPhase: SyncPhase = SyncPhase.IDLE,
    val lastError: String? = null,
)
