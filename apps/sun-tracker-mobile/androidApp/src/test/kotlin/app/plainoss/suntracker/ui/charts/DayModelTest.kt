package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.PolarCondition
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DayModelTest {
    private val munich = Place("Munich", "Test", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val tromso = Place("Tromsø", "Test", GeoPoint(69.6492, 18.9553), "Europe/Oslo")

    @Test
    fun phaseSpansCoverTheClockFromMidnightToMidnight() {
        val model = DayModel(munich, LocalDate(2026, 11, 28))
        assertEquals(0f, model.spans.first().start)
        assertEquals(MINUTES_PER_DAY, model.spans.last().end)
        assertEquals(SunPhase.Night, model.spans.first().phase)
        assertTrue(model.spans.any { it.phase == SunPhase.Daylight })
        assertEquals(3, model.snapTargets.size)
    }

    @Test
    fun altitudeCurveIsOneStrokeOnOrdinaryDays() {
        val model = DayModel(munich, LocalDate(2026, 11, 28))
        assertEquals(1, curveSegments(model.altitude).size)
        assertEquals(30.0, model.altitudeTop)
    }

    @Test
    fun altitudeCurveBreaksAtTheDstChange() {
        val autumn = DayModel(munich, LocalDate(2026, 10, 25))
        val segments = curveSegments(autumn.altitude)
        assertEquals(2, segments.size)
        assertTrue(segments.all { s -> s.zipWithNext().all { (a, b) -> b.minute > a.minute } })
        assertEquals(2, curveSegments(DayModel(munich, LocalDate(2026, 3, 29)).altitude).size)
    }

    @Test
    fun polarNightHasNoDaylight() {
        val model = DayModel(tromso, LocalDate(2026, 12, 15))
        assertEquals(PolarCondition.PolarNight, model.day.polar)
        assertTrue(model.spans.none { it.phase == SunPhase.Daylight })
        assertEquals(0L, model.day.dayLengthMillis)
    }
}
