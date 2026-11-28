package app.plainoss.suntracker.ui.charts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScrubMathTest {
    @Test
    fun snapsOnlyWithinTheWindow() {
        val targets = listOf(1_000L, 5_000L)
        assertEquals(1_000L, ScrubMath.snap(1_200L, targets, windowMillis = 300L))
        assertEquals(2_000L, ScrubMath.snap(2_000L, targets, windowMillis = 300L))
        assertEquals(5_000L, ScrubMath.snap(4_800L, targets, windowMillis = 300L))
    }

    @Test
    fun detectsPassingAnEvent() {
        val targets = listOf(1_000L)
        assertTrue(ScrubMath.crossesAny(900L, 1_100L, targets))
        assertTrue(ScrubMath.crossesAny(1_100L, 900L, targets))
        assertTrue(ScrubMath.crossesAny(900L, 1_000L, targets))
        assertFalse(ScrubMath.crossesAny(1_000L, 1_100L, targets))
        assertFalse(ScrubMath.crossesAny(1_100L, 1_200L, targets))
    }

}
