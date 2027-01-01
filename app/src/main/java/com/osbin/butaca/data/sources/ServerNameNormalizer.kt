package com.osbin.butaca.data.sources

import java.net.URI

/**
 * Normaliza los nombres visibles de servidores y proveedores para mostrar etiquetas
 * claras, cortas y profesionales sin alterar URLs, IDs ni la lógica de extracción.
 */
object ServerNameNormalizer {

    private data class KnownServer(
        val displayName: String,
        val patterns: List<String>,
    )

    private val KNOWN_SERVERS = listOf(
        KnownServer("VOE", listOf("voe", "voe.sx", "voe-network", "brittanytotalunder", "latencywriter-uplink")),
        KnownServer("StreamWish", listOf("streamwish", "wishembed", "wishfast", "sfastwish", "flaswish")),
        KnownServer("DoodStream", listOf("dood", "doodstream", "d000d", "ds2play", "my3cloud", "cloudatacdn")),
        KnownServer("FileMoon", listOf("filemoon", "moonplayer")),
        KnownServer("VidHide", listOf("vidhide", "dhtpre", "peytonepre", "ryderjet")),
        KnownServer("LuluStream", listOf("lulustream", "luluvdoo", "lulu")),
        KnownServer("Embed69", listOf("embed69")),
        KnownServer("Vimeus", listOf("vimeus", "vimeos")),
        KnownServer("YouTube", listOf("youtube", "youtu.be")),
        KnownServer("StreamTape", listOf("streamtape", "strtape")),
        KnownServer("MixDrop", listOf("mixdrop", "mdy48tn97")),
        KnownServer("FileLions", listOf("filelions", "vidhidepro", "alions")),
        KnownServer("Uqload", listOf("uqload")),
        KnownServer("Netu", listOf("netu", "hqq", "waaw")),
    )

    private val TECHNICAL_TOKENS = Regex(
        """\b(?:tbr|vip|hd|fhd|uhd|4k|1080p|720p|480p|360p|mp4|m3u8|mpd|hls|dash|embed|iframe|server|servidor|directo?)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val OPTION_LABEL_REGEX = Regex(
        """\bopc(?:ion|ión)\s*(\d+)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val GENERIC_NAMES = setOf(
        "", "principal", "default", "server", "servidor", "iframe", "embed", "player", "video", "link", "main", "auto",
    )

    fun normalizeServerName(
        rawServerName: String,
        url: String = "",
        mediaFormat: MediaFormat = MediaFormat.UNKNOWN,
        fallbackIndex: Int = 1,
    ): String {
        val raw = rawServerName.trim()
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        val combined = "$raw $host".lowercase()

        for (known in KNOWN_SERVERS) {
            if (known.patterns.any { combined.contains(it) }) {
                return known.displayName
            }
        }

        OPTION_LABEL_REGEX.find(raw)?.let { match ->
            val num = match.groupValues[1]
            return "Opción $num"
        }

        val cleaned = raw
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\.(?:m3u8|mp4|mpd|webm|mkv|txt)\b""", RegexOption.IGNORE_CASE), " ")
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(TECHNICAL_TOKENS, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (cleaned.lowercase() !in GENERIC_NAMES && cleaned.length in 2..24) {
            return cleaned.split(' ').joinToString(" ") { w ->
                w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }

        return when (mediaFormat) {
            MediaFormat.HLS -> "Directo HLS"
            MediaFormat.DASH -> "Directo DASH"
            MediaFormat.MP4, MediaFormat.WEBM -> "Servidor Directo"
            else -> "Servidor $fallbackIndex"
        }
    }

    fun normalizeLanguage(rawLang: String): String {
        val lower = java.text.Normalizer.normalize(rawLang.trim(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
        return when {
            lower.isBlank() -> ""
            lower.contains("lat") || lower == "es-mx" || lower == "es-419" -> "Latino"
            lower.contains("cast") || lower == "es-es" || lower.contains("espana") -> "Castellano"
            lower.contains("sub") || lower.contains("vose") -> "Subtitulado"
            lower == "en" || lower.contains("eng") || lower.contains("ingl") -> "Inglés"
            lower == "es" || lower.contains("espanol") || lower == "esp" -> "Español"
            else -> rawLang.trim().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    fun normalizeProviderLabel(rawProviderName: String, providerId: String = ""): String {
        val idLower = providerId.trim().lowercase()
        val raw = rawProviderName.trim()
        return when {
            idLower == "wordpress" || raw.contains("wordpress", ignoreCase = true) -> "Principal"
            raw.startsWith("Proveedor ", ignoreCase = true) -> raw.replace("Proveedor ", "Prov. ", ignoreCase = true)
            raw.isNotBlank() -> raw
            idLower == "gnula" -> "Prov. 1"
            idLower == "cuevana3" -> "Prov. 2"
            idLower == "playhubmax" -> "Prov. 3"
            else -> ""
        }
    }

    /**
     * Genera etiquetas visibles únicas para una lista de fuentes conservando el orden,
     * diferenciando visualmente el servidor del proveedor y evitando duplicados confusos.
     */
    fun formatChipLabels(sources: List<NormalizedSource>): List<String> {
        val bases = sources.mapIndexed { idx, src ->
            val srv = normalizeServerName(src.serverName, src.url, src.mediaFormat, idx + 1)
            val lang = normalizeLanguage(src.language)
            val qual = src.quality.trim().takeIf {
                it.isNotBlank() && !it.equals("Auto", true) && !srv.contains(it, true)
            }.orEmpty()
            val prov = normalizeProviderLabel(src.providerName, src.providerId)

            val main = listOf(srv, lang, qual).filter { it.isNotBlank() }.joinToString(" · ")
            if (prov.isNotBlank()) "$main · $prov" else main
        }

        val totals = bases.groupingBy { it }.eachCount()
        val seen = HashMap<String, Int>()
        return bases.map { base ->
            if ((totals[base] ?: 0) <= 1) {
                base
            } else {
                val n = (seen[base] ?: 0) + 1
                seen[base] = n
                if (n == 1) base else "$base #$n"
            }
        }
    }

    fun formatSingle(source: NormalizedSource, index: Int = 0): String {
        val srv = normalizeServerName(source.serverName, source.url, source.mediaFormat, index + 1)
        val lang = normalizeLanguage(source.language)
        val qual = source.quality.trim().takeIf {
            it.isNotBlank() && !it.equals("Auto", true) && !srv.contains(it, true)
        }.orEmpty()
        val prov = normalizeProviderLabel(source.providerName, source.providerId)
        val main = listOf(srv, lang, qual).filter { it.isNotBlank() }.joinToString(" · ")
        return if (prov.isNotBlank()) "$main · $prov" else main
    }
}
