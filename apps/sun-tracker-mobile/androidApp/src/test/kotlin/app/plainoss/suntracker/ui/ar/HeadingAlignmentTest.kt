package app.plainoss.suntracker.ui.ar

import kotlin.test.Test
import kotlin.test.assertEquals

class HeadingAlignmentTest {
    @Test
    fun correctsTheHeadingToTheSunsTrueAzimuth() {
        // Compass says the centre points at 200°, but the sun there is really at 229°.
        assertEquals(29.0, HeadingAlignment.offsetFor(200.0, 229.0, 0.0), 1e-9)
    }

    @Test
    fun buildsOnAnEarlierCorrection() {
        // Already corrected by +10°; the heading (with the correction) still reads 5° short.
        assertEquals(15.0, HeadingAlignment.offsetFor(224.0, 229.0, 10.0), 1e-9)
    }

    @Test
    fun takesTheShortWayRoundNorth() {
        assertEquals(-20.0, HeadingAlignment.offsetFor(10.0, 350.0, 0.0), 1e-9)
        assertEquals(20.0, HeadingAlignment.offsetFor(350.0, 10.0, 0.0), 1e-9)
        assertEquals(-170.0, HeadingAlignment.offsetFor(0.0, 180.0, 10.0), 1e-9)
    }
}
