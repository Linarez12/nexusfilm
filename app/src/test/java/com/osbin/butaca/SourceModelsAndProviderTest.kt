package com.osbin.butaca

import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.SourceAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceModelsAndProviderTest {
    @Test fun validatesProviderIdsAndHttpsUrls() {
        assertTrue(ProviderManager.isSafeProviderId("wordpress"))
        assertTrue(ProviderManager.isSafeProviderId("gnula"))
        assertTrue(ProviderManager.isSafeProviderId("cuevana3"))
        assertTrue(ProviderManager.isSafeProviderId("playhubmax"))
        assertFalse(ProviderManager.isSafeProviderId("../evil"))
        assertFalse(ProviderManager.isSafeProviderId("a/b"))
        assertFalse(ProviderManager.isSafeProviderId(""))

        assertTrue(ProviderManager.isAllowedJarUrl("https://linarez12.github.io/app/gnula.jar"))
        assertFalse(ProviderManager.isAllowedJarUrl("http://insecure.example/a.jar"))
        assertFalse(ProviderManager.isAllowedJarUrl("file:///sdcard/a.jar"))
    }

    @Test fun normalizedSourceHelpersWork() {
        val direct = NormalizedSource(
            id = "s1",
            providerId = ProviderManager.ID_WORDPRESS,
            providerName = "WordPress",
            contentId = "101",
            sourceId = "srv1",
            serverName = "Principal",
            language = "Latino",
            quality = "1080p",
            url = "https://cdn.example/video.m3u8",
            mediaFormat = MediaFormat.HLS,
            mimeType = "application/x-mpegURL",
            expiresAtMs = 2_000_000L,
            availability = SourceAvailability.AVAILABLE,
            priority = 1,
        )
        assertTrue(direct.isDirect())
        assertFalse(direct.isExpired(nowMs = 1_000_000L))
        assertTrue(direct.isExpired(nowMs = 2_500_000L))
        assertEquals("Principal · Latino · 1080p [WordPress]", direct.displayLabel())

        val embed = direct.copy(
            mediaFormat = MediaFormat.EMBED,
            availability = SourceAvailability.NEEDS_RESOLUTION,
            quality = "Auto",
            language = "",
            providerName = "Proveedor 1",
        )
        assertFalse(embed.isDirect())
        assertEquals("Principal [Proveedor 1]", embed.displayLabel())

        val sorted = listOf(
            ProviderConfig("playhubmax", "Proveedor 3", "", priority = 4),
            ProviderConfig("wordpress", "WordPress", "", priority = 1, isBuiltIn = true, isActive = true),
            ProviderConfig("gnula", "Proveedor 1", "", priority = 2),
        ).sortedBy { it.priority }
        assertEquals(listOf("wordpress", "gnula", "playhubmax"), sorted.map { it.id })
    }
}
