package com.osbin.butaca

import com.osbin.butaca.data.sources.ExtractionOutcomeKind
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ServerPerformanceHistory
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourcePrioritizer
import com.osbin.butaca.data.sources.SourceTier
import org.junit.Assert.assertEquals
import org.junit.Test

class SourcePrioritizerTest {

    private fun src(
        id: String,
        server: String,
        url: String,
        format: MediaFormat = MediaFormat.EMBED,
        availability: SourceAvailability = SourceAvailability.NEEDS_RESOLUTION,
        priority: Int = 1,
        expiresAtMs: Long? = null,
    ) = NormalizedSource(
        id = id,
        providerId = "wp",
        providerName = "WordPress (Principal)",
        contentId = "10",
        sourceId = id,
        serverName = server,
        url = url,
        mediaFormat = format,
        availability = availability,
        priority = priority,
        expiresAtMs = expiresAtMs,
    )

    @Test fun prioritizesHlsOverMp4DashAndWebViewKeepingAllServers() {
        ServerPerformanceHistory.clear()
        val webViewSrc = src("s1", "SrvWeb", "https://host1.test/e/1")
        val mp4Src = src("s2", "SrvMp4", "https://host2.test/e/2")
        val dashSrc = src("s3", "SrvDash", "https://host3.test/e/3")
        val hlsSrc = src("s4", "Voe", "https://voe.sx/e/4")
        val expiredSrc = src("s5", "SrvExp", "https://cdn.test/a.m3u8", MediaFormat.HLS, SourceAvailability.AVAILABLE, expiresAtMs = 1000L)

        val live = mapOf(
            "s1" to ExtractionOutcomeKind.WEBVIEW_REQUIRED,
            "s2" to ExtractionOutcomeKind.MP4_DIRECT,
            "s3" to ExtractionOutcomeKind.DASH_DIRECT,
            "s4" to ExtractionOutcomeKind.HLS_DIRECT,
        )

        val sorted = SourcePrioritizer.sortSources(
            listOf(webViewSrc, expiredSrc, mp4Src, dashSrc, hlsSrc),
            liveOutcomes = live,
            nowMs = 2_000L,
        )

        assertEquals(listOf("s4", "s2", "s3", "s1", "s5"), sorted.map { it.id })
        assertEquals(SourceTier.HLS_VERIFIED, SourcePrioritizer.classify(hlsSrc, live, 2_000L))
        assertEquals(SourceTier.DIRECT_OTHER, SourcePrioritizer.classify(mp4Src, live, 2_000L))
        assertEquals(SourceTier.WEBVIEW_REQUIRED, SourcePrioritizer.classify(webViewSrc, live, 2_000L))
        assertEquals(SourceTier.FAILED_OR_EXPIRED, SourcePrioritizer.classify(expiredSrc, live, 2_000L))
    }

    @Test fun uncheckedM3u8IsNotClassifiedAsVerifiedUntilProbed() {
        ServerPerformanceHistory.clear()
        val uncheckedM3u8 = src("u1", "Directo", "https://cdn.test/master.m3u8", MediaFormat.HLS, SourceAvailability.AVAILABLE)
        val verifiedM3u8 = src("v1", "VOE", "https://voe.sx/e/1", MediaFormat.EMBED, SourceAvailability.NEEDS_RESOLUTION)
        val embed = src("e1", "StreamWish", "https://streamwish.to/e/2", MediaFormat.EMBED, SourceAvailability.NEEDS_RESOLUTION)
        val live = mapOf(
            "v1" to ExtractionOutcomeKind.HLS_DIRECT,
            "e1" to ExtractionOutcomeKind.WEBVIEW_REQUIRED,
        )
        assertEquals(SourceTier.DIRECT_UNCHECKED, SourcePrioritizer.classify(uncheckedM3u8, live))
        assertEquals(SourceTier.HLS_VERIFIED, SourcePrioritizer.classify(verifiedM3u8, live))
        val sorted = SourcePrioritizer.sortSources(listOf(embed, uncheckedM3u8, verifiedM3u8), live)
        assertEquals(listOf("v1", "u1", "e1"), sorted.map { it.id })
    }

    @Test fun expiredHistoryDoesNotLockServerAsSuccessful() {
        ServerPerformanceHistory.clear()
        val voe = src("voe1", "Voe", "https://voe.sx/e/abc")
        val t0 = 1_700_000_000_000L
        ServerPerformanceHistory.recordOutcome(voe, ExtractionOutcomeKind.HLS_DIRECT, nowMs = t0)
        assertEquals(SourceTier.HLS_VERIFIED, SourcePrioritizer.classify(voe, nowMs = t0 + 60_000L))

        // Después de 31 minutos el historial expira y vuelve a UNCHECKED
        assertEquals(SourceTier.UNCHECKED, SourcePrioritizer.classify(voe, nowMs = t0 + 31 * 60_000L))
    }
}
