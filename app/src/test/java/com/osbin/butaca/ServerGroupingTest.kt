package com.osbin.butaca

import android.content.ContextWrapper
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ResolutionOutcome
import com.osbin.butaca.data.sources.ServerGrouper
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourceResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerGroupingTest {

    private fun src(
        id: String,
        providerId: String,
        providerName: String,
        serverName: String,
        lang: String,
        url: String,
        priority: Int,
        format: MediaFormat = MediaFormat.EMBED,
    ) = NormalizedSource(
        id = id,
        providerId = providerId,
        providerName = providerName,
        contentId = "100",
        sourceId = id,
        serverName = serverName,
        language = lang,
        url = url,
        mediaFormat = format,
        availability = if (format == MediaFormat.EMBED) SourceAvailability.NEEDS_RESOLUTION else SourceAvailability.AVAILABLE,
        priority = priority,
    )

    @Test fun groupsSameServerAcrossDifferentProvidersByLanguageAndUnknownLanguage() {
        val sources = listOf(
            src("1", "wordpress", "WordPress (Principal)", "VOE TBR", "lat", "https://voe.sx/e/a1", 1),
            src("2", "gnula", "Proveedor 1", "voe", "Latino", "https://voe.sx/e/a2", 2),
            src("3", "cuevana3", "Proveedor 2", "VOE VIP", "en", "https://voe.sx/e/a3", 3),
            src("4", "playhubmax", "Proveedor 3", "FileMoon", "", "https://filemoon.sx/e/f1", 4),
            src("5", "gnula", "Proveedor 1", "doodstream", "subtitulado", "https://dood.li/e/d1", 2),
        )

        val groups = ServerGrouper.groupSources(sources, contentType = "pelicula")
        val voeLat = groups.firstOrNull { it.key.serverDisplayName == "VOE" && it.key.language == "Latino" }
        val voeEn = groups.firstOrNull { it.key.serverDisplayName == "VOE" && it.key.language == "Inglés" }
        val filemoonUnknown = groups.firstOrNull { it.key.serverDisplayName == "FileMoon" }

        assertEquals(2, voeLat?.sources?.size)
        assertEquals(listOf("wordpress", "gnula"), voeLat?.sources?.map { it.providerId })
        assertEquals(1, voeEn?.sources?.size)
        assertEquals(ServerGrouper.UNKNOWN_LANGUAGE, filemoonUnknown?.key?.language)
    }

    @Test fun deduplicatesIdenticalUrlsAndDoesNotMergeDifferentGenericHosts() {
        val sources = listOf(
            src("wp1", "wordpress", "WordPress (Principal)", "VOE", "Latino", "https://voe.sx/e/dup/", 1),
            src("gn1", "gnula", "Proveedor 1", "VOE", "Latino", "https://voe.sx/e/dup", 2),
            src("g1", "gnula", "Proveedor 1", "Servidor", "Latino", "https://alpha-host.test/v/1", 2),
            src("g2", "cuevana3", "Proveedor 2", "Servidor", "Latino", "https://beta-host.test/v/2", 3),
        )

        val groups = ServerGrouper.groupSources(sources, contentType = "pelicula")
        val voeGroup = groups.first { it.key.serverDisplayName == "VOE" }
        assertEquals(1, voeGroup.sources.size)
        assertEquals("wordpress", voeGroup.sources.first().providerId)

        val genericGroups = groups.filter { it.key.serverDisplayName.startsWith("Servidor") }
        assertEquals(2, genericGroups.size)
    }

    @Test fun sequentialResolutionCancellationStopsPreviousCheckCleanly() = runBlocking {
        SourceResolver.clearCache()
        val ctx = ContextWrapper(null)
        val firstSrc = src("s1", "wordpress", "WordPress (Principal)", "VOE", "Latino", "https://voe.sx/e/slow1", 1)
        val secondSrc = src("s2", "gnula", "Proveedor 1", "VOE", "Latino", "https://voe.sx/e/fast2", 2)

        val job1 = async {
            SourceResolver.resolve(ctx, firstSrc, "Demo", "k1") { _, _ ->
                delay(5_000L)
                null
            }
        }
        delay(40L)
        job1.cancel()
        var wasCancelled = false
        try {
            job1.await()
        } catch (_: CancellationException) {
            wasCancelled = true
        }
        assertTrue(wasCancelled)

        val res2 = SourceResolver.resolve(ctx, secondSrc, "Demo", "k1") { _, _ -> null }
        assertTrue(res2 is ResolutionOutcome.EmbedAvailable)
    }

    @Test fun preservesWordPressExplicitLanguagesAndSeparatesVariants() {
        val wpLatino = src("w1", "wordpress", "WordPress (Principal)", "VOE", "Español Latino", "https://voe.sx/e/l1", 1)
        val wpCast = src("w2", "wordpress", "WordPress (Principal)", "VOE", "Castellano", "https://voe.sx/e/c1", 1)
        val wpIngles = src("w3", "wordpress", "WordPress (Principal)", "VOE", "English", "https://voe.sx/e/e1", 1)
        val wpSub = src("w4", "wordpress", "WordPress (Principal)", "VOE", "Subtitulado", "https://voe.sx/e/s1", 1)

        val groups = ServerGrouper.groupSources(listOf(wpLatino, wpCast, wpIngles, wpSub), contentType = "pelicula")
        val langs = groups.map { it.key.language }.toSet()

        assertEquals(setOf("Latino", "Castellano", "Inglés", "Subtitulado"), langs)
    }
}
