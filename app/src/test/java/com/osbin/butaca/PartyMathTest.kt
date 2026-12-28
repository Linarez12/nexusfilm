package com.osbin.butaca

import com.osbin.butaca.data.party.PartyMath
import com.osbin.butaca.data.party.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyMathTest {
    @Test fun codesAreValidAndNormalize() {
        repeat(200) {
            val c = PartyMath.newCode()
            assertTrue(c, Regex("^NX-[A-Z2-9]{4}$").matches(c))
            assertEquals(c, PartyMath.normalizeCode(c))
        }
        assertEquals("NX-4K7P", PartyMath.normalizeCode("nx 4k7p"))
        assertEquals("NX-4K7P", PartyMath.normalizeCode("4k7p"))
        assertNull(PartyMath.normalizeCode("NX-4K7"))
        assertNull(PartyMath.normalizeCode("NX-4K0P")) // 0 no existe en el alfabeto
    }

    @Test fun expectedPositionWhilePlaying() {
        val st = PartyState(playing = true, pos = 60_000, at = 1_000_000, speed = 1f, by = "a")
        assertEquals(65_000, PartyMath.expectedPosition(st, 1_005_000))
        assertEquals(70_000, PartyMath.expectedPosition(st.copy(speed = 2f), 1_005_000))
        // reloj del servidor un poco atrás: nunca retrocede
        assertEquals(60_000, PartyMath.expectedPosition(st, 999_000))
        // no pasa del final
        assertEquals(62_000, PartyMath.expectedPosition(st, 1_005_000, duration = 62_000))
    }

    @Test fun expectedPositionWhilePaused() {
        val st = PartyState(playing = false, pos = 42_000, at = 1_000_000, speed = 1f, by = "a")
        assertEquals(42_000, PartyMath.expectedPosition(st, 9_999_999))
    }

    @Test fun driftAndShareable() {
        assertFalse(PartyMath.needsSeek(10_000, 10_500))
        assertTrue(PartyMath.needsSeek(10_000, 11_000))
        assertTrue(PartyMath.isShareable("direct", "123", "https://cdn.example/video.m3u8"))
        assertTrue(PartyMath.isShareable("direct", "123:1:4", "https://cdn.example/video.mp4"))
        assertTrue(PartyMath.isShareable("direct", "prov:-981234:1:2", "https://cdn.example/master.txt"))
        assertTrue(PartyMath.isShareable("direct", "anime:55213:1:10", "https://cdn.example/ep.m3u8"))
        assertTrue(PartyMath.isShareable("direct", "ext:442190"))
        assertFalse(PartyMath.isShareable("embed", "123", "https://embed69.org/f/tt123"))
        assertFalse(PartyMath.isShareable("direct", ""))
        assertFalse(PartyMath.isShareable("direct", "bad/key"))
        assertFalse(PartyMath.isShareable("direct", "123", "ftp://invalid.host/x.mp4"))
        val sanitized = PartyMath.sanitizeShareableHeaders(
            mapOf(
                "User-Agent" to "Chrome",
                "Referer" to "https://streamwish.example/",
                "Origin" to "https://streamwish.example",
                "Cookie" to "secret=123",
                "Authorization" to "Bearer abc",
            )
        )
        assertEquals(
            mapOf(
                "User-Agent" to "Chrome",
                "Referer" to "https://streamwish.example/",
                "Origin" to "https://streamwish.example",
            ),
            sanitized,
        )
        assertTrue(PartyMath.isExpired(1, 1 + 25L * 3600_000))
        assertFalse(PartyMath.isExpired(1, 1 + 3600_000))
    }
}
