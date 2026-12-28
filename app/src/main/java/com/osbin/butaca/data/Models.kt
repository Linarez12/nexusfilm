package com.osbin.butaca.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ItemSummary(
    val id: Int,
    val type: String = "",
    val title: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val quality: String = "",
    val genres: List<String> = emptyList(),
    val link: String = "",
    @SerialName("tmdb_id") val tmdbId: Int? = null,
)

@Serializable
data class ItemDetail(
    val id: Int,
    val type: String = "",
    val title: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val quality: String = "",
    val genres: List<String> = emptyList(),
    val link: String = "",
    val synopsis: String = "",
    val duration: String = "",
    val status: String = "",
    val director: String = "",
    val cast: List<String> = emptyList(),
    val trailer: String = "",
    val video: String = "",
    @SerialName("video_type") val videoType: String = "",
    val videos: List<ServerSource> = emptyList(),
    val seasons: List<Season> = emptyList(),
    val related: List<ItemSummary> = emptyList(),
    @SerialName("tmdb_id") val tmdbId: Int? = null,
) {
    fun toSummary() = ItemSummary(id, type, title, poster, backdrop, year, rating, quality, genres, link)

    fun availableServers(): List<ServerSource> {
        if (videos.isNotEmpty()) return videos.filter { it.url.isNotBlank() }
        if (video.isNotBlank()) return listOf(ServerSource(url = video, server = "Principal", type = videoType.ifBlank { "embed" }))
        return emptyList()
    }

    /** Primer video reproducible: el principal o el primer episodio */
    fun firstPlayable(): Playable? {
        val srv = availableServers().firstOrNull()
        if (srv != null) return Playable(srv.url, srv.type.ifBlank { videoType }, title, WatchKeys.movie(id))
        seasons.forEach { s ->
            s.episodes.firstOrNull { it.availableServers().isNotEmpty() }?.let { ep ->
                val epSrv = ep.availableServers().first()
                return Playable(epSrv.url, epSrv.type.ifBlank { ep.videoType }, "$title · T${s.number} E${ep.number}", WatchKeys.episode(id, s.number, ep.number))
            }
        }
        return null
    }
}

@Serializable
data class ServerSource(
    val url: String = "",
    val server: String = "",
    val lang: String = "",
    val quality: String = "",
    val type: String = "embed",
    val source: String = "",
) {
    fun label(): String = listOf(server, lang, quality).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Servidor" }
}

@Serializable
data class Season(
    val number: Int = 1,
    val title: String = "",
    val episodes: List<Episode> = emptyList(),
)

@Serializable
data class Episode(
    val number: Int = 1,
    val title: String = "",
    val video: String = "",
    @SerialName("video_type") val videoType: String = "",
    val videos: List<ServerSource> = emptyList(),
    val duration: String = "",
    val thumb: String = "",
) {
    fun availableServers(): List<ServerSource> {
        if (videos.isNotEmpty()) return videos.filter { it.url.isNotBlank() }
        if (video.isNotBlank()) return listOf(ServerSource(url = video, server = "Principal", type = videoType.ifBlank { "embed" }))
        return emptyList()
    }
}

@Serializable
data class Section(
    val title: String,
    val type: String = "",
    val genre: String = "",
    val orderby: String = "latest",
    val items: List<ItemSummary> = emptyList(),
)

@Serializable
data class HomeResponse(
    val hero: List<ItemSummary> = emptyList(),
    val top: List<ItemSummary> = emptyList(),
    val sections: List<Section> = emptyList(),
)

@Serializable
data class PagedResponse(
    val items: List<ItemSummary> = emptyList(),
    val page: Int = 1,
    @SerialName("total_pages") val totalPages: Int = 1,
    val total: Int = 0,
)

@Serializable
data class Genre(
    val id: Int,
    val name: String,
    val slug: String,
    val count: Int = 0,
    /** Cuántos títulos hay por tipo (pelicula, serie, anime). Vacío si el tema es anterior a la 1.4.1 */
    val types: Map<String, Int> = emptyMap(),
) {
    /** Títulos de este género dentro de un tipo ("" = todos) */
    fun countFor(type: String): Int = if (type.isBlank() || types.isEmpty()) count else types[type] ?: 0
}

/** Géneros que sí tienen algo en el tipo elegido, de la A a la Z */
fun List<Genre>.availableFor(type: String): List<Genre> {
    val collator = java.text.Collator.getInstance(java.util.Locale("es"))
    return filter { it.types.isEmpty() || it.countFor(type) > 0 }.sortedWith { a, b -> collator.compare(a.name, b.name) }
}

/** Buscar sin importar tildes ni mayúsculas ("accion" encuentra "Acción") */
fun List<Genre>.matching(q: String): List<Genre> {
    fun norm(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()
    val n = norm(q)
    return if (n.isEmpty()) this else filter { norm(it.name).contains(n) }
}

@Serializable
data class SiteConfig(
    val name: String = "NexusFilm",
    val description: String = "",
    val logo: String = "",
    val accent: String = "#e50914",
    @SerialName("site_url") val siteUrl: String = "",
)

/** Lo que se le pasa al reproductor */
data class Playable(
    val url: String,
    val type: String,
    val title: String,
    val key: String = "",
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<String> = emptyList(),
    val mimeType: String? = null,
    val sourceUrl: String = "",
    val continueMeta: ContinueWatchingMeta? = null,
    val resumePositionMs: Long = 0L,
    val alternativeSources: List<com.osbin.butaca.data.sources.NormalizedSource> = emptyList(),
    val skipPreExtract: Boolean = false,
)

/** Almacén ligero en memoria para pasar cabeceras y metadatos de Seguir viendo sin inflar rutas de navegación */
object NavTransferStore {
    private val playables = java.util.concurrent.ConcurrentHashMap<String, Playable>()
    private val mediaItems = java.util.concurrent.ConcurrentHashMap<String, com.linarez.nexusfilm.provider.MediaItem>()
    private val serverSelections = java.util.concurrent.ConcurrentHashMap<String, com.osbin.butaca.data.sources.ServerSelectionRequest>()
    private val serverLinks = java.util.concurrent.ConcurrentHashMap<String, com.osbin.butaca.data.sources.ServerLinksRequest>()
    private val tmdbRefs = java.util.concurrent.ConcurrentHashMap<String, com.osbin.butaca.ui.components.TmdbContentRef>()

    fun putPlayable(p: Playable): String {
        val id = java.util.UUID.randomUUID().toString()
        playables[id] = p
        if (playables.size > 30) {
            playables.keys.firstOrNull()?.let { if (it != id) playables.remove(it) }
        }
        return id
    }

    fun getPlayable(token: String?): Playable? = if (token.isNullOrBlank()) null else playables[token]

    fun putMediaItem(item: com.linarez.nexusfilm.provider.MediaItem): String {
        val id = java.util.UUID.randomUUID().toString()
        mediaItems[id] = item
        if (mediaItems.size > 30) {
            mediaItems.keys.firstOrNull()?.let { if (it != id) mediaItems.remove(it) }
        }
        return id
    }

    fun getMediaItem(token: String?): com.linarez.nexusfilm.provider.MediaItem? =
        if (token.isNullOrBlank()) null else mediaItems[token]

    fun putServerSelection(req: com.osbin.butaca.data.sources.ServerSelectionRequest): String {
        val id = java.util.UUID.randomUUID().toString()
        serverSelections[id] = req
        if (serverSelections.size > 20) {
            serverSelections.keys.firstOrNull()?.let { if (it != id) serverSelections.remove(it) }
        }
        return id
    }

    fun getServerSelection(token: String?): com.osbin.butaca.data.sources.ServerSelectionRequest? =
        if (token.isNullOrBlank()) null else serverSelections[token]

    fun putServerLinks(req: com.osbin.butaca.data.sources.ServerLinksRequest): String {
        val id = java.util.UUID.randomUUID().toString()
        serverLinks[id] = req
        if (serverLinks.size > 20) {
            serverLinks.keys.firstOrNull()?.let { if (it != id) serverLinks.remove(it) }
        }
        return id
    }

    fun getServerLinks(token: String?): com.osbin.butaca.data.sources.ServerLinksRequest? =
        if (token.isNullOrBlank()) null else serverLinks[token]

    fun putTmdbRef(ref: com.osbin.butaca.ui.components.TmdbContentRef): String {
        val id = java.util.UUID.randomUUID().toString()
        tmdbRefs[id] = ref
        if (tmdbRefs.size > 30) {
            tmdbRefs.keys.firstOrNull()?.let { if (it != id) tmdbRefs.remove(it) }
        }
        return id
    }

    fun getTmdbRef(token: String?): com.osbin.butaca.ui.components.TmdbContentRef? =
        if (token.isNullOrBlank()) null else tmdbRefs[token]
}

fun typeLabel(type: String) = when (type) {
    "pelicula" -> "Película"
    "serie" -> "Serie"
    "anime" -> "Anime"
    else -> type.replaceFirstChar { it.uppercase() }
}

@Serializable
data class ExistsResponse(val ids: List<Int> = emptyList())
