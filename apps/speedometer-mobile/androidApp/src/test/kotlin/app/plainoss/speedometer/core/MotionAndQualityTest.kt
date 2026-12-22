package app.plainoss.speedometer.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MotionAndQualityTest {
    private fun MotionDetector.feed(vararg speeds: Pair<Long, Double>) =
        speeds.fold(this) { m, (t, v) -> m.update(t, v) }

    @Test
    fun startsAfterTwoFastFixes() {
        val one = MotionDetector().feed(0L to 2.0)
        assertFalse(one.moving)
        assertTrue(one.feed(1_000L to 2.0).moving)
        assertFalse(one.feed(1_000L to 1.0, 2_000L to 2.0).moving, "streak must be consecutive")
        assertFalse(MotionDetector().feed(0L to 1.4, 1_000L to 1.4).moving, "threshold is exclusive")
    }

    @Test
    fun stopsAfterFiveSlowSeconds() {
        val moving = MotionDetector(moving = true)
        val slow = moving.feed(0L to 0.5, 1_000L to 0.0, 4_999L to 0.0)
        assertTrue(slow.moving)
        assertFalse(slow.feed(5_000L to 0.0).moving)
        // A dip that recovers keeps moving and restarts the stop timer.
        val dip = moving.feed(0L to 0.0, 3_000L to 1.0, 4_000L to 0.0, 8_000L to 0.0)
        assertTrue(dip.moving)
        assertFalse(dip.feed(9_000L to 0.0).moving)
    }

    @Test
    fun hysteresisBandHoldsState() {
        assertTrue(MotionDetector(moving = true).feed(0L to 1.0, 10_000L to 1.0).moving)
        assertFalse(MotionDetector().feed(0L to 1.2, 1_000L to 1.2).moving)
    }

    @Test
    fun fixQuality() {
        assertEquals(FixQuality.Good, FixQuality.of(12.0, 6, stale = false))
        assertEquals(FixQuality.Weak, FixQuality.of(12.1, 9, stale = false))
        assertEquals(FixQuality.Weak, FixQuality.of(5.0, 5, stale = false))
        assertEquals(FixQuality.Good, FixQuality.of(5.0, null, stale = false))
        // A fix reported with 0 satellites used means the count is unknown (emulators, some chipsets).
        assertEquals(FixQuality.Good, FixQuality.of(5.0, 0, stale = false))
        assertEquals(FixQuality.Weak, FixQuality.of(20.0, 0, stale = false))
        assertEquals(FixQuality.Searching, FixQuality.of(5.0, 10, stale = true))
        assertEquals(FixQuality.Searching, FixQuality.of(null, 10, stale = false))
    }
}
