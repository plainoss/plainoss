package app.plainoss.speedometer.ui.trip

import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChartScaleTest {
    @Test
    fun niceCeilRoundsUpToOneTwoTwoAndAHalfOrFive() {
        assertEquals(1.0, ChartScale.niceCeil(0.8))
        assertEquals(20.0, ChartScale.niceCeil(13.0))
        assertEquals(25.0, ChartScale.niceCeil(21.0))
        assertEquals(50.0, ChartScale.niceCeil(26.0))
        assertEquals(100.0, ChartScale.niceCeil(51.0))
        assertEquals(1.0, ChartScale.niceCeil(0.0))
    }

    @Test
    fun speedAxisFitsMaxAndLimitWithHeadroom() {
        val axis = ChartScale.speedAxis(maxSpeed = 112.0, limit = 80.0)
        assertTrue(axis.max >= 112.0 * ChartScale.HEADROOM)
        assertEquals(0.0, axis.max % axis.step, 1e-9)
        assertTrue(axis.lines.size in 3..6, "about four grid lines, got ${axis.lines}")
        assertEquals(axis.max, axis.lines.last(), 1e-9)

        val limited = ChartScale.speedAxis(maxSpeed = 30.0, limit = 100.0)
        assertTrue(limited.max >= 100.0, "the limit line stays on the chart")

        val parked = ChartScale.speedAxis(maxSpeed = 0.0, limit = null)
        assertTrue(parked.max >= 10.0)
    }

    @Test
    fun spanCoversTheLastPoint() {
        val trip = TripSummary(
            startEpochMs = 0,
            endEpochMs = 5_000,
            durationMs = 5_000,
            movingMs = 5_000,
            distanceM = 50.0,
            maxMps = 10.0,
            series = listOf(SeriesPoint(0, 1.0, 1.0, 1.0), SeriesPoint(8_000, 1.0, 1.0, 1.0)),
        )
        assertEquals(8_000, ChartScale.spanMs(trip))
        assertEquals(1_000, ChartScale.spanMs(trip.copy(endEpochMs = 0, series = emptyList())))
    }

    @Test
    fun timeTicksUseRoundSteps() {
        assertEquals(listOf(0L, 600_000L, 1_200_000L, 1_800_000L), ChartScale.timeTicks(35 * 60_000L))
        assertEquals(listOf(0L, 15_000L, 30_000L, 45_000L, 60_000L), ChartScale.timeTicks(67_000L))
        assertTrue(ChartScale.timeTicks(5 * 3_600_000L).size <= 5)
        assertEquals(listOf(0L), ChartScale.timeTicks(0))
    }
}
