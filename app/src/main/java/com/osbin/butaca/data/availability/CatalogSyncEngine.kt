package com.osbin.butaca.data.availability

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.linking.StrictTitleMatcher
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.WordPressSourceAdapter
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbMovie
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.data.tmdb.TmdbTvShow
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class SyncSummary(
    val providersChecked: Int = 0,
    val titlesScanned: Int = 0,
    val indexedAvailable: Int = 0,
    val pendingUnmatched: Int = 0,
    val errors: List<String> = emptyList(),
)

/**
 * Motor de sincronización incremental de disponibilidad real.
 *
 * - Usa exclusivamente las capacidades reales de cada proveedor:
 *   - WordPress: `items(orderby = "latest")` + `item(id)`.
 *   - Proveedores JAR: `getHomepage()` + `getDetails(url)` + `getSources(...)`.
 * - Vincula de forma estricta con TMDB mediante [StrictTitleMatcher].
 * - Nunca inventa metadata TMDB ni marca un título disponible sin verificar al menos 1 fuente real.
 */
class CatalogSyncEngine(
    private val tmdb: TmdbRepository,
    private val wpApi: ButacaApi,
    private val indexStore: AvailabilityIndexStore,
    private val searchEngine: SourceSearchEngine,
    private val activeConfigsProvider: suspend () -> List<ProviderConfig>,
    private val jarLoader: suspend (ProviderConfig) -> ContentProvider?,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val syncMutex = Mutex()
    private val verifyInFlight = ConcurrentHashMap<String, CompletableDeferred<AvailabilityRecord?>>()

    companion object {
        private const val PROCESSED_TTL_MS = 6 * 60 * 60_000L
        private const val UNAVAILABLE_TTL_MS = 2 * 60_000L
        private const val MAX_ITEMS_PER_PROVIDER = 24
    }

    suspend fun syncOnce(force: Boolean = false): SyncSummary = withContext(Dispatchers.IO) {
        if (!syncMutex.tryLock()) {
            return@withContext SyncSummary()
        }
        try {
            indexStore.setSyncState(SyncPhase.SYNCING, error = null)
            val configs = activeConfigsProvider()
                .filter { it.type == ProviderManager.TYPE_CONTENT && it.isActive }
                .sortedBy { it.priority }

            var titlesScanned = 0
            var indexedAvailable = 0
            var pendingUnmatched = 0
            val errors = mutableListOf<String>()

            for (cfg in configs) {
                try {
                    if (cfg.isBuiltIn && cfg.id == ProviderManager.ID_WORDPRESS) {
                        val wpRes = syncWordPressLatest(cfg, force)
                        titlesScanned += wpRes.first
                        indexedAvailable += wpRes.second
                        pendingUnmatched += wpRes.third
                    } else if (!cfg.isBuiltIn) {
                        val jarRes = syncJarHomepage(cfg, force)
                        titlesScanned += jarRes.first
                        indexedAvailable += jarRes.second
                        pendingUnmatched += jarRes.third
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    errors.add("${cfg.name}: ${t.message ?: t.javaClass.simpleName}")
                }
            }

            val phase = if (errors.isNotEmpty() && errors.size == configs.size && configs.isNotEmpty()) {
                SyncPhase.OFFLINE_STALE
            } else {
                SyncPhase.IDLE
            }
            indexStore.setSyncState(
                phase = phase,
                error = errors.firstOrNull(),
                syncTimeMs = if (phase == SyncPhase.IDLE) clockMs() else null,
            )

            SyncSummary(
                providersChecked = configs.size,
                titlesScanned = titlesScanned,
                indexedAvailable = indexedAvailable,
                pendingUnmatched = pendingUnmatched,
                errors = errors,
            )
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun syncWordPressLatest(cfg: ProviderConfig, force: Boolean): Triple<Int, Int, Int> {
        val page = wpApi.items(orderby = "latest", page = 1, perPage = MAX_ITEMS_PER_PROVIDER)
        var scanned = 0
        var available = 0
        var pending = 0

        for (item in page.items.take(MAX_ITEMS_PER_PROVIDER)) {
            val procKey = "wp:${item.id}"
            if (!force && indexStore.isRecentlyProcessed(procKey, PROCESSED_TTL_MS)) continue
            scanned++

            val isSeries = item.type.trim().lowercase() in setOf("serie", "series", "tv")
            val mediaType = if (isSeries) TmdbMediaType.TV else TmdbMediaType.MOVIE
            val tmdbMatch = matchToTmdb(
                title = item.title,
                isSeries = isSeries,
                releaseYear = item.year.takeIf { it > 0 },
                knownTmdbId = item.tmdbId,
            )

            if (tmdbMatch == null) {
                indexStore.addPending(
                    PendingProviderTitle(
                        providerId = cfg.id,
                        providerUrl = "wp://item/${item.id}",
                        title = item.title,
                        isSeries = isSeries,
                        detectedAtMs = clockMs(),
                    )
                )
                pending++
                indexStore.markProcessed(procKey)
                continue
            }

            val detail = runCatching { wpApi.item(item.id) }.getOrNull()
            if (detail != null) {
                if (!isSeries) {
                    val servers = detail.availableServers()
                    val sources = servers.mapIndexed { idx, srv ->
                        with(WordPressSourceAdapter) {
                            srv.toNormalized(cfg.id, cfg.name, detail.id.toString(), idx, cfg.priority)
                        }
                    }
                    val rec = indexStore.upsertFromSources(
                        tmdbId = tmdbMatch.tmdbId,
                        mediaType = mediaType,
                        title = tmdbMatch.title,
                        originalTitle = tmdbMatch.originalTitle,
                        posterUrl = tmdbMatch.posterUrl,
                        backdropUrl = tmdbMatch.backdropUrl,
                        releaseYear = tmdbMatch.year,
                        rating = tmdbMatch.rating,
                        genreIds = tmdbMatch.genreIds,
                        overview = tmdbMatch.overview,
                        sources = sources,
                        checkedProviderIds = setOf(cfg.id),
                    )
                    if (rec.status == AvailabilityStatus.AVAILABLE) available++
                } else {
                    var anyEpisodeAvailable = false
                    for (season in detail.seasons) {
                        for (ep in season.episodes) {
                            val epServers = ep.availableServers()
                            if (epServers.isEmpty()) continue
                            val epSources = epServers.mapIndexed { idx, srv ->
                                with(WordPressSourceAdapter) {
                                    srv.toNormalized(cfg.id, cfg.name, "${detail.id}:${season.number}:${ep.number}", idx, cfg.priority)
                                }
                            }
                            val rec = indexStore.upsertFromSources(
                                tmdbId = tmdbMatch.tmdbId,
                                mediaType = TmdbMediaType.TV,
                                title = tmdbMatch.title,
                                originalTitle = tmdbMatch.originalTitle,
                                posterUrl = tmdbMatch.posterUrl,
                                backdropUrl = tmdbMatch.backdropUrl,
                                releaseYear = tmdbMatch.year,
                                rating = tmdbMatch.rating,
                                genreIds = tmdbMatch.genreIds,
                                overview = tmdbMatch.overview,
                                sources = epSources,
                                checkedProviderIds = setOf(cfg.id),
                                seasonNumber = season.number,
                                episodeNumber = ep.number,
                            )
                            if (rec.status == AvailabilityStatus.AVAILABLE) {
                                anyEpisodeAvailable = true
                            }
                            break
                        }
                        if (anyEpisodeAvailable) break
                    }
                    if (!anyEpisodeAvailable) {
                        indexStore.upsertFromSources(
                            tmdbId = tmdbMatch.tmdbId,
                            mediaType = TmdbMediaType.TV,
                            title = tmdbMatch.title,
                            originalTitle = tmdbMatch.originalTitle,
                            posterUrl = tmdbMatch.posterUrl,
                            backdropUrl = tmdbMatch.backdropUrl,
                            releaseYear = tmdbMatch.year,
                            rating = tmdbMatch.rating,
                            genreIds = tmdbMatch.genreIds,
                            overview = tmdbMatch.overview,
                            sources = emptyList(),
                            checkedProviderIds = setOf(cfg.id),
                        )
                    } else {
                        available++
                    }
                }
            }
            indexStore.markProcessed(procKey)
        }
        return Triple(scanned, available, pending)
    }

    private suspend fun syncJarHomepage(cfg: ProviderConfig, force: Boolean): Triple<Int, Int, Int> {
        val provider = jarLoader(cfg) ?: return Triple(0, 0, 0)
        val homeItems = provider.getHomepage().getOrThrow()
        var scanned = 0
        var available = 0
        var pending = 0

        for (item in homeItems.take(MAX_ITEMS_PER_PROVIDER)) {
            val procKey = "${cfg.id}:${item.url}"
            if (!force && indexStore.isRecentlyProcessed(procKey, PROCESSED_TTL_MS)) continue
            scanned++

            val knownTmdb = item.tmdbId?.trim()?.toIntOrNull()?.takeIf { it > 0 }
            val tmdbMatch = matchToTmdb(
                title = item.title,
                isSeries = item.isSeries,
                releaseYear = null,
                knownTmdbId = knownTmdb,
            )

            if (tmdbMatch == null) {
                indexStore.addPending(
                    PendingProviderTitle(
                        providerId = cfg.id,
                        providerUrl = item.url,
                        title = item.title,
                        isSeries = item.isSeries,
                        detectedAtMs = clockMs(),
                    )
                )
                pending++
                indexStore.markProcessed(procKey)
                continue
            }

            indexStore.removePending(cfg.id, item.url)
            val details = runCatching { provider.getDetails(item.url) }.getOrNull()?.getOrNull()
            if (!item.isSeries) {
                val candidates = buildList {
                    val singleEp = details?.episodes?.singleOrNull()
                    if (singleEp != null && singleEp.url.isNotBlank() && details?.isSeries != true) {
                        add(singleEp.url)
                    }
                    add(if (item.url.contains(":")) item.url else "movie:${item.url}")
                    add(item.url)
                }.distinct()

                var rawSources = emptyList<com.linarez.nexusfilm.provider.VideoSource>()
                for (cand in candidates) {
                    val res = runCatching { provider.getSources(cand) }.getOrNull()?.getOrNull()
                    if (!res.isNullOrEmpty()) {
                        rawSources = res
                        break
                    }
                }
                val normalized = rawSources.mapIndexed { idx, src ->
                    toNormalizedJar(cfg, item.url, idx, src.name, src.quality, src.url, src.headers)
                }
                val rec = indexStore.upsertFromSources(
                    tmdbId = tmdbMatch.tmdbId,
                    mediaType = TmdbMediaType.MOVIE,
                    title = tmdbMatch.title,
                    originalTitle = tmdbMatch.originalTitle,
                    posterUrl = tmdbMatch.posterUrl,
                    backdropUrl = tmdbMatch.backdropUrl,
                    releaseYear = tmdbMatch.year,
                    rating = tmdbMatch.rating,
                    genreIds = tmdbMatch.genreIds,
                    overview = tmdbMatch.overview,
                    sources = normalized,
                    checkedProviderIds = setOf(cfg.id),
                )
                if (rec.status == AvailabilityStatus.AVAILABLE) available++
            } else {
                val firstEp = details?.episodes?.firstOrNull { it.url.isNotBlank() }
                if (firstEp != null) {
                    val rawSources = runCatching { provider.getSources(firstEp.url) }.getOrNull()?.getOrNull().orEmpty()
                    val normalized = rawSources.mapIndexed { idx, src ->
                        toNormalizedJar(cfg, "${item.url}:${firstEp.seasonNumber}:${firstEp.episodeNumber}", idx, src.name, src.quality, src.url, src.headers)
                    }
                    val rec = indexStore.upsertFromSources(
                        tmdbId = tmdbMatch.tmdbId,
                        mediaType = TmdbMediaType.TV,
                        title = tmdbMatch.title,
                        originalTitle = tmdbMatch.originalTitle,
                        posterUrl = tmdbMatch.posterUrl,
                        backdropUrl = tmdbMatch.backdropUrl,
                        releaseYear = tmdbMatch.year,
                        rating = tmdbMatch.rating,
                        genreIds = tmdbMatch.genreIds,
                        overview = tmdbMatch.overview,
                        sources = normalized,
                        checkedProviderIds = setOf(cfg.id),
                        seasonNumber = firstEp.seasonNumber.coerceAtLeast(1),
                        episodeNumber = firstEp.episodeNumber.coerceAtLeast(1),
                    )
                    if (rec.status == AvailabilityStatus.AVAILABLE) available++
                }
            }
            indexStore.markProcessed(procKey)
        }
        return Triple(scanned, available, pending)
    }

    /**
     * Comprueba bajo demanda si un título TMDB tiene al menos una fuente válida en los
     * proveedores activos y actualiza el índice de disponibilidad.
     */
    suspend fun verifyAndIndexTmdbItem(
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
        forceRefresh: Boolean = false,
    ): AvailabilityRecord? = withContext(Dispatchers.IO) {
        if (mediaType != TmdbMediaType.MOVIE && mediaType != TmdbMediaType.TV) return@withContext null
        val flightKey = indexStore.key(mediaType, tmdbId)

        val activeIds = activeConfigsProvider()
            .filter { it.type == ProviderManager.TYPE_CONTENT && it.isActive }
            .map { it.id }
            .toSet()

        if (!forceRefresh) {
            indexStore.getRecord(mediaType, tmdbId)?.let { existing ->
                val age = clockMs() - existing.lastCheckedMs
                val cacheValid = if (existing.isAvailableFor(activeIds)) {
                    age < PROCESSED_TTL_MS
                } else {
                    existing.status == AvailabilityStatus.UNAVAILABLE && age < UNAVAILABLE_TTL_MS
                }
                if (cacheValid) {
                    return@withContext existing
                }
            }
        }

        val created = CompletableDeferred<AvailabilityRecord?>()
        val existing = verifyInFlight.putIfAbsent(flightKey, created)
        if (existing != null) return@withContext existing.await()

        try {
            val query = SourceQuery(
                title = title,
                tmdbId = tmdbId.toString(),
                isSeries = mediaType == TmdbMediaType.TV,
                releaseYear = releaseYear,
                originalTitle = originalTitle.takeIf { it.isNotBlank() },
            )

            val rec = if (mediaType == TmdbMediaType.MOVIE) {
                val res = searchEngine.searchMovieSources(query, forceRefresh = forceRefresh)
                if (res.sources.isEmpty() && res.reports.any { it.error != null }) {
                    created.complete(null)
                    return@withContext null
                }
                val checkedIds = res.reports.filter { it.error == null }.map { it.providerId }.toSet().ifEmpty { activeIds }
                indexStore.upsertFromSources(
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    title = title,
                    originalTitle = originalTitle,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    releaseYear = releaseYear,
                    rating = rating,
                    genreIds = genreIds,
                    overview = overview,
                    sources = res.sources,
                    checkedProviderIds = checkedIds,
                )
            } else {
                // Para series, verificar el episodio 1 de la temporada 1 (o primera temporada regular)
                val res = searchEngine.searchEpisodeSources(query, season = 1, episode = 1, forceRefresh = forceRefresh)
                if (res.sources.isEmpty() && res.reports.any { it.error != null }) {
                    created.complete(null)
                    return@withContext null
                }
                val checkedIds = res.reports.filter { it.error == null }.map { it.providerId }.toSet().ifEmpty { activeIds }
                indexStore.upsertFromSources(
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    title = title,
                    originalTitle = originalTitle,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    releaseYear = releaseYear,
                    rating = rating,
                    genreIds = genreIds,
                    overview = overview,
                    sources = res.sources,
                    checkedProviderIds = checkedIds,
                    seasonNumber = 1,
                    episodeNumber = 1,
                )
            }
            created.complete(rec)
            rec
        } catch (ce: CancellationException) {
            created.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            created.complete(null)
            null
        } finally {
            verifyInFlight.remove(flightKey, created)
        }
    }

    private data class TmdbMatchedMeta(
        val tmdbId: Int,
        val title: String,
        val originalTitle: String,
        val posterUrl: String?,
        val backdropUrl: String?,
        val year: Int?,
        val rating: Double,
        val genreIds: List<Int>,
        val overview: String,
    )

    private suspend fun matchToTmdb(
        title: String,
        isSeries: Boolean,
        releaseYear: Int?,
        knownTmdbId: Int?,
    ): TmdbMatchedMeta? {
        if (knownTmdbId != null && knownTmdbId > 0) {
            if (!isSeries) {
                tmdb.getMovieDetails(knownTmdbId).getOrNull()?.let { d ->
                    return TmdbMatchedMeta(
                        tmdbId = d.tmdbId,
                        title = d.title,
                        originalTitle = d.originalTitle,
                        posterUrl = d.posterUrl,
                        backdropUrl = d.backdropUrl,
                        year = d.year,
                        rating = d.rating,
                        genreIds = d.genres.map { it.id },
                        overview = d.overview,
                    )
                }
            } else {
                tmdb.getTvDetails(knownTmdbId).getOrNull()?.let { d ->
                    return TmdbMatchedMeta(
                        tmdbId = d.tmdbId,
                        title = d.title,
                        originalTitle = d.originalTitle,
                        posterUrl = d.posterUrl,
                        backdropUrl = d.backdropUrl,
                        year = d.year,
                        rating = d.rating,
                        genreIds = d.genres.map { it.id },
                        overview = d.overview,
                    )
                }
            }
        }

        val clean = title.trim()
        if (clean.isBlank()) return null

        return if (!isSeries) {
            val res = tmdb.searchMovies(clean, page = 1, year = releaseYear).getOrNull()
                ?: tmdb.searchMovies(clean, page = 1).getOrNull()
                ?: return null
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
                tmdbId = knownTmdbId,
                title = clean,
                isSeries = false,
                releaseYear = releaseYear,
                candidates = candidates,
            )
            val chosen = best?.id?.toIntOrNull()?.let { id -> res.items.firstOrNull { it.tmdbId == id } }
                ?: res.items.firstOrNull { m ->
                    StrictTitleMatcher.selectBest(
                        tmdbId = knownTmdbId,
                        title = clean,
                        isSeries = false,
                        releaseYear = releaseYear,
                        candidates = listOf(
                            StrictTitleMatcher.Candidate(
                                id = m.tmdbId.toString(),
                                title = m.originalTitle.ifBlank { m.title },
                                isSeries = false,
                                year = m.year,
                                tmdbId = m.tmdbId,
                            )
                        ),
                    ).first != null
                }
                ?: return null
            chosen.toMeta()
        } else {
            val res = tmdb.searchTv(clean, page = 1, year = releaseYear).getOrNull()
                ?: tmdb.searchTv(clean, page = 1).getOrNull()
                ?: return null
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
                tmdbId = knownTmdbId,
                title = clean,
                isSeries = true,
                releaseYear = releaseYear,
                candidates = candidates,
            )
            val chosen = best?.id?.toIntOrNull()?.let { id -> res.items.firstOrNull { it.tmdbId == id } }
                ?: return null
            chosen.toMeta()
        }
    }

    private fun TmdbMovie.toMeta() = TmdbMatchedMeta(
        tmdbId = tmdbId,
        title = title,
        originalTitle = originalTitle,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        genreIds = genreIds,
        overview = overview,
    )

    private fun TmdbTvShow.toMeta() = TmdbMatchedMeta(
        tmdbId = tmdbId,
        title = title,
        originalTitle = originalTitle,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        genreIds = genreIds,
        overview = overview,
    )

    private fun toNormalizedJar(
        cfg: ProviderConfig,
        contentId: String,
        index: Int,
        serverName: String,
        quality: String,
        url: String,
        headers: Map<String, String>,
    ): NormalizedSource {
        val fmt = WordPressSourceAdapter.detectFormat(
            url,
            if (IframeStreamExtractor.isDirectStreamUrl(url)) "direct" else "embed",
        )
        val isDirect = fmt != MediaFormat.EMBED && fmt != MediaFormat.YOUTUBE
        return NormalizedSource(
            id = "${cfg.id}:$contentId:$index:${url.hashCode()}",
            providerId = cfg.id,
            providerName = cfg.name,
            contentId = contentId,
            sourceId = "${cfg.id}_$index",
            serverName = serverName.ifBlank { "Servidor ${index + 1}" },
            quality = quality,
            url = url,
            mediaFormat = fmt,
            headers = headers,
            availability = if (isDirect) SourceAvailability.AVAILABLE else SourceAvailability.NEEDS_RESOLUTION,
            priority = cfg.priority,
        )
    }
}
