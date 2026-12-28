package com.osbin.butaca.data.linking

import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.tmdb.TmdbMediaType
import java.util.Locale
import kotlin.math.abs

/**
 * Motor determinístico de coincidencia TMDB <-> WordPress.
 *
 * Umbrales documentados:
 * - >= 0.90 -> EXACT_MATCH (auto-vinculable)
 * - >= 0.80 -> HIGH_CONFIDENCE (auto-vinculable)
 * - 0.55..0.79 -> POSSIBLE_MATCH (pendiente de revisión; no auto-vinculable)
 * - < 0.55 -> NO_MATCH
 * - Empate o diferencia < 0.05 entre 2+ candidatos viables -> AMBIGUOUS (no auto-vinculable)
 */
object ContentMatcher {

    const val THRESHOLD_EXACT = 0.90
    const val THRESHOLD_HIGH = 0.80
    const val THRESHOLD_POSSIBLE = 0.55
    const val AMBIGUITY_MARGIN = 0.05

    fun match(
        target: TmdbMatchInput,
        rawCandidates: List<ItemSummary>,
        nowMs: Long = System.currentTimeMillis(),
    ): LinkResolutionResult {
        val normPrimary = TitleNormalizer.normalize(target.title)
        val normOriginal = TitleNormalizer.normalize(target.originalTitle)
        val normAlts = target.alternativeTitles
            .map { TitleNormalizer.normalize(it) }
            .filter { it.isNotBlank() && it != normPrimary && it != normOriginal }
            .distinct()

        val uniqueCandidates = rawCandidates.distinctBy { it.id }
        val scored = uniqueCandidates
            .mapNotNull { item -> scoreCandidate(target, normPrimary, normOriginal, normAlts, item) }
            .sortedByDescending { it.confidence }

        if (scored.isEmpty()) {
            return LinkResolutionResult(
                reference = buildBaseRef(target, normPrimary, nowMs).copy(
                    matchStatus = MatchStatus.NO_MATCH,
                    matchConfidence = 0.0,
                    linkStatus = ContentLinkStatus.WORDPRESS_EXCLUSIVE,
                ),
                candidates = emptyList(),
            )
        }

        val best = scored.first()
        val viable = scored.filter { it.confidence >= THRESHOLD_POSSIBLE }
        val competing = viable.drop(1).filter { best.confidence - it.confidence < AMBIGUITY_MARGIN }

        if (competing.isNotEmpty() && best.status != MatchStatus.EXACT_MATCH) {
            return LinkResolutionResult(
                reference = buildBaseRef(target, normPrimary, nowMs).copy(
                    matchStatus = MatchStatus.AMBIGUOUS,
                    matchConfidence = best.confidence,
                    linkStatus = ContentLinkStatus.AMBIGUOUS,
                ),
                candidates = scored,
            )
        }

        // Si hay dos EXACT_MATCH distintos (p. ej. duplicados reales en WP), marcar AMBIGUOUS
        if (best.status == MatchStatus.EXACT_MATCH &&
            scored.drop(1).any { it.status == MatchStatus.EXACT_MATCH && abs(best.confidence - it.confidence) < 0.01 }
        ) {
            return LinkResolutionResult(
                reference = buildBaseRef(target, normPrimary, nowMs).copy(
                    matchStatus = MatchStatus.AMBIGUOUS,
                    matchConfidence = best.confidence,
                    linkStatus = ContentLinkStatus.AMBIGUOUS,
                ),
                candidates = scored,
            )
        }

        val isAutoLinked = best.status == MatchStatus.EXACT_MATCH || best.status == MatchStatus.HIGH_CONFIDENCE
        val linkStatus = when {
            isAutoLinked -> ContentLinkStatus.LINKED_TO_TMDB
            best.status == MatchStatus.POSSIBLE_MATCH -> ContentLinkStatus.PENDING_REVIEW
            else -> ContentLinkStatus.WORDPRESS_EXCLUSIVE
        }

        return LinkResolutionResult(
            reference = buildBaseRef(target, normPrimary, nowMs).copy(
                wordpressId = if (isAutoLinked) best.item.id else null,
                matchStatus = best.status,
                matchConfidence = best.confidence,
                linkStatus = linkStatus,
                wordpressTitle = best.item.title,
                wordpressYear = best.item.year.takeIf { it > 0 },
                wordpressType = best.item.type.ifBlank { null },
            ),
            candidates = scored,
        )
    }

    private fun buildBaseRef(
        target: TmdbMatchInput,
        normPrimary: String,
        nowMs: Long,
    ): ContentReference = ContentReference(
        tmdbId = target.tmdbId,
        wordpressId = null,
        mediaType = target.mediaType,
        title = target.title,
        originalTitle = target.originalTitle,
        normalizedTitle = normPrimary,
        releaseYear = target.releaseYear,
        originalLanguage = target.originalLanguage,
        checkedAtMs = nowMs,
    )

    private fun scoreCandidate(
        target: TmdbMatchInput,
        normPrimary: String,
        normOriginal: String,
        normAlts: List<String>,
        item: ItemSummary,
    ): MatchCandidate? {
        // 1. Comprobación estricta del tipo de contenido (película vs serie)
        if (!isCompatibleType(target.mediaType, item.type)) {
            return null
        }

        // 2. Coincidencia por tmdbId externo si WordPress ya lo expone
        if (item.tmdbId != null && item.tmdbId > 0 && item.tmdbId == target.tmdbId) {
            return MatchCandidate(
                item = item,
                status = MatchStatus.EXACT_MATCH,
                confidence = 1.0,
                reason = "tmdb_id_exact",
            )
        }

        val normCandidate = TitleNormalizer.normalize(item.title)
        if (normCandidate.isBlank()) return null

        val (titleMatchScore, titleReason) = when {
            normPrimary.isNotBlank() && normCandidate == normPrimary -> 1.0 to "title_exact"
            normOriginal.isNotBlank() && normCandidate == normOriginal -> 0.96 to "original_title_exact"
            normAlts.any { it == normCandidate } -> 0.93 to "alt_title_exact"
            else -> return null // No auto-vincular coincidencias parciales por una sola palabra
        }

        val wpYear = item.year.takeIf { it > 0 }
        val tmdbYear = target.releaseYear?.takeIf { it > 0 }

        return when {
            wpYear != null && tmdbYear != null -> {
                val diff = abs(wpYear - tmdbYear)
                when {
                    diff == 0 -> {
                        val conf = (titleMatchScore * 0.98).coerceAtMost(0.99)
                        MatchCandidate(item, MatchStatus.EXACT_MATCH, conf, "$titleReason+year_exact")
                    }
                    diff == 1 -> {
                        val conf = (titleMatchScore * 0.88).coerceIn(THRESHOLD_HIGH, 0.89)
                        MatchCandidate(item, MatchStatus.HIGH_CONFIDENCE, conf, "$titleReason+year_tolerance_1")
                    }
                    diff == 2 -> {
                        MatchCandidate(item, MatchStatus.POSSIBLE_MATCH, 0.65, "$titleReason+year_diff_2")
                    }
                    else -> {
                        // Años distintos (p. ej. remake 1995 vs 2020): no vincular
                        null
                    }
                }
            }
            else -> {
                // Año ausente en uno de los catálogos: probable si es único, pero nunca EXACT_MATCH
                val conf = (titleMatchScore * 0.82).coerceIn(THRESHOLD_HIGH, 0.85)
                MatchCandidate(item, MatchStatus.HIGH_CONFIDENCE, conf, "$titleReason+year_missing")
            }
        }
    }

    internal fun isCompatibleType(mediaType: TmdbMediaType, wpTypeRaw: String): Boolean {
        val wp = wpTypeRaw.trim().lowercase(Locale.ROOT)
        if (wp.isBlank()) return true
        return when (mediaType) {
            TmdbMediaType.MOVIE -> wp == "pelicula" || wp == "movie" || wp == "peliculas"
            TmdbMediaType.TV -> wp == "serie" || wp == "series" || wp == "tv"
            TmdbMediaType.PERSON, TmdbMediaType.UNKNOWN -> false
        }
    }
}
