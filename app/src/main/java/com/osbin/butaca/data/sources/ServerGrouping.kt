package com.osbin.butaca.data.sources

import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.Playable
import java.net.URI

data class ServerGroupKey(
    val serverIdentity: String,
    val serverDisplayName: String,
    val language: String,
    val contentType: String,
)

data class ServerGroup(
    val key: ServerGroupKey,
    val sources: List<NormalizedSource>,
) {
    val bestPriority: Int get() = sources.minOfOrNull { it.priority } ?: Int.MAX_VALUE
}

enum class LinkCheckStatus {
    PENDING,
    CHECKING,
    HLS_AVAILABLE,
    DIRECT_AVAILABLE,
    WEBVIEW_READY,
    VERIFICATION_REQUIRED,
    EXPIRED,
    ERROR,
}

data class LinkItemState(
    val index: Int,
    val source: NormalizedSource,
    val status: LinkCheckStatus = LinkCheckStatus.PENDING,
    val message: String? = null,
    val playable: Playable? = null,
)

data class ServerSelectionRequest(
    val title: String,
    val subtitle: String = "",
    val watchKey: String,
    val contentType: String, // "pelicula" | "serie"
    val query: SourceQuery,
    val season: Int? = null,
    val episode: Int? = null,
    val initialSources: List<NormalizedSource> = emptyList(),
    val continueMetaTemplate: ContinueWatchingMeta? = null,
    val forDownload: Boolean = false,
    val posterUrl: String = "",
)

data class ServerLinksRequest(
    val title: String,
    val subtitle: String = "",
    val watchKey: String,
    val group: ServerGroup,
    val allSources: List<NormalizedSource>,
    val continueMetaTemplate: ContinueWatchingMeta? = null,
    val forDownload: Boolean = false,
    val posterUrl: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
)

/**
 * Agrupa fuentes normalizadas por servidor e idioma sin perder URLs, proveedores ni metadatos.
 * - Fuentes del mismo servicio (p. ej. VOE) provenientes de distintos proveedores se agrupan juntas.
 * - Servidores desconocidos o genéricos no se mezclan si pertenecen a hosts diferentes.
 * - Idiomas vacíos se etiquetan como "Idioma desconocido" sin inventar valores.
 */
object ServerGrouper {

    const val UNKNOWN_LANGUAGE = "Idioma desconocido"

    fun resolveLanguage(rawLanguage: String): String {
        val norm = ServerNameNormalizer.normalizeLanguage(rawLanguage)
        return norm.ifBlank { UNKNOWN_LANGUAGE }
    }

    internal fun resolveServerIdentity(source: NormalizedSource): Pair<String, String> {
        val display = ServerNameNormalizer.normalizeServerName(
            rawServerName = source.serverName,
            url = source.url,
            mediaFormat = source.mediaFormat,
            fallbackIndex = 1,
        )
        val host = runCatching { URI(source.url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
        val isGeneric = display.startsWith("Servidor", ignoreCase = true) ||
            display.startsWith("Directo", ignoreCase = true) ||
            display.startsWith("Opción", ignoreCase = true) ||
            display.startsWith("Opcion", ignoreCase = true)
        val identity = if (isGeneric) {
            // No agrupar servidores genéricos distintos solo por tener un nombre parecido
            if (host.isNotBlank()) "generic:$host:$display" else "generic:${source.providerId}:${source.id}"
        } else {
            "known:${display.lowercase()}"
        }
        return identity to display
    }

    fun groupSources(
        sources: List<NormalizedSource>,
        contentType: String = "",
        liveOutcomes: Map<String, ExtractionOutcomeKind> = emptyMap(),
    ): List<ServerGroup> {
        if (sources.isEmpty()) return emptyList()

        // Deduplicar URLs exactas conservando la de mayor prioridad
        val deduped = sources
            .filter { it.url.isNotBlank() }
            .sortedBy { it.priority }
            .distinctBy { it.url.trim().trimEnd('/').lowercase() }

        val prioritized = SourcePrioritizer.sortSources(deduped, liveOutcomes)
        val buckets = LinkedHashMap<ServerGroupKey, MutableList<NormalizedSource>>()

        for (src in prioritized) {
            val (identity, display) = resolveServerIdentity(src)
            val lang = resolveLanguage(src.language)
            val key = ServerGroupKey(
                serverIdentity = identity,
                serverDisplayName = display,
                language = lang,
                contentType = contentType.trim().lowercase(),
            )
            buckets.getOrPut(key) { mutableListOf() }.add(src)
        }

        return buckets.entries.map { (key, list) ->
            ServerGroup(key = key, sources = list)
        }.sortedWith(
            compareBy<ServerGroup>(
                { SourcePrioritizer.classify(it.sources.first(), liveOutcomes).rank },
                { it.bestPriority },
                { it.key.serverDisplayName },
                { it.key.language },
            )
        )
    }
}
