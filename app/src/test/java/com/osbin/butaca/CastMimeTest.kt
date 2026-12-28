package com.osbin.butaca

import com.osbin.butaca.cast.CastDiagnostics
import com.osbin.butaca.cast.CastFailureReason
import com.osbin.butaca.cast.CastLocalProxy
import com.osbin.butaca.cast.CastMime
import com.osbin.butaca.cast.CastStrategy
import com.osbin.butaca.cast.HlsPlaylistKind
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMimeTest {
    @Test fun keepsKnownMime() {
        assertEquals("application/x-mpegURL", CastMime.resolve("https://x/a", "application/x-mpegURL"))
        assertEquals("application/x-mpegURL", CastMime.resolve("https://x/a", "application/vnd.apple.mpegurl"))
        assertEquals("video/mp4", CastMime.resolve("https://x/a", "video/mp4"))
    }

    @Test fun infersFromUrl() {
        assertEquals("application/x-mpegURL", CastMime.resolve("https://x/master.m3u8?token=1", null))
        assertEquals("application/x-mpegURL", CastMime.resolve("https://vsembed.com/e/123/play-tt/265mm/master.txt", null))
        assertEquals("application/dash+xml", CastMime.resolve("https://x/a.mpd", null))
        assertEquals("video/webm", CastMime.resolve("https://x/a.webm", ""))
        assertEquals("video/mp4", CastMime.resolve("https://x/peli.mp4", "application/octet-stream"))
        assertEquals("video/mp4", CastMime.resolve("https://x/stream", null))
    }

    @Test fun onlyVttSubtitles() {
        assertEquals(
            listOf("https://s/es.vtt?x=1", "https://s/en.srt"),
            CastMime.castableSubtitles(listOf("https://s/es.vtt?x=1", "https://s/en.srt", "https://s/a.ass")),
        )
    }

    @Test fun rewritesHlsPlaylistsAndEmbeddedAttributeUris() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Lat",URI="audio/lat.m3u8"
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/key.bin"
            #EXT-X-STREAM-INF:BANDWIDTH=1200000
            720p/index.m3u8?t=1
        """.trimIndent()
        val rewritten = CastLocalProxy.rewriteM3u8(
            content = m3u8,
            baseUrl = "https://cdn.example.com/hls/master.m3u8",
            proxyPrefix = "http://192.168.1.50:8080/proxy?sid=abc&url=",
        )
        assertTrue(rewritten.contains("URI=\"http://192.168.1.50:8080/proxy?sid=abc&url=https%3A%2F%2Fcdn.example.com%2Fhls%2Faudio%2Flat.m3u8\""))
        assertTrue(rewritten.contains("URI=\"http://192.168.1.50:8080/proxy?sid=abc&url=https%3A%2F%2Fcdn.example.com%2Fkey.bin\""))
        assertTrue(rewritten.contains("http://192.168.1.50:8080/proxy?sid=abc&url=https%3A%2F%2Fcdn.example.com%2Fhls%2F720p%2Findex.m3u8%3Ft%3D1"))
    }

    @Test fun sniffsDisguisedTsAndMp4Segments() {
        assertEquals(
            "video/mp2t",
            CastLocalProxy.sniffSegmentContentType(byteArrayOf(0x47, 0x40, 0x00, 0x10), "https://cdn/seg.image", "image/png"),
        )
        assertEquals(
            "video/mp4",
            CastLocalProxy.sniffSegmentContentType(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()), "https://cdn/init.image", "image/jpeg"),
        )
        assertEquals(
            "video/mp2t",
            CastLocalProxy.sniffSegmentContentType(ByteArray(0), "https://cdn/seg.image", "image/jpeg"),
        )
    }

    @Test fun detectsFakePngPrefixBeforeTsSync() {
        val fake = ByteArray(300)
        fake[0] = 0x89.toByte()
        fake[1] = 0x50.toByte()
        fake[2] = 0x4E.toByte()
        fake[3] = 0x47.toByte()
        fake[67] = 0x47.toByte()
        fake[67 + 188] = 0x47.toByte()
        assertEquals(67, CastLocalProxy.findFakePngTsOffset(fake))
        assertEquals(0, CastLocalProxy.findFakePngTsOffset(byteArrayOf(0x47, 0x40, 0x00)))
    }

    @Test fun replacesTinyPngPlaceholderWithTsNullPacket() {
        val tinyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue(CastLocalProxy.isPurePngPlaceholder(tinyPng, 70))
        val pkt = CastLocalProxy.tsNullPacket()
        assertEquals(188 * 3, pkt.size)
        assertEquals(0x47.toByte(), pkt[0])
        assertEquals(0x47.toByte(), pkt[188])
        assertEquals(0x47.toByte(), pkt[376])
    }

    @Test fun filtersKnownPlaceholderSegmentsAndShiftsRanges() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            https://cdn.example.com/seg1.image
            #EXTINF:10.0,
            https://cdn.example.com/placeholder.image
            #EXTINF:10.0,
            https://cdn.example.com/seg3.image
            #EXT-X-ENDLIST
        """.trimIndent()
        val rewritten = CastLocalProxy.rewriteM3u8(
            content = m3u8,
            baseUrl = "https://cdn.example.com/index.txt",
            proxyPrefix = "http://192.168.1.50:8080/proxy?sid=abc&url=",
            skipUrls = setOf("https://cdn.example.com/placeholder.image"),
        )
        assertTrue(rewritten.contains("seg1.image"))
        assertTrue(!rewritten.contains("placeholder.image"))
        assertTrue(rewritten.contains("#EXT-X-DISCONTINUITY"))
        assertTrue(rewritten.contains("seg3.image"))

        assertEquals("bytes=70-1069", CastLocalProxy.shiftByteRangeHeader("bytes=0-999", 70))
        assertEquals("bytes=70-", CastLocalProxy.shiftByteRangeHeader("bytes=0-", 70))
        assertEquals("bytes 0-999/1930", CastLocalProxy.shiftContentRangeHeader("bytes 70-1069/2000", 70))
    }

    @Test fun redactsTokensAndClassifiesFailures() {
        val redacted = CastDiagnostics.redactUrl("https://cdn.example.com/master.m3u8?token=secret123&e=999&sig=abc")
        assertTrue(redacted.contains("token=***"))
        assertTrue(redacted.contains("sig=***"))
        assertTrue(!redacted.contains("secret123"))

        assertEquals(CastFailureReason.REFERER_ERROR, CastDiagnostics.classifyHttpFailure(403, emptyMap()))
        assertEquals(CastFailureReason.ACCESS_DENIED, CastDiagnostics.classifyHttpFailure(403, mapOf("Referer" to "https://x/")))
        assertEquals(CastFailureReason.TOKEN_EXPIRED, CastDiagnostics.classifyHttpFailure(410, emptyMap()))
    }

    @Test fun convertsSrtToWebVtt() {
        val srt = "1\n00:00:01,500 --> 00:00:04,200\nHola mundo\n"
        val vtt = CastLocalProxy.srtToVtt(srt)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.200"))
    }

    @Test fun endToEndProxyHandlesPublicRefererUaRedirectsMasterFmp4TsMp4AndTokens() {
        val server = MockWebServer()
        val tsData = ByteArray(188 * 2) { idx -> if (idx % 188 == 0) 0x47 else 0x11 }
        val fmp4Init = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) + ByteArray(16)
        val mp4Data = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) + ByteArray(256)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/public/master.m3u8") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                        .setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nmedia.m3u8\n")

                    path.startsWith("/public/media.m3u8") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                        .setBody("#EXTM3U\n#EXTINF:5.0,\nseg0.ts\n#EXT-X-ENDLIST\n")

                    path.startsWith("/public/seg0.ts") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "video/mp2t")
                        .setBody(okio.Buffer().write(tsData))

                    path.startsWith("/protected/master.m3u8") -> {
                        val ref = request.getHeader("Referer").orEmpty()
                        val ua = request.getHeader("User-Agent").orEmpty()
                        if (ref != "https://player.example/" || !ua.contains("CustomUA")) {
                            MockResponse().setResponseCode(403)
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                                .setBody("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"ES\",URI=\"audio.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=1500000,AUDIO=\"a\"\n720p/index.m3u8?token=tok123\n")
                        }
                    }

                    path.startsWith("/redirect/start.m3u8") -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "/fmp4/media.m3u8?token=tok999")

                    path.startsWith("/fmp4/media.m3u8") -> {
                        if (!path.contains("token=tok999")) return MockResponse().setResponseCode(401)
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                            .setBody("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4?token=tok999\"\n#EXTINF:4.0,\nseg1.m4s?token=tok999\n#EXT-X-ENDLIST\n")
                    }

                    path.startsWith("/fmp4/init.mp4") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "video/mp4")
                        .setBody(okio.Buffer().write(fmp4Init))

                    path.startsWith("/direct/movie.mp4") -> {
                        val range = request.getHeader("Range")
                        if (range == "bytes=0-15") {
                            MockResponse()
                                .setResponseCode(206)
                                .addHeader("Content-Type", "video/mp4")
                                .addHeader("Content-Range", "bytes 0-15/${mp4Data.size}")
                                .setBody(okio.Buffer().write(mp4Data.copyOfRange(0, 16)))
                        } else {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "video/mp4")
                                .setBody(okio.Buffer().write(mp4Data))
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val port = CastLocalProxy.start()
        val client = OkHttpClient()

        try {
            // 1. M3U8 público sin headers
            val pubUrl = server.url("/public/master.m3u8").toString()
            val pubDiag = CastDiagnostics.analyzeStream(pubUrl, null, emptyMap(), false)
            assertNull(pubDiag.failureReason)
            assertEquals(HlsPlaylistKind.MASTER, pubDiag.hlsKind)
            assertEquals("application/x-mpegURL", pubDiag.resolvedMime)

            // 2 y 3. M3U8 protegido con Referer + User-Agent + playlist maestra con audio alternativo
            val protUrl = server.url("/protected/master.m3u8").toString()
            val protFail = CastDiagnostics.analyzeStream(protUrl, null, emptyMap(), false)
            assertEquals(CastFailureReason.REFERER_ERROR, protFail.failureReason)

            val protHeaders = mapOf("Referer" to "https://player.example/", "User-Agent" to "CustomUA/1.0")
            val protOk = CastDiagnostics.analyzeStream(protUrl, null, protHeaders, false)
            assertNull(protOk.failureReason)
            assertTrue(protOk.hasVariants)
            assertTrue(protOk.hasAltAudio)
            assertEquals(CastStrategy.PROXY_FULL_HEADERS, protOk.strategy)

            val sidProt = CastLocalProxy.registerSession(protHeaders)
            val proxiedProt = CastLocalProxy.buildProxyUrl("127.0.0.1", port, sidProt, protUrl)
            client.newCall(Request.Builder().url(proxiedProt).get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("token%3Dtok123"))
                assertTrue(body.contains("audio.m3u8"))
            }

            // 4, 7 y 9. Redirección 302 -> fMP4 con #EXT-X-MAP y token válido preservado
            val redirUrl = server.url("/redirect/start.m3u8").toString()
            val redirDiag = CastDiagnostics.analyzeStream(redirUrl, null, emptyMap(), false)
            assertNull(redirDiag.failureReason)
            assertEquals(1, redirDiag.redirectCount)
            assertTrue(redirDiag.hasFmp4)
            assertTrue(redirDiag.finalUrl.contains("token=tok999"))

            val sidRedir = CastLocalProxy.registerSession(emptyMap())
            val proxiedRedir = CastLocalProxy.buildProxyUrl("127.0.0.1", port, sidRedir, redirDiag.finalUrl)
            client.newCall(Request.Builder().url(proxiedRedir).get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body?.string().orEmpty()
                assertTrue(body.contains("init.mp4"))
                assertTrue(body.contains("token%3Dtok999"))
            }

            // 6. Segmento TS servido con Content-Type video/mp2t
            val sidPub = CastLocalProxy.registerSession(emptyMap())
            val proxiedTs = CastLocalProxy.buildProxyUrl("127.0.0.1", port, sidPub, server.url("/public/seg0.ts").toString())
            client.newCall(Request.Builder().url(proxiedTs).get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("video/mp2t", resp.header("Content-Type"))
                assertEquals(tsData.size, resp.body?.bytes()?.size)
            }

            // 8. MP4 directo con Range 206
            val mp4Url = server.url("/direct/movie.mp4").toString()
            val mp4Diag = CastDiagnostics.analyzeStream(mp4Url, null, emptyMap(), false)
            assertNull(mp4Diag.failureReason)
            assertEquals("video/mp4", mp4Diag.resolvedMime)
            assertNotNull(mp4Diag.strategy)
            val proxiedMp4 = CastLocalProxy.buildProxyUrl("127.0.0.1", port, sidPub, mp4Url)
            client.newCall(Request.Builder().url(proxiedMp4).header("Range", "bytes=0-15").get().build()).execute().use { resp ->
                assertEquals(206, resp.code)
                assertEquals("bytes 0-15/${mp4Data.size}", resp.header("Content-Range"))
                assertEquals(16, resp.body?.bytes()?.size)
            }
        } finally {
            CastLocalProxy.stop()
            server.shutdown()
        }
    }
}
