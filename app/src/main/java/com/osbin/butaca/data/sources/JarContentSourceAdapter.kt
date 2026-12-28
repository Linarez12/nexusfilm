package com.osbin.butaca.data.sources

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.data.linking.StrictTitleMatcher
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class JarContentSourceAdapter(
    override val id: String,
    override val displayName: String,
    private val priorityProvider: () -> Int,
    private val providerLoader: suspend () -> ContentProvider?,
) : MediaSourceAdapter {

    override val isBuiltIn: Boolean = false

    private val searchCache = ConcurrentHashMap<String, List<MediaItem>>()
    private val detailsCache = ConcurrentHashMap<String, MediaDetails>()

    override suspend fun checkHealth(): ProviderHealth = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val provider = runCatching { providerLoader() }.getOrNull()
            ?: return@withContext ProviderHealth(
                providerId = id,
                ok = false,
                latencyMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L),
                message = "Módulo no cargado",
            )
        val res = runCatching { provider.getHomepage() }.getOrElse { Result.failure(it) }
        val elapsed = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
        res.fold(
            onSuccess = { items ->
                ProviderHealth(
                    providerId = id,
                    ok = items.isNotEmpty(),
                    latencyMs = elapsed,
                    statusCode = 200,
                    message = if (items.isNotEmpty()) "${items.size} títulos" else "Sin resultados",
                )
            },
            onFailure = { e ->
                ProviderHealth(
                    providerId = id,
                    ok = false,
                    latencyMs = elapsed,
                    message = e.message ?: "Error al consultar",
                )
            },
        )
    }

    override suspend fun findMovieSources(query: SourceQuery): List<NormalizedSource> = withContext(Dispatchers.IO) {
        val provider = providerLoader() ?: return@withContext emptyList()
        val matched = resolveItem(provider, query) ?: return@withContext emptyList()
        val details = loadDetails(provider, matched.url)
        if (details?.isSeries == true) return@withContext emptyList()

        // Soporta las 3 variantes reales de los JAR: episodio wrapper único (PlayHubMax), "movie:url" o url directa
        val candidates = buildList {
            val singleEp = details?.episodes?.singleOrNull()
            if (singleEp != null && singleEp.url.isNotBlank() && !details.isSeries) {
                add(singleEp.url)
            }
            add(if (matched.url.contains(":")) matched.url else "movie:${matched.url}")
            add(matched.url)
        }.distinct()

        var rawSources: List<VideoSource> = emptyList()
        for (candidate in candidates) {
            val res = runCatching { provider.getSources(candidate) }.getOrNull()?.getOrNull()
            if (!res.isNullOrEmpty()) {
                rawSources = res
                break
            }
        }
        if (rawSources.isEmpty()) return@withContext emptyList()

        val prio = priorityProvider()
        rawSources.mapIndexed { idx, src ->
            src.toNormalized(
                providerId = id,
                providerName = displayName,
                contentId = matched.url,
                index = idx,
                priority = prio,
            )
        }
    }

    override suspend fun findEpisodeSources(
        query: SourceQuery,
        season: Int,
        episode: Int,
    ): List<NormalizedSource> = withContext(Dispatchers.IO) {
        val provider = providerLoader() ?: return@withContext emptyList()
        val matched = resolveItem(provider, query.copy(isSeries = true)) ?: return@withContext emptyList()
        val details = loadDetails(provider, matched.url) ?: return@withContext emptyList()
        val ep = details.episodes.firstOrNull {
            it.seasonNumber == season && it.episodeNumber == episode
        } ?: details.episodes.firstOrNull {
            it.seasonNumber <= 1 && it.episodeNumber == episode && season == 1
        } ?: return@withContext emptyList()

        val rawSources = runCatching { provider.getSources(ep.url) }.getOrNull()?.getOrNull()
            ?: return@withContext emptyList()

        val prio = priorityProvider()
        rawSources.mapIndexed { idx, src ->
            src.toNormalized(
                providerId = id,
                providerName = displayName,
                contentId = "${matched.url}:$season:$episode",
                index = idx,
                priority = prio,
            )
        }
    }

    private suspend fun resolveItem(provider: ContentProvider, query: SourceQuery): MediaItem? {
        query.providerContentUrl?.takeIf { it.isNotBlank() }?.let { directUrl ->
            return MediaItem(
                title = query.title,
                posterUrl = "",
                url = directUrl,
                isSeries = query.isSeries,
                tmdbId = query.tmdbId,
            )
        }
        val cleanTitle = query.title.trim()
        val cleanOriginal = query.originalTitle?.trim().orEmpty()
        if (cleanTitle.isBlank() && cleanOriginal.isBlank()) return null

        val searchQueries = buildList {
            if (cleanTitle.isNotBlank()) add(cleanTitle)
            if (cleanOriginal.isNotBlank() &&
                WordPressSourceAdapter.normalizeTitle(cleanOriginal) != WordPressSourceAdapter.normalizeTitle(cleanTitle)
            ) {
                add(cleanOriginal)
            }
        }

        for (q in searchQueries) {
            val key = "$id:${WordPressSourceAdapter.normalizeTitle(q)}"
            val list = searchCache[key] ?: run {
                val fetched = runCatching { provider.search(q) }.getOrNull()?.getOrNull().orEmpty()
                if (fetched.isNotEmpty()) searchCache[key] = fetched
                fetched
            }
            if (list.isEmpty()) continue

            val matched = selectBestCandidate(list, query)
            if (matched != null) return matched
        }
        return null
    }

    private fun selectBestCandidate(
        list: List<MediaItem>,
        query: SourceQuery,
    ): MediaItem? {
        val tmdbNumeric = query.tmdbId?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        val candidates = list.mapIndexed { idx, item ->
            StrictTitleMatcher.Candidate(
                id = idx.toString(),
                title = item.title,
                isSeries = item.isSeries,
                tmdbId = item.tmdbId?.trim()?.toIntOrNull()?.takeIf { it > 0 },
            )
        }
        val (best, _) = StrictTitleMatcher.selectBest(
            tmdbId = tmdbNumeric,
            title = query.title,
            originalTitle = query.originalTitle,
            isSeries = query.isSeries,
            releaseYear = query.releaseYear,
            candidates = candidates,
        )
        val bestIdx = best?.id?.toIntOrNull() ?: return null
        return list.getOrNull(bestIdx)
    }

    private suspend fun loadDetails(provider: ContentProvider, url: String): MediaDetails? {
        detailsCache[url]?.let { return it }
        val details = runCatching { provider.getDetails(url) }.getOrNull()?.getOrNull() ?: return null
        detailsCache[url] = details
        return details
    }

    private fun VideoSource.toNormalized(
        providerId: String,
        providerName: String,
        contentId: String,
        index: Int,
        priority: Int,
    ): NormalizedSource {
        val fmt = WordPressSourceAdapter.detectFormat(url, if (IframeStreamExtractor.isDirectStreamUrl(url)) "direct" else "embed")
        val isDirect = fmt != MediaFormat.EMBED && fmt != MediaFormat.YOUTUBE
        val mime = when (fmt) {
            MediaFormat.HLS -> "application/x-mpegURL"
            MediaFormat.DASH -> "application/dash+xml"
            MediaFormat.WEBM -> "video/webm"
            MediaFormat.MP4 -> "video/mp4"
            else -> IframeStreamExtractor.inferMimeType(url)
        }
        return NormalizedSource(
            id = "$providerId:$contentId:$index:${url.hashCode()}",
            providerId = providerId,
            providerName = providerName,
            contentId = contentId,
            sourceId = "${providerId}_$index",
            serverName = name.ifBlank { "Servidor ${index + 1}" },
            quality = quality,
            url = url,
            mediaFormat = fmt,
            mimeType = mime,
            headers = headers,
            availability = if (isDirect) SourceAvailability.AVAILABLE else SourceAvailability.NEEDS_RESOLUTION,
            priority = priority,
        )
    }
}
