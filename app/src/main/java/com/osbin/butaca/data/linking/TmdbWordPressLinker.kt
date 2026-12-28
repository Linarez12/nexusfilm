package com.osbin.butaca.data.linking

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.tmdb.TmdbMediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Orquestador de vinculación TMDB <-> WordPress.
 *
 * Estrategia para manejar ~17,000 registros sin descargas masivas:
 * - Consulta bajo demanda mediante `/wp-json/butaca/v1/search?q=...` (paginado, máx 2 páginas).
 * - Deduplica peticiones simultáneas (in-flight) por `(mediaType, tmdbId)`.
 * - Cachea coincidencias positivas y negativas en `WordPressLinkCache`.
 * - Nunca cachea errores temporales de red/WordPress como NO_MATCH definitivo.
 * - Mantiene aislados los fallos de WordPress para no bloquear el catálogo TMDB.
 */
class TmdbWordPressLinker(
    private val api: ButacaApi,
    private val cache: WordPressLinkCache = WordPressLinkCache(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<LinkResolutionResult>>()
    private val detailCache = ConcurrentHashMap<Int, ItemDetail>()

    suspend fun resolve(
        input: TmdbMatchInput,
        forceRefresh: Boolean = false,
    ): LinkResolutionResult = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            cache.get(input.mediaType, input.tmdbId)?.let { cached ->
                return@withContext LinkResolutionResult(reference = cached, fromCache = true)
            }
        }

        val flightKey = cache.key(input.mediaType, input.tmdbId)
        val created = CompletableDeferred<LinkResolutionResult>()
        val existing = inFlight.putIfAbsent(flightKey, created)
        if (existing != null) {
            return@withContext existing.await()
        }

        try {
            val resolved = executeResolve(input)
            if (resolved.transientError == null) {
                cache.put(resolved.reference)
            }
            created.complete(resolved)
            resolved
        } catch (ce: CancellationException) {
            created.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fallback = LinkResolutionResult(
                reference = ContentReference(
                    tmdbId = input.tmdbId,
                    mediaType = input.mediaType,
                    title = input.title,
                    originalTitle = input.originalTitle,
                    normalizedTitle = TitleNormalizer.normalize(input.title),
                    releaseYear = input.releaseYear,
                    originalLanguage = input.originalLanguage,
                    matchStatus = MatchStatus.NO_MATCH,
                    matchConfidence = 0.0,
                    linkStatus = ContentLinkStatus.PENDING_REVIEW,
                    checkedAtMs = clockMs(),
                ),
                transientError = t.message ?: t.javaClass.simpleName,
            )
            created.complete(fallback)
            fallback
        } finally {
            inFlight.remove(flightKey, created)
        }
    }

    private suspend fun executeResolve(input: TmdbMatchInput): LinkResolutionResult {
        val queries = buildList {
            val primary = input.title.trim()
            if (primary.isNotBlank()) add(primary)
            val original = input.originalTitle?.trim().orEmpty()
            if (original.isNotBlank() &&
                TitleNormalizer.normalize(original) != TitleNormalizer.normalize(primary)
            ) {
                add(original)
            }
            input.alternativeTitles.forEach { alt ->
                val clean = alt.trim()
                if (clean.isNotBlank() && none { TitleNormalizer.normalize(it) == TitleNormalizer.normalize(clean) }) {
                    add(clean)
                }
            }
        }

        if (queries.isEmpty()) {
            return ContentMatcher.match(input, emptyList(), clockMs())
        }

        val collected = LinkedHashMap<Int, ItemSummary>()
        var lastError: Throwable? = null
        var anySuccess = false

        for ((index, q) in queries.withIndex()) {
            val page1Res = runCatching { api.search(q, page = 1) }
            page1Res.fold(
                onSuccess = { resp ->
                    anySuccess = true
                    resp.items.forEach { collected.putIfAbsent(it.id, it) }
                    if (resp.totalPages > 1) {
                        val quick = ContentMatcher.match(input, collected.values.toList(), clockMs())
                        if (quick.reference.matchStatus != MatchStatus.EXACT_MATCH) {
                            runCatching { api.search(q, page = 2) }.onSuccess { p2 ->
                                p2.items.forEach { collected.putIfAbsent(it.id, it) }
                            }
                        }
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    lastError = err
                },
            )
            // Si ya obtuvimos EXACT_MATCH con el título principal, evitamos consultas extra
            if (index == 0 && collected.isNotEmpty()) {
                val early = ContentMatcher.match(input, collected.values.toList(), clockMs())
                if (early.reference.matchStatus == MatchStatus.EXACT_MATCH) {
                    return early
                }
            }
        }

        if (!anySuccess && lastError != null) {
            throw lastError!!
        }

        return ContentMatcher.match(input, collected.values.toList(), clockMs())
    }

    /**
     * Valida temporada y episodio sobre el ItemDetail real de WordPress.
     * Nunca vincula un episodio únicamente por el título de la serie.
     */
    suspend fun resolveEpisodeLink(
        seriesRef: ContentReference,
        seasonNumber: Int,
        episodeNumber: Int,
        tmdbEpisodeId: Int? = null,
    ): SeriesEpisodeLink = withContext(Dispatchers.IO) {
        val tmdbSeriesId = seriesRef.tmdbId ?: 0
        val wpSeriesId = seriesRef.wordpressId
        if (!seriesRef.isAutoLinked || wpSeriesId == null || wpSeriesId <= 0) {
            return@withContext SeriesEpisodeLink(
                tmdbSeriesId = tmdbSeriesId,
                wordpressSeriesId = wpSeriesId ?: 0,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                tmdbEpisodeId = tmdbEpisodeId,
                wordpressEpisodeAvailable = false,
                matchStatus = MatchStatus.NO_MATCH,
                matchConfidence = 0.0,
            )
        }

        val detail = detailCache[wpSeriesId] ?: runCatching { api.item(wpSeriesId) }
            .onSuccess { detailCache[wpSeriesId] = it }
            .getOrNull()

        val ep = detail?.seasons
            ?.firstOrNull { it.number == seasonNumber }
            ?.episodes
            ?.firstOrNull { it.number == episodeNumber }

        if (ep == null) {
            return@withContext SeriesEpisodeLink(
                tmdbSeriesId = tmdbSeriesId,
                wordpressSeriesId = wpSeriesId,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                tmdbEpisodeId = tmdbEpisodeId,
                wordpressEpisodeAvailable = false,
                matchStatus = MatchStatus.NO_MATCH,
                matchConfidence = 0.0,
            )
        }

        SeriesEpisodeLink(
            tmdbSeriesId = tmdbSeriesId,
            wordpressSeriesId = wpSeriesId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            tmdbEpisodeId = tmdbEpisodeId,
            wordpressEpisodeAvailable = true,
            wordpressEpisodeTitle = ep.title.ifBlank { null },
            matchStatus = seriesRef.matchStatus,
            matchConfidence = seriesRef.matchConfidence,
        )
    }

    /**
     * Clasifica un registro de WordPress para conservar los exclusivos de WordPress
     * sin ocultarlos ni inventar metadata TMDB.
     */
    fun classifyWordPressItem(item: ItemSummary): ContentReference {
        val cachedMatch = cache.snapshot().values.firstOrNull {
            it.wordpressId == item.id && it.isAutoLinked
        }
        if (cachedMatch != null) return cachedMatch

        val mediaType = when (item.type.trim().lowercase()) {
            "serie", "series", "tv" -> TmdbMediaType.TV
            else -> TmdbMediaType.MOVIE
        }
        return ContentReference(
            tmdbId = item.tmdbId,
            wordpressId = item.id,
            mediaType = mediaType,
            title = item.title,
            normalizedTitle = TitleNormalizer.normalize(item.title),
            releaseYear = item.year.takeIf { it > 0 },
            matchStatus = if (item.tmdbId != null) MatchStatus.EXACT_MATCH else MatchStatus.NO_MATCH,
            matchConfidence = if (item.tmdbId != null) 1.0 else 0.0,
            linkStatus = if (item.tmdbId != null) ContentLinkStatus.LINKED_TO_TMDB else ContentLinkStatus.WORDPRESS_EXCLUSIVE,
            wordpressTitle = item.title,
            wordpressYear = item.year.takeIf { it > 0 },
            wordpressType = item.type.ifBlank { null },
            checkedAtMs = clockMs(),
        )
    }

    fun invalidate(mediaType: TmdbMediaType, tmdbId: Int) {
        cache.invalidate(mediaType, tmdbId)
    }

    fun clearCache() {
        cache.clear()
        detailCache.clear()
    }
}
