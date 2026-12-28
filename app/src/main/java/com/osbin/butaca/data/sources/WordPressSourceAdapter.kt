package com.osbin.butaca.data.sources

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.ServerSource
import com.osbin.butaca.data.linking.StrictTitleMatcher
import com.osbin.butaca.data.linking.TmdbMatchInput
import com.osbin.butaca.data.linking.TmdbWordPressLinker
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

class WordPressSourceAdapter(
    private val api: ButacaApi,
    override val displayName: String = "WordPress (Principal)",
    private val priorityProvider: () -> Int = { 1 },
    private val linker: TmdbWordPressLinker? = null,
) : MediaSourceAdapter {

    override val id: String = ProviderManager.ID_WORDPRESS
    override val isBuiltIn: Boolean = true

    override suspend fun checkHealth(): ProviderHealth = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        runCatching { api.config() }.fold(
            onSuccess = { cfg ->
                ProviderHealth(
                    providerId = id,
                    ok = true,
                    latencyMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L),
                    statusCode = 200,
                    message = cfg.name.ifBlank { "Conectado" },
                )
            },
            onFailure = { e ->
                val code = (e as? retrofit2.HttpException)?.code() ?: 0
                ProviderHealth(
                    providerId = id,
                    ok = false,
                    latencyMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L),
                    statusCode = code,
                    message = e.message ?: "Error de conexión",
                )
            },
        )
    }

    override suspend fun findMovieSources(query: SourceQuery): List<NormalizedSource> = withContext(Dispatchers.IO) {
        val detail = resolveDetail(query) ?: return@withContext emptyList()
        val prio = priorityProvider()
        detail.availableServers().mapIndexed { idx, srv ->
            srv.toNormalized(
                providerId = id,
                providerName = displayName,
                contentId = detail.id.toString(),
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
        val detail = resolveDetail(query) ?: return@withContext emptyList()
        val ep = detail.seasons
            .firstOrNull { it.number == season }
            ?.episodes
            ?.firstOrNull { it.number == episode }
            ?: return@withContext emptyList()
        val prio = priorityProvider()
        ep.availableServers().mapIndexed { idx, srv ->
            srv.toNormalized(
                providerId = id,
                providerName = displayName,
                contentId = "${detail.id}:$season:$episode",
                index = idx,
                priority = prio,
            )
        }
    }

    private suspend fun resolveDetail(query: SourceQuery): ItemDetail? {
        // Reutiliza ItemDetail si ya fue cargado por DetailScreen para evitar consultas HTTP duplicadas
        query.wpDetail?.let { return it }
        query.wpItemId?.takeIf { it > 0 }?.let { itemId ->
            return runCatching { api.item(itemId) }.getOrNull()
        }
        query.contentReference?.let { ref ->
            if (ref.isAutoLinked && ref.wordpressId != null && ref.wordpressId > 0) {
                return runCatching { api.item(ref.wordpressId) }.getOrNull()
            }
            if (ref.tmdbId != null && ref.tmdbId > 0) {
                return null
            }
        }
        val tmdbNumericId = query.tmdbId?.trim()?.toIntOrNull()
        if (linker != null && tmdbNumericId != null && tmdbNumericId > 0) {
            val mediaType = if (query.isSeries) TmdbMediaType.TV else TmdbMediaType.MOVIE
            val resolution = linker.resolve(
                TmdbMatchInput(
                    tmdbId = tmdbNumericId,
                    mediaType = mediaType,
                    title = query.title,
                    originalTitle = query.originalTitle,
                    releaseYear = query.releaseYear,
                )
            )
            val wpId = resolution.reference.wordpressId
            return if (resolution.reference.isAutoLinked && wpId != null && wpId > 0) {
                runCatching { api.item(wpId) }.getOrNull()
            } else {
                null
            }
        }
        val cleanTitle = query.title.trim()
        if (cleanTitle.isBlank()) return null
        val resp = runCatching { api.search(cleanTitle, page = 1) }.getOrNull() ?: return null
        val candidates = resp.items.map { item ->
            val itemIsSeries = when (item.type.trim().lowercase()) {
                "serie", "series", "tv" -> true
                "pelicula", "movie", "peliculas" -> false
                else -> null
            }
            StrictTitleMatcher.Candidate(
                id = item.id.toString(),
                title = item.title,
                isSeries = itemIsSeries,
                year = item.year.takeIf { it > 0 },
                tmdbId = item.tmdbId,
            )
        }
        val (best, _) = StrictTitleMatcher.selectBest(
            tmdbId = tmdbNumericId,
            title = cleanTitle,
            originalTitle = query.originalTitle,
            isSeries = query.isSeries,
            releaseYear = query.releaseYear,
            candidates = candidates,
        )
        val matchedId = best?.id?.toIntOrNull() ?: return null
        return runCatching { api.item(matchedId) }.getOrNull()
    }

    internal companion object {
        fun normalizeTitle(raw: String): String =
            Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        fun detectFormat(url: String, typeHint: String): MediaFormat {
            val lower = url.lowercase()
            val path = lower.substringBefore('?').substringBefore('#')
            return when {
                typeHint.equals("youtube", ignoreCase = true) ||
                    lower.contains("youtube.com") || lower.contains("youtu.be") -> MediaFormat.YOUTUBE
                path.endsWith(".m3u8") || lower.contains(".m3u8?") ||
                    path.endsWith("/master.txt") || path.endsWith("/playlist.txt") ||
                    path.endsWith("/index.txt") || lower.contains("type=m3u8") ||
                    lower.contains("format=hls") -> MediaFormat.HLS
                path.endsWith(".mpd") || lower.contains(".mpd?") -> MediaFormat.DASH
                path.endsWith(".webm") -> MediaFormat.WEBM
                path.endsWith(".mp4") || lower.contains(".mp4?") -> MediaFormat.MP4
                typeHint.equals("direct", ignoreCase = true) -> MediaFormat.MP4
                else -> MediaFormat.EMBED
            }
        }

        fun ServerSource.toNormalized(
            providerId: String,
            providerName: String,
            contentId: String,
            index: Int,
            priority: Int,
        ): NormalizedSource {
            val fmt = detectFormat(url, type)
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
                providerName = source.ifBlank { providerName },
                contentId = contentId,
                sourceId = "wp_$index",
                serverName = server.ifBlank { "Servidor ${index + 1}" },
                language = lang,
                quality = quality,
                url = url,
                mediaFormat = fmt,
                mimeType = mime,
                availability = if (isDirect) SourceAvailability.AVAILABLE else SourceAvailability.NEEDS_RESOLUTION,
                priority = priority,
            )
        }
    }
}
