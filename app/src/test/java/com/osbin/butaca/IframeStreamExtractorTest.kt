package com.osbin.butaca

import androidx.media3.common.MimeTypes
import com.osbin.butaca.util.IframeStreamExtractor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IframeStreamExtractorTest {
    @Test
    fun rejectsAdAndPreRollUrls() {
        assertTrue(IframeStreamExtractor.isAdUrl("https://securepubads.g.doubleclick.net/pagead/ima_ppub_config"))
        assertTrue(IframeStreamExtractor.isAdUrl("https://s0.2mdn.net/instream/video.mp4"))
        assertTrue(IframeStreamExtractor.isAdVideoUrl("https://embed69.org/ads/preroll.mp4"))
        assertTrue(IframeStreamExtractor.isAdVideoUrl("https://franecki.net/assets/promo.mp4"))
        assertFalse(IframeStreamExtractor.isDirectStreamUrl("https://cdn.example.com/vast/preroll.mp4"))
        assertFalse(IframeStreamExtractor.isHlsOrDashUrl("https://cdn.example.com/hls/seg-001.ts"))
        assertFalse(IframeStreamExtractor.isCandidateForProbe("https://cdn.example.com/hls/thumb.js", allowMp4 = false))
    }

    @Test
    fun acceptsDisguisedHlsCandidates() {
        assertTrue(IframeStreamExtractor.isHlsOrDashUrl("https://cdn.example.com/stream/master.txt"))
        assertTrue(IframeStreamExtractor.isHlsOrDashUrl("https://cdn.example.com/hls2/master?t=abc"))
        assertTrue(IframeStreamExtractor.isCandidateForProbe("https://cdn.example.com/hls2/index.png?t=1", allowMp4 = false))
        assertEquals(MimeTypes.APPLICATION_M3U8, IframeStreamExtractor.inferMimeType("https://cdn.example.com/stream/master.txt"))
    }

    @Test
    fun verifyStreamCandidateConfirmsDisguisedExtM3uAndDashAndRejectsHtmlOrSmallAds() {
        val server = MockWebServer()
        server.start()
        try {
            // 1. Disguised HLS playlist on master.txt (without .m3u8 extension)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/plain")
                    .setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1200000\nchunklist.m3u8\n"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/x-mpegURL")
                    .setBody("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody(okio.Buffer().write(ByteArray(512) { 0x47 })),
            )
            val hlsUrl = server.url("/hls2/master.txt").toString()
            val hls = IframeStreamExtractor.verifyStreamCandidate(hlsUrl, "https://vsembed.com/tviy", "TestUA")
            assertNotNull(hls)
            assertEquals(MimeTypes.APPLICATION_M3U8, hls?.mimeType)

            // 2. HTML error disguised at /hls/playlist -> rejected
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/plain")
                    .setBody("<!DOCTYPE html><html><body>Access denied</body></html>"),
            )
            val htmlTrapUrl = server.url("/hls/playlist").toString()
            assertNull(IframeStreamExtractor.verifyStreamCandidate(htmlTrapUrl, "https://vsembed.com/tviy", "TestUA"))

            // 3. Small < 10MB MP4 pre-roll ad -> rejected by size check in probeHttp
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Type", "video/mp4")
                    .setHeader("Content-Range", "bytes 0-1023/2000000")
                    .setBody("ftypisom"),
            )
            val smallAdUrl = server.url("/cdn/clip.mp4").toString()
            assertNull(IframeStreamExtractor.verifyStreamCandidate(smallAdUrl, "https://vsembed.com/tviy", "TestUA"))

            // 4. Real > 10MB MP4 movie -> accepted
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Type", "video/mp4")
                    .setHeader("Content-Range", "bytes 0-1023/450000000")
                    .setBody("ftypisom"),
            )
            val realMp4Url = server.url("/files/movie.mp4").toString()
            val mp4 = IframeStreamExtractor.verifyStreamCandidate(realMp4Url, "https://dood.li/e/abc", "TestUA")
            assertNotNull(mp4)
            assertNull(mp4?.mimeType)

            // 5. DASH MPD
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/dash+xml")
                    .setBody("<?xml version=\"1.0\"?><MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"></MPD>"),
            )
            val dashUrl = server.url("/stream/manifest").toString()
            val dash = IframeStreamExtractor.verifyStreamCandidate(dashUrl, "https://vsembed.com/tviy", "TestUA")
            assertNotNull(dash)
            assertEquals(MimeTypes.APPLICATION_MPD, dash?.mimeType)

        } finally {
            server.shutdown()
        }

        val cleanRetryServer = MockWebServer()
        cleanRetryServer.start()
        try {
            // 6. CDN rejects synthetic Sec-Fetch headers with 403, succeeds on clean retry
            cleanRetryServer.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))
            cleanRetryServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/vnd.apple.mpegurl")
                    .setBody("#EXTM3U\n#EXT-X-TARGETDURATION:6\n"),
            )
            val cleanFallbackUrl = cleanRetryServer.url("/hls2/pg/03/00016/master.m3u8").toString()
            val recovered = IframeStreamExtractor.verifyStreamCandidate(
                cleanFallbackUrl,
                "https://vimeos.net/tviy",
                "TestUA",
            )
            assertNotNull(recovered)
            assertEquals(MimeTypes.APPLICATION_M3U8, recovered?.mimeType)
            assertFalse(recovered!!.headers.containsKey("Sec-Fetch-Mode"))
            val req1 = cleanRetryServer.takeRequest()
            val req2 = cleanRetryServer.takeRequest()
            assertEquals("cross-site", req1.getHeader("Sec-Fetch-Site"))
            assertNull(req2.getHeader("Sec-Fetch-Mode"))
        } finally {
            cleanRetryServer.shutdown()
        }
    }

    @Test
    fun vimeusIframeOriginAndHeaderClassificationWork() {
        assertTrue(IframeStreamExtractor.shouldSkipHeadlessExtraction("https://embed69.org/f/123"))
        assertTrue(IframeStreamExtractor.shouldSkipHeadlessExtraction("https://vimeus.net/e/123"))
        assertTrue(IframeStreamExtractor.shouldSkipHeadlessExtraction("https://vimeos.net/embed-abc.html"))
        assertFalse(IframeStreamExtractor.shouldSkipHeadlessExtraction("https://filemoon.sx/e/abc"))
        assertEquals("https://vimeus.net/", IframeStreamExtractor.iframeBaseOriginFor("https://vimeos.net/abc"))
        val headers = IframeStreamExtractor.buildHeaders(
            streamUrl = "https://p6.vimeos.zip/hls2/master.m3u8",
            referer = "https://vimeos.net/e/123",
            ua = IframeStreamExtractor.userAgentFor("https://vimeos.net/e/123"),
            requestHeaders = mapOf("accept" to "*/*", "origin" to "https://vimeos.net"),
        )
        assertEquals("*/*", headers["Accept"])
        assertEquals("https://vimeos.net", headers["Origin"])
        assertEquals("cross-site", headers["Sec-Fetch-Site"])

        val sameSiteHeaders = IframeStreamExtractor.buildHeaders(
            streamUrl = "https://p6.vimeos.net/hls2/master.m3u8",
            referer = "https://vimeos.net/e/123",
            ua = "TestUA",
        )
        assertEquals("same-site", sameSiteHeaders["Sec-Fetch-Site"])

        val unrelatedSameTld = IframeStreamExtractor.buildHeaders(
            streamUrl = "https://othercdn.net/hls2/master.m3u8",
            referer = "https://vimeos.net/e/123",
            ua = "TestUA",
        )
        assertEquals("cross-site", unrelatedSameTld["Sec-Fetch-Site"])
    }

    @Test
    fun subtitleDetectionFiltersThumbnailsAndInfersMimeAndLanguage() {
        assertTrue(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/subs/movie_es.vtt?token=1"))
        assertTrue(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/subs/track.srt#t=1"))
        assertTrue(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/subs/anime.ass"))
        assertFalse(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/thumbs/thumbnails.vtt"))
        assertFalse(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/seek/sprite.vtt?v=2"))
        assertFalse(IframeStreamExtractor.isSubtitleUrl("https://cdn.example.com/hls/storyboard.vtt"))

        assertEquals(MimeTypes.TEXT_VTT, IframeStreamExtractor.inferSubtitleMimeType("https://cdn.example.com/a.vtt?x=1"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, IframeStreamExtractor.inferSubtitleMimeType("https://cdn.example.com/a.srt"))
        assertEquals(MimeTypes.TEXT_SSA, IframeStreamExtractor.inferSubtitleMimeType("https://cdn.example.com/a.ass"))

        assertEquals("Español Latino" to "es", IframeStreamExtractor.inferSubtitleLabelAndLang("https://cdn.example.com/latino.vtt", 0))
        assertEquals("Inglés" to "en", IframeStreamExtractor.inferSubtitleLabelAndLang("https://cdn.example.com/sub_en.srt", 1))
        assertEquals("Subtítulo 3" to "es", IframeStreamExtractor.inferSubtitleLabelAndLang("https://cdn.example.com/track3.vtt", 2))
    }

    @Test
    fun fastHttpExtractFindsAndVerifiesStreamFromHtml() = kotlinx.coroutines.runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val streamUrl = server.url("/hls/master.m3u8").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/x-mpegURL")
                    .setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=900000\nseg.m3u8\n"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/x-mpegURL")
                    .setBody("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody(okio.Buffer().write(ByteArray(512) { 0x47 })),
            )
            val embedUrl = server.url("/e/demo").toString()
            val extracted = IframeStreamExtractor.tryFastHttpExtract(embedUrl) { _, _ ->
                """<html><script>var src = "$streamUrl";</script></html>"""
            }
            assertNotNull(extracted)
            assertEquals(streamUrl, extracted?.url)
            assertEquals(MimeTypes.APPLICATION_M3U8, extracted?.mimeType)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun verifiesExtensionlessDoodStreamMp4AndPreservesExactMirrorReferer() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Type", "video/mp4")
                    .setHeader("Content-Range", "bytes 0-1023/320000000")
                    .setBody("ftypisom"),
            )
            // URL sin extensión .mp4 (patrón cloudatacdn / DoodStream)
            val extensionlessUrl = server.url("/u5kj9abc123?token=xyz&expiry=1799999999").toString()
            val mirrorRef = "https://my3cloud.com/e/ww1g5o6m6e2x"
            val stream = IframeStreamExtractor.verifyStreamCandidate(
                candidateUrl = extensionlessUrl,
                referer = mirrorRef,
                ua = "TestUA",
                requestHeaders = mapOf("Sec-Fetch-Dest" to "video"),
                isDurationVerifiedMp4 = false,
            )
            assertNotNull(stream)
            assertEquals(mirrorRef, stream?.headers?.get("Referer"))
            val recorded = server.takeRequest()
            assertEquals("bytes=0-1023", recorded.getHeader("Range"))
            assertEquals(mirrorRef, recorded.getHeader("Referer"))
        } finally {
            server.shutdown()
        }
    }
}
