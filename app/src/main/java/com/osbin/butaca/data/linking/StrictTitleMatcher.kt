package com.osbin.butaca.data.linking

import kotlin.math.abs

/**
 * Motor estricto de comparación entre títulos de TMDB y proveedores externos / WordPress.
 *
 * Previene falsos positivos por subcadenas o palabras compartidas
 * (p. ej. "Avengers Doomsday: World Premiere" NUNCA debe coincidir con "Doomsday").
 */
object StrictTitleMatcher {

    sealed interface MatchVerdict {
        data class Matched(val reason: String, val confidence: Double) : MatchVerdict
        data object Ambiguous : MatchVerdict
        data object NoMatch : MatchVerdict
    }

    data class Candidate(
        val id: String,
        val title: String,
        val isSeries: Boolean? = null,
        val year: Int? = null,
        val tmdbId: Int? = null,
    )

    fun selectBest(
        tmdbId: Int?,
        title: String,
        originalTitle: String? = null,
        alternativeTitles: List<String> = emptyList(),
        isSeries: Boolean,
        releaseYear: Int? = null,
        candidates: List<Candidate>,
    ): Pair<Candidate?, MatchVerdict> {
        if (candidates.isEmpty()) return null to MatchVerdict.NoMatch

        // 1. Coincidencia exacta por TMDB ID (prevalece sobre coincidencia textual)
        if (tmdbId != null && tmdbId > 0) {
            val byId = candidates.filter { it.tmdbId == tmdbId && (it.isSeries == null || it.isSeries == isSeries) }
            if (byId.size == 1) {
                return byId.first() to MatchVerdict.Matched("tmdb_id_exact", 1.0)
            }
            if (byId.size > 1) {
                return null to MatchVerdict.Ambiguous
            }
        }

        val normPrimary = TitleNormalizer.normalize(title)
        val normOriginal = TitleNormalizer.normalize(originalTitle)
        val normAlts = alternativeTitles
            .map { TitleNormalizer.normalize(it) }
            .filter { it.isNotBlank() && it != normPrimary && it != normOriginal }
            .distinct()

        val targets = buildList {
            if (normPrimary.isNotBlank()) add(normPrimary to 1.0)
            if (normOriginal.isNotBlank() && normOriginal != normPrimary) add(normOriginal to 0.96)
            normAlts.forEach { add(it to 0.92) }
        }
        if (targets.isEmpty()) return null to MatchVerdict.NoMatch

        val scored = candidates.mapNotNull { cand ->
            // Compuerta estricta de tipo: nunca mezclar película con serie
            if (cand.isSeries != null && cand.isSeries != isSeries) return@mapNotNull null

            val normCand = TitleNormalizer.normalize(cand.title)
            if (normCand.isBlank()) return@mapNotNull null

            val titleMatch = targets.firstOrNull { (target, _) -> normCand == target }
                ?: return@mapNotNull null

            val candYear = cand.year?.takeIf { it > 0 }
            val targetYear = releaseYear?.takeIf { it > 0 }
            val finalScore = when {
                candYear != null && targetYear != null -> {
                    val diff = abs(candYear - targetYear)
                    when {
                        diff == 0 -> titleMatch.second * 0.99
                        diff == 1 -> titleMatch.second * 0.88
                        else -> return@mapNotNull null // Años distintos -> nunca vincular
                    }
                }
                else -> titleMatch.second * 0.84
            }
            Triple(cand, finalScore, "strict_title_exact")
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return null to MatchVerdict.NoMatch
        val best = scored.first()
        if (scored.size > 1 && abs(best.second - scored[1].second) < 0.05) {
            return null to MatchVerdict.Ambiguous
        }
        return best.first to MatchVerdict.Matched(best.third, best.second)
    }
}
