package com.osbin.butaca.data

import android.content.Context
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbImageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class TmdbArtwork(
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
)

@Serializable
private data class TmdbDetailDto(
    val title: String? = null,
    val name: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
)

@Serializable
private data class TmdbSearchRespDto(val results: List<TmdbSearchItemDto> = emptyList())

@Serializable
private data class TmdbSearchItemDto(
    val id: Int = 0,
    val title: String? = null,
    val name: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
)

/**
 * Resuelve el póster y fondo oficiales en TMDB (portado de Nexus) para corregir
 * pósters desfasados en detalles de proveedores.
 */
class TmdbEnricher(
    private val context: Context,
    private val config: TmdbConfig = TmdbConfig.fromBuildConfig(),
) {
    private val cache = ConcurrentHashMap<String, TmdbArtwork>()

    suspend fun findArtwork(
        tmdbId: String?,
        title: String,
        isSeries: Boolean,
        releaseDate: String? = null,
    ): TmdbArtwork? = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext null
        val cleanId = tmdbId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
        val cacheKey = "${isSeries}:${cleanId ?: title.lowercase()}"
        cache[cacheKey]?.let { return@withContext it }

        val client = Net.client(context)
        val kind = if (isSeries) "tv" else "movie"
        val baseUrl = config.baseUrl.trimEnd('/') + "/"
        val keyParam = if (config.mode == TmdbConnectionMode.DIRECT && config.apiKey.isNotBlank()) {
            "&api_key=${config.apiKey}"
        } else ""

        // 1. Búsqueda directa por TMDB ID si el proveedor lo incluye
        if (cleanId != null) {
            runCatching {
                val url = "${baseUrl}$kind/$cleanId?language=${config.language}$keyParam"
                val req = Request.Builder().url(url).apply {
                    if (config.mode == TmdbConnectionMode.DIRECT && config.readAccessToken.isNotBlank()) {
                        header("Authorization", "Bearer ${config.readAccessToken}")
                    }
                }.build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string() ?: return@use null
                        val dto = ButacaApi.json.decodeFromString(TmdbDetailDto.serializer(), body)
                        val art = TmdbArtwork(
                            posterUrl = TmdbImageHelper.posterUrl(dto.posterPath),
                            backdropUrl = TmdbImageHelper.backdropUrl(dto.backdropPath),
                        )
                        if (art.posterUrl != null || art.backdropUrl != null) {
                            cache[cacheKey] = art
                            return@withContext art
                        }
                    }
                }
            }
        }

        // 2. Búsqueda por título limpio y año opcional
        val yearRegex = Regex("""(?<!\d)(19\d{2}|20\d{2})(?!\d)""")
        val year = yearRegex.find(releaseDate.orEmpty())?.groupValues?.get(1)
            ?: yearRegex.find(title)?.groupValues?.get(1)
        val cleanTitle = title
            .replace(yearRegex, "")
            .replace(Regex("""(?i)\(|\)|latino|castellano|subtitulado|hd|4k"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanTitle.isBlank()) return@withContext null

        runCatching {
            val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
            val yearParam = if (year != null) {
                if (isSeries) "&first_air_date_year=$year" else "&primary_release_year=$year"
            } else ""
            val url = "${baseUrl}search/$kind?query=$encoded&language=${config.language}$yearParam$keyParam"
            val req = Request.Builder().url(url).apply {
                if (config.mode == TmdbConnectionMode.DIRECT && config.readAccessToken.isNotBlank()) {
                    header("Authorization", "Bearer ${config.readAccessToken}")
                }
            }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val parsed = ButacaApi.json.decodeFromString(TmdbSearchRespDto.serializer(), body)
                val match = parsed.results.firstOrNull { r ->
                    (r.title ?: r.name).equals(cleanTitle, ignoreCase = true)
                } ?: parsed.results.firstOrNull() ?: return@withContext null
                val art = TmdbArtwork(
                    posterUrl = TmdbImageHelper.posterUrl(match.posterPath),
                    backdropUrl = TmdbImageHelper.backdropUrl(match.backdropPath),
                )
                if (art.posterUrl != null || art.backdropUrl != null) {
                    cache[cacheKey] = art
                    return@withContext art
                }
            }
        }
        null
    }
}
