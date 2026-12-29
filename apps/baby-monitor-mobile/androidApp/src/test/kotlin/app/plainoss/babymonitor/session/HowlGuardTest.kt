package app.plainoss.babymonitor.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HowlGuardTest {
    private fun HowlGuard.tickUntil(from: Long, to: Long) { var t = from; while (t <= to) { tick(t); t += 1_000 } }

    @Test
    fun aHowlCutsTwelveDecibelsCappedAtUnity() {
        val g = HowlGuard()
        assertEquals(3f, g.apply(3f), "no cut before a howl")
        assertTrue(g.onHowl(0))
        assertEquals(12f, g.cutDb)
        assertEquals(1.5f * 0.2512f, g.apply(1.5f), 0.001f)
        assertEquals(1f, g.apply(4f) * 1.0f, 0.001f, "4 × −12 dB is 1.0, and never above the cap")
    }

    @Test
    fun holdsThenRampsBackAndForgets() {
        val g = HowlGuard()
        g.onHowl(0)
        g.tickUntil(0, 29_000)
        assertEquals(12f, g.cutDb, "held for 30 s after the howl")
        g.tick(35_000)
        assertEquals(6f, g.cutDb, 0.01f, "half way through the 10 s ramp")
        g.tick(40_000)
        assertFalse(g.active)
        assertEquals(2f, g.apply(2f))
    }

    @Test
    fun aHowlAgainCutsDeeperButNotWithinTheGrace() {
        val g = HowlGuard()
        g.onHowl(0)
        assertFalse(g.onHowl(1_500), "the old howl dying away")
        assertTrue(g.onHowl(5_000))
        assertEquals(18f, g.cutDb)
        g.tickUntil(5_000, 45_000)
        assertFalse(g.active)
        assertTrue(g.onHowl(60_000), "again within two minutes after the ramp: deeper still")
        assertEquals(24f, g.cutDb)
        repeat(5) { g.onHowl(70_000L + it * 3_000) }
        assertEquals(HowlGuard.MAX_CUT_DB, g.cutDb)
        // Long after: a new howl starts at the first cut again.
        g.tickUntil(80_000, 120_000)
        assertTrue(g.onHowl(400_000))
        assertEquals(12f, g.cutDb)
    }

    @Test
    fun restoreGivesFullSoundBackAtOnce() {
        val g = HowlGuard()
        g.onHowl(0)
        g.restore()
        assertFalse(g.active)
        assertEquals(1.5f, g.apply(1.5f))
        assertFalse(g.tick(1_000))
    }
}
