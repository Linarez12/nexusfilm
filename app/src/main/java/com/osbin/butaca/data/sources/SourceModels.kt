package com.osbin.butaca.data.sources

import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.linking.ContentReference

enum class MediaFormat {
    HLS,
    DASH,
    MP4,
    WEBM,
    EMBED,
    YOUTUBE,
    UNKNOWN,
}

enum class SourceAvailability {
    AVAILABLE,
    NEEDS_RESOLUTION,
    EXPIRED,
    UNAVAILABLE,
}

data class ProviderHealth(
    val providerId: String,
    val ok: Boolean,
    val latencyMs: Long = 0L,
    val statusCode: Int = 0,
    val message: String = "",
)

data class SourceQuery(
    val title: String,
    val wpItemId: Int? = null,
    val wpDetail: ItemDetail? = null,
    val tmdbId: String? = null,
    val providerContentUrl: String? = null,
    val isSeries: Boolean = false,
    val releaseYear: Int? = null,
    val originalTitle: String? = null,
    val contentReference: ContentReference? = null,
)

data class NormalizedSource(
    val id: String,
    val providerId: String,
    val providerName: String,
    val contentId: String,
    val sourceId: String,
    val serverName: String,
    val language: String = "",
    val quality: String = "",
    val url: String,
    val mediaFormat: MediaFormat = MediaFormat.UNKNOWN,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<String> = emptyList(),
    val expiresAtMs: Long? = null,
    val availability: SourceAvailability = SourceAvailability.AVAILABLE,
    val priority: Int = 10,
) {
    fun displayLabel(): String {
        val main = listOf(serverName, language, quality)
            .filter { it.isNotBlank() && !it.equals("Auto", ignoreCase = true) }
            .joinToString(" · ")
            .ifBlank { "Servidor" }
        return if (providerName.isNotBlank()) "$main [$providerName]" else main
    }

    fun isDirect(): Boolean = when (mediaFormat) {
        MediaFormat.HLS, MediaFormat.DASH, MediaFormat.MP4, MediaFormat.WEBM -> true
        else -> false
    }

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        availability == SourceAvailability.EXPIRED || (expiresAtMs != null && expiresAtMs > 0L && nowMs >= expiresAtMs)
}

data class ResolvedMedia(
    val source: NormalizedSource,
    val playable: Playable,
)

interface MediaSourceAdapter {
    val id: String
    val displayName: String
    val isBuiltIn: Boolean

    suspend fun checkHealth(): ProviderHealth

    suspend fun findMovieSources(query: SourceQuery): List<NormalizedSource>

    suspend fun findEpisodeSources(
        query: SourceQuery,
        season: Int,
        episode: Int,
    ): List<NormalizedSource>
}
