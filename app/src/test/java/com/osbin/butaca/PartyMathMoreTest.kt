package com.osbin.butaca

import com.osbin.butaca.data.party.PartyMath
import com.osbin.butaca.data.party.PartyState
import org.junit.Test

class PartyMathMoreTest {
    private fun st(playing: Boolean, pos: Long, at: Long, speed: Float = 1f) = PartyState(playing, pos, at, speed, "x")

    @Test fun nextHostIsOldestOther() {
        val ms = listOf(
            com.osbin.butaca.data.party.PartyMember("host", "H", 1),
            com.osbin.butaca.data.party.PartyMember("b", "B", 30),
            com.osbin.butaca.data.party.PartyMember("a", "A", 20),
        )
        org.junit.Assert.assertEquals("a", PartyMath.pickNextHost(ms, "host")?.uid)
        org.junit.Assert.assertNull(PartyMath.pickNextHost(ms.take(1), "host"))
    }

    @Test fun describesChanges() {
        val prev = st(true, 60_000, 1_000_000)
        org.junit.Assert.assertEquals("⏸ Ana pausó en 1:05", PartyMath.describeChange(prev, st(false, 65_000, 1_005_000), "Ana", 1_005_000))
        org.junit.Assert.assertEquals("▶ Ana reanudó", PartyMath.describeChange(st(false, 10_000, 0), st(true, 10_000, 5_000), "Ana", 5_000))
        // seguir reproduciendo normal no es un salto
        org.junit.Assert.assertNull(PartyMath.describeChange(prev, st(true, 70_000, 1_010_000), "Ana", 1_010_000))
        org.junit.Assert.assertEquals("⏩ Ana saltó a 5:00", PartyMath.describeChange(prev, st(true, 300_000, 1_010_000), "Ana", 1_010_000))
        org.junit.Assert.assertEquals("⏪ Ana saltó a 0:10", PartyMath.describeChange(prev, st(true, 10_000, 1_010_000), "Ana", 1_010_000))
        org.junit.Assert.assertEquals("⚡ Ana puso velocidad 1.5x", PartyMath.describeChange(prev, st(true, 60_000, 1_000_000, 1.5f), "Ana", 1_000_000))
        org.junit.Assert.assertNull(PartyMath.describeChange(null, prev, "Ana", 0))
    }

    @Test fun clock() {
        org.junit.Assert.assertEquals("1:02:03", PartyMath.formatClock(3_723_000))
        org.junit.Assert.assertEquals("0:09", PartyMath.formatClock(9_400))
    }
}
