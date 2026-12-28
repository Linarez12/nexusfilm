package com.osbin.butaca.data.linking

import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.tmdb.TmdbMediaType
import kotlinx.serialization.Serializable

/**
 * Nivel de confianza de la coincidencia entre un título de TMDB y un registro de WordPress.
 */
enum class MatchStatus {
    /** Coincidencia prácticamente inequívoca (p. ej. tmdbId externo o título + año exactos). */
    EXACT_MATCH,

    /** Coincidencia muy probable (p. ej. título exacto con ±1 año o título original único). */
    HIGH_CONFIDENCE,

    /** Coincidencia posible que requiere validación adicional; no se vincula automáticamente. */
    POSSIBLE_MATCH,

    /** Sin coincidencia válida en WordPress. */
    NO_MATCH,

    /** Existen varios candidatos viables equivalentes; no se vincula automáticamente. */
    AMBIGUOUS,
}

/**
 * Clasificación de catálogo para distinguir contenido vinculado, exclusivo o pendiente.
 */
enum class ContentLinkStatus {
    LINKED_TO_TMDB,
    WORDPRESS_EXCLUSIVE,
    PENDING_REVIEW,
    AMBIGUOUS,
}

/**
 * Referencia dual que conserva por separado los identificadores de TMDB y WordPress
 * sin mezclar ni convertir sus IDs.
 */
@Serializable
data class ContentReference(
    val tmdbId: Int? = null,
    val wordpressId: Int? = null,
    val mediaType: TmdbMediaType = TmdbMediaType.UNKNOWN,
    val title: String = "",
    val originalTitle: String? = null,
    val normalizedTitle: String = "",
    val releaseYear: Int? = null,
    val originalLanguage: String? = null,
    val matchStatus: MatchStatus = MatchStatus.NO_MATCH,
    val matchConfidence: Double = 0.0,
    val linkStatus: ContentLinkStatus = ContentLinkStatus.WORDPRESS_EXCLUSIVE,
    val wordpressTitle: String? = null,
    val wordpressYear: Int? = null,
    val wordpressType: String? = null,
    val checkedAtMs: Long = 0L,
    val dataVersion: Int = 1,
) {
    val isAutoLinked: Boolean
        get() = wordpressId != null &&
            wordpressId > 0 &&
            (matchStatus == MatchStatus.EXACT_MATCH || matchStatus == MatchStatus.HIGH_CONFIDENCE)
}

/**
 * Vinculación explícita de un episodio de serie entre TMDB y WordPress,
 * validando temporada y episodio de forma independiente.
 */
@Serializable
data class SeriesEpisodeLink(
    val tmdbSeriesId: Int,
    val wordpressSeriesId: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val tmdbEpisodeId: Int? = null,
    val wordpressEpisodeAvailable: Boolean = false,
    val wordpressEpisodeTitle: String? = null,
    val matchStatus: MatchStatus = MatchStatus.NO_MATCH,
    val matchConfidence: Double = 0.0,
)

data class TmdbMatchInput(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val originalTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val originalLanguage: String? = null,
)

data class MatchCandidate(
    val item: ItemSummary,
    val status: MatchStatus,
    val confidence: Double,
    val reason: String,
)

data class LinkResolutionResult(
    val reference: ContentReference,
    val candidates: List<MatchCandidate> = emptyList(),
    val fromCache: Boolean = false,
    val transientError: String? = null,
)
