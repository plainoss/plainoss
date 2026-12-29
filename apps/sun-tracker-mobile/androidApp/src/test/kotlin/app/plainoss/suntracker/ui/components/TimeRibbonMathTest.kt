package app.plainoss.suntracker.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class TimeRibbonMathTest {
    @Test
    fun narrowOrUnmeasuredWidthDoesNotProduceHugeScale() {
        assertEquals(0f, TimeRibbonMath.millisPerPx(0f, 10f, 3_600_000L))
        assertEquals(0f, TimeRibbonMath.millisPerPx(1f, 10f, 3_600_000L))
        assertEquals(0f, TimeRibbonMath.millisPerPx(-5f, 10f, 3_600_000L))
    }

    @Test
    fun laidOutWidthComputesExpectedMillisPerPx() {
        assertEquals(36_000f, TimeRibbonMath.millisPerPx(1_000f, 10f, 3_600_000L))
    }
}
