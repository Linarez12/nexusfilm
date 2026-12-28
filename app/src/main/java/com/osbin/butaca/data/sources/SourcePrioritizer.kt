package com.osbin.butaca.data.sources

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

enum class SourceTier(val rank: Int) {
    /** 1. Prioridad máxima: HLS (.m3u8) verificado y reproducible. */
    HLS_VERIFIED(0),

    /** 2. Otras fuentes directas verificadas (MP4, DASH, WEBM). */
    DIRECT_OTHER(1),

    /** 3. Fuentes directas todavía no verificadas. */
    DIRECT_UNCHECKED(2),

    /** 4. Fuentes pendientes sin comprobación previa. */
    UNCHECKED(3),

    /** 5. Enlaces Embed que requieren WebView. */
    WEBVIEW_REQUIRED(4),

    /** 6. Enlaces que requieren verificación humana (CAPTCHA). */
    VERIFICATION_REQUIRED(5),

    /** 7. Fuentes fallidas o caducadas. */
    FAILED_OR_EXPIRED(6),
}

enum class ExtractionOutcomeKind {
    HLS_DIRECT,
    MP4_DIRECT,
    DASH_DIRECT,
    OTHER_DIRECT,
    WEBVIEW_REQUIRED,
    VERIFICATION_REQUIRED,
    FAILED_OR_EXPIRED,
}

/**
 * Historial auxiliar y actualizable de rendimiento real por host/servidor.
 * Nunca sustituye la validación real de SourceResolver/verifyStreamCandidate ni asume éxito permanente.
 */
object ServerPerformanceHistory {
    private const val HISTORY_TTL_MS = 30 * 60_000L

    data class Record(
        val kind: ExtractionOutcomeKind,
        val updatedAtMs: Long,
        val failureCount: Int = 0,
    )

    private val records = ConcurrentHashMap<String, Record>()

    fun clear() {
        records.clear()
    }

    internal fun keyFor(source: NormalizedSource): String {
        val host = runCatching { URI(source.url).host?.lowercase().orEmpty() }.getOrDefault("")
        val srv = source.serverName.trim().lowercase()
        return "${source.providerId}|$host|$srv"
    }

    fun recordOutcome(source: NormalizedSource, kind: ExtractionOutcomeKind, nowMs: Long = System.currentTimeMillis()) {
        val key = keyFor(source)
        val prev = records[key]
        val fails = if (kind == ExtractionOutcomeKind.FAILED_OR_EXPIRED) {
            (prev?.failureCount ?: 0) + 1
        } else {
            0
        }
        records[key] = Record(kind = kind, updatedAtMs = nowMs, failureCount = fails)
    }

    fun getValidRecord(source: NormalizedSource, nowMs: Long = System.currentTimeMillis()): Record? {
        val key = keyFor(source)
        val rec = records[key] ?: return null
        if (nowMs - rec.updatedAtMs > HISTORY_TTL_MS) {
            records.remove(key)
            return null
        }
        return rec
    }
}

/**
 * Clasifica y ordena servidores según resultados reales de extracción y formato Media3:
 * 1. HLS (.m3u8) verificado / extraído con éxito
 * 2. MP4 / DASH (.mpd) / WEBM directos
 * 3. Fuentes aún sin comprobar (respetando prioridad del proveedor)
 * 4. Fuentes que requieren WebView o verificación humana
 * 5. Fuentes caducadas o con errores frecuentes
 */
object SourcePrioritizer {

    fun classify(
        source: NormalizedSource,
        liveOutcomes: Map<String, ExtractionOutcomeKind> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): SourceTier {
        if (source.isExpired(nowMs)) return SourceTier.FAILED_OR_EXPIRED

        val live = liveOutcomes[source.id] ?: liveOutcomes[source.url.trim()]
        if (live != null) {
            return tierForOutcome(live)
        }

        // Si el formato viene marcado como directo desde el adaptador pero aún no fue verificado HTTP en esta sesión
        if (source.availability == SourceAvailability.AVAILABLE && source.isDirect()) {
            val hist = ServerPerformanceHistory.getValidRecord(source, nowMs)
            if (hist != null) {
                return tierForOutcome(hist.kind)
            }
            return SourceTier.DIRECT_UNCHECKED
        }

        // Historial auxiliar (si existe y no caducó)
        val hist = ServerPerformanceHistory.getValidRecord(source, nowMs)
        if (hist != null) {
            return tierForOutcome(hist.kind)
        }

        return SourceTier.UNCHECKED
    }

    private fun tierForOutcome(kind: ExtractionOutcomeKind): SourceTier = when (kind) {
        ExtractionOutcomeKind.HLS_DIRECT -> SourceTier.HLS_VERIFIED
        ExtractionOutcomeKind.MP4_DIRECT,
        ExtractionOutcomeKind.DASH_DIRECT,
        ExtractionOutcomeKind.OTHER_DIRECT -> SourceTier.DIRECT_OTHER
        ExtractionOutcomeKind.WEBVIEW_REQUIRED -> SourceTier.WEBVIEW_REQUIRED
        ExtractionOutcomeKind.VERIFICATION_REQUIRED -> SourceTier.VERIFICATION_REQUIRED
        ExtractionOutcomeKind.FAILED_OR_EXPIRED -> SourceTier.FAILED_OR_EXPIRED
    }

    fun sortSources(
        sources: List<NormalizedSource>,
        liveOutcomes: Map<String, ExtractionOutcomeKind> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<NormalizedSource> {
        return sources.withIndex().sortedWith(
            compareBy<IndexedValue<NormalizedSource>>(
                { classify(it.value, liveOutcomes, nowMs).rank },
                { it.value.priority },
                { formatSubRank(it.value, liveOutcomes[it.value.id]) },
                { it.index },
            )
        ).map { it.value }
    }

    private fun formatSubRank(source: NormalizedSource, live: ExtractionOutcomeKind?): Int {
        return when (live) {
            ExtractionOutcomeKind.HLS_DIRECT -> 0
            ExtractionOutcomeKind.MP4_DIRECT -> 1
            ExtractionOutcomeKind.DASH_DIRECT -> 2
            ExtractionOutcomeKind.OTHER_DIRECT -> 3
            else -> when (source.mediaFormat) {
                MediaFormat.HLS -> 0
                MediaFormat.MP4 -> 1
                MediaFormat.DASH -> 2
                MediaFormat.WEBM -> 3
                else -> 4
            }
        }
    }
}
