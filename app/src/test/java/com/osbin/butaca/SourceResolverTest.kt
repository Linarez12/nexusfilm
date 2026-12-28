package com.osbin.butaca

import android.content.Context
import android.content.ContextWrapper
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ResolutionOutcome
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourceResolver
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SourceResolverTest {
    @Test fun buildsPlayablePreservingProgressAndMetadata() {
        val src = NormalizedSource(
            id = "wp:1",
            providerId = ProviderManager.ID_WORDPRESS,
            providerName = "WordPress (Principal)",
            contentId = "42",
            sourceId = "wp_0",
            serverName = "Voe",
            language = "Latino",
            quality = "1080p",
            url = "https://voe.sx/e/abc",
            mediaFormat = MediaFormat.EMBED,
            availability = SourceAvailability.NEEDS_RESOLUTION,
            priority = 1,
        )
        val alt = src.copy(id = "gnula:1", providerId = "gnula", providerName = "Proveedor 1", url = "https://cdn.alt/movie.m3u8", mediaFormat = MediaFormat.HLS)
        val meta = ContinueWatchingMeta(
            slug = "wp:42",
            sourceKind = "wp",
            wpId = 42,
            title = "Pelicula",
            poster = "https://img/p.jpg",
            type = "pelicula",
            watchKey = "42",
        )
        val extracted = IframeStreamExtractor.ExtractedStream(
            url = "https://cdn.voe/master.m3u8",
            headers = mapOf("Referer" to "https://voe.sx/"),
            subtitles = listOf("https://cdn.voe/es.vtt"),
            mimeType = "application/x-mpegURL",
        )

        val playable = SourceResolver.toPlayable(
            source = src,
            title = "Pelicula",
            watchKey = "42",
            continueMeta = meta,
            resumePositionMs = 123_456L,
            alternatives = listOf(src, alt),
            extracted = extracted,
        )

        assertEquals("https://cdn.voe/master.m3u8", playable.url)
        assertEquals("direct", playable.type)
        assertEquals("42", playable.key)
        assertEquals(123_456L, playable.resumePositionMs)
        assertEquals("https://voe.sx/", playable.headers["Referer"])
        assertEquals(listOf("https://cdn.voe/es.vtt"), playable.subtitles)
        assertEquals(2, playable.alternativeSources.size)
        assertEquals("Voe", playable.continueMeta?.serverName)
        assertEquals("https://cdn.voe/master.m3u8", playable.continueMeta?.serverLink)
        assertTrue(playable.sourceUrl == "https://voe.sx/e/abc")
    }

    private fun dummyContext(): Context = ContextWrapper(null)

    @Test fun cachesResolvedStreamReturnsEmbedAvailableOnExtractionFailureAndRejectsExpired() = runBlocking {
        SourceResolver.clearCache()
        val ctx = dummyContext()
        val calls = AtomicInteger(0)
        val embedSrc = NormalizedSource(
            id = "wp:embed",
            providerId = ProviderManager.ID_WORDPRESS,
            providerName = "WordPress (Principal)",
            contentId = "77",
            sourceId = "wp_0",
            serverName = "Voe",
            url = "https://voe.sx/e/test77",
            mediaFormat = MediaFormat.EMBED,
            availability = SourceAvailability.NEEDS_RESOLUTION,
            priority = 1,
        )

        val first = SourceResolver.resolve(
            context = ctx,
            source = embedSrc,
            title = "Demo",
            watchKey = "77",
        ) { _, _ ->
            calls.incrementAndGet()
            IframeStreamExtractor.ExtractedStream("https://cdn.voe/ok.m3u8", mapOf("Referer" to "https://voe.sx/"))
        }
        assertTrue(first is ResolutionOutcome.Success)
        assertEquals(1, calls.get())

        val second = SourceResolver.resolve(
            context = ctx,
            source = embedSrc,
            title = "Demo",
            watchKey = "77",
        ) { _, _ ->
            calls.incrementAndGet()
            null
        }
        assertTrue(second is ResolutionOutcome.Success)
        assertEquals(1, calls.get())

        val unextractableSrc = embedSrc.copy(id = "wp:embed2", url = "https://streamwish.to/e/noextract")
        val embedCalls = AtomicInteger(0)
        val embedOnly = SourceResolver.resolve(
            context = ctx,
            source = unextractableSrc,
            title = "Demo",
            watchKey = "77",
        ) { _, _ ->
            embedCalls.incrementAndGet()
            null
        }
        assertTrue(embedOnly is ResolutionOutcome.EmbedAvailable)
        val embedPlayable = (embedOnly as ResolutionOutcome.EmbedAvailable).embedPlayable
        assertEquals("embed", embedPlayable.type)
        assertTrue(embedPlayable.skipPreExtract)
        assertFalse((first as ResolutionOutcome.Success).media.playable.skipPreExtract)

        // Segunda consulta del mismo servidor no extraíble debe usar caché corta (sin re-extraer)
        val embedCached = SourceResolver.resolve(
            context = ctx,
            source = unextractableSrc,
            title = "Demo",
            watchKey = "77",
        ) { _, _ ->
            embedCalls.incrementAndGet()
            null
        }
        assertTrue(embedCached is ResolutionOutcome.EmbedAvailable)
        assertEquals(1, embedCalls.get())

        val expiredSrc = embedSrc.copy(
            id = "wp:expired",
            url = "https://cdn.example/video.m3u8?expires=1000",
        )
        val failed = SourceResolver.resolve(
            context = ctx,
            source = expiredSrc,
            title = "Demo",
            watchKey = "77",
        )
        assertTrue(failed is ResolutionOutcome.Failed)
    }

    @Test fun cacheSeparatesEpisodesAndSupportsSelectiveInvalidation() = runBlocking {
        SourceResolver.clearCache()
        val ctx = dummyContext()
        val calls = AtomicInteger(0)
        val sharedWrapperSrc = NormalizedSource(
            id = "prov:ep",
            providerId = "gnula",
            providerName = "Proveedor 1",
            contentId = "show:1",
            sourceId = "s0",
            serverName = "Voe",
            url = "https://voe.sx/e/epwrapper",
            mediaFormat = MediaFormat.EMBED,
            availability = SourceAvailability.NEEDS_RESOLUTION,
            priority = 2,
        )
        val ep1Meta = ContinueWatchingMeta(slug = "s1e1", sourceKind = "provider", title = "Show", season = 1, episode = 1, watchKey = "s:1:1")
        val ep2Meta = ContinueWatchingMeta(slug = "s1e2", sourceKind = "provider", title = "Show", season = 1, episode = 2, watchKey = "s:1:2")

        val resEp1 = SourceResolver.resolve(ctx, sharedWrapperSrc, "Show T1E1", "s:1:1", ep1Meta) { _, _ ->
            val n = calls.incrementAndGet()
            IframeStreamExtractor.ExtractedStream("https://cdn.voe/ep$n.m3u8")
        }
        val resEp2 = SourceResolver.resolve(ctx, sharedWrapperSrc, "Show T1E2", "s:1:2", ep2Meta) { _, _ ->
            val n = calls.incrementAndGet()
            IframeStreamExtractor.ExtractedStream("https://cdn.voe/ep$n.m3u8")
        }

        assertEquals(2, calls.get())
        assertEquals("https://cdn.voe/ep1.m3u8", (resEp1 as ResolutionOutcome.Success).media.playable.url)
        assertEquals("https://cdn.voe/ep2.m3u8", (resEp2 as ResolutionOutcome.Success).media.playable.url)

        // Invalidar solo ep1 por URL de stream: ep2 debe permanecer en caché
        SourceResolver.invalidateByUrl("https://cdn.voe/ep1.m3u8")
        SourceResolver.resolve(ctx, sharedWrapperSrc, "Show T1E2", "s:1:2", ep2Meta) { _, _ ->
            calls.incrementAndGet()
            IframeStreamExtractor.ExtractedStream("https://cdn.voe/ep99.m3u8")
        }
        assertEquals(2, calls.get())

        SourceResolver.resolve(ctx, sharedWrapperSrc, "Show T1E1", "s:1:1", ep1Meta) { _, _ ->
            calls.incrementAndGet()
            IframeStreamExtractor.ExtractedStream("https://cdn.voe/ep3.m3u8")
        }
        assertEquals(3, calls.get())
    }
}
