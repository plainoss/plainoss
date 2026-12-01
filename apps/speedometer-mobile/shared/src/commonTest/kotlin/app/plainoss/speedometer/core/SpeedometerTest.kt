package app.plainoss.speedometer.core

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeedometerTest {
    @Test
    fun computesCorrectly() {
        assertEquals(42.0, computeSpeedometer(42.0))
    }
}
