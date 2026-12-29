package app.plainoss.speedometer.ui.gauge

import app.plainoss.speedometer.trip.SeriesPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GaugeMathTest {
    @Test
    fun dialSweepsFromLowerLeftThroughTopToLowerRight() {
        assertEquals(135f, GaugeMath.dialAngle(0f))
        assertEquals(270f, GaugeMath.dialAngle(0.5f))
        assertEquals(405f, GaugeMath.dialAngle(1f))
        // The needle may rest just past the stops, no further.
        assertEquals(GaugeMath.dialAngle(1.02f), GaugeMath.dialAngle(3f))
        assertEquals(GaugeMath.dialAngle(-0.01f), GaugeMath.dialAngle(-1f))
    }

    @Test
    fun accelIsTheSlopeOfRecentSpeeds() {
        // 10 → 14 m/s over 4 s: 1 m/s².
        val points = (0..4).map { SeriesPoint(offsetMs = 100_000L + it * 1000L, minMps = 0.0, maxMps = 0.0, meanMps = 10.0 + it) }
        assertEquals(1.0, GaugeMath.accel(points, nowMs = 104_000L)!!, 1e-9)
    }

    @Test
    fun accelNeedsThreeRecentPointsAndIsClamped() {
        val two = listOf(SeriesPoint(1000, 0.0, 0.0, 5.0), SeriesPoint(2000, 0.0, 0.0, 6.0))
        assertNull(GaugeMath.accel(two, nowMs = 2000))
        val old = (0..4).map { SeriesPoint(it * 1000L, 0.0, 0.0, it.toDouble()) }
        assertNull(GaugeMath.accel(old, nowMs = 60_000), "points outside the window are ignored")
        val wild = (0..4).map { SeriesPoint(it * 1000L, 0.0, 0.0, it * 40.0) }
        assertEquals(GaugeMath.MAX_ACCEL_MPS2, GaugeMath.accel(wild, nowMs = 4000))
    }

    @Test
    fun predictedSpeedLooksTenSecondsAheadAndNeverGoesNegative() {
        assertEquals(80.0, GaugeMath.predicted(70.0, 1.0))
        assertEquals(0.0, GaugeMath.predicted(10.0, -3.0))
    }

    @Test
    fun tapeTicksCoverTheWindowOnTheStep() {
        assertEquals(listOf(40, 45, 50, 55, 60), GaugeMath.tapeTicks(center = 50.0, halfSpan = 8.0, step = 5))
        val low = GaugeMath.tapeTicks(center = 3.0, halfSpan = 10.0, step = 2)
        assertEquals(0, low.first(), "the speed tape stops at zero")
        assertTrue(low.all { it % 2 == 0 })
        val altitude = GaugeMath.tapeTicks(center = -5.0, halfSpan = 20.0, step = 10, floor = -1000)
        assertEquals(listOf(-30, -20, -10, 0, 10, 20), altitude)
    }

    @Test
    fun headingWrapsAndTurnsTheShortWay() {
        assertEquals(350, GaugeMath.wrapDeg(-10))
        assertEquals(10, GaugeMath.wrapDeg(370))
        assertEquals(20.0, GaugeMath.shortestTurn(350.0, 10.0), 1e-9)
        assertEquals(-20.0, GaugeMath.shortestTurn(10.0, 350.0), 1e-9)
        assertEquals(0.0, GaugeMath.shortestTurn(90.0, 450.0), 1e-9)
    }
}
