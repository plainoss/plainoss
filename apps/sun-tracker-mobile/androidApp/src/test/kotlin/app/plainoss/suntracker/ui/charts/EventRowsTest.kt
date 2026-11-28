package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunEvent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventRowsTest {
    private fun rows(day: SunDay, lat: Double, lon: Double) =
        EventRows.build(day) { SolarCalculator.position(it, lat, lon).azimuth }

    private val munichDay = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
    private val munichRows = rows(munichDay, 48.1374, 11.5755)

    @Test
    fun listsEveryEventWithNoonInTheMiddle() {
        assertEquals(13, munichRows.size)
        assertEquals(EventRows.NOON_KEY, munichRows[6].key)
        assertEquals(SunEvent.entries.map { it.name }, munichRows.filter { it.event != null }.map { it.key })
        assertTrue(munichRows.all { it.timeMillis != null })
        val times = munichRows.map { it.timeMillis!! }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun detailsDescribeAltitudeAndPhaseLength() {
        val byKey = munichRows.associateBy { it.key }
        assertEquals("Sun at −18°", byKey.getValue("AstronomicalDawn").detail)
        assertTrue(byKey.getValue("CivilDawn").detail.startsWith("Sun at −6° · blue hour "))
        assertTrue(byKey.getValue("GoldenHourEveningStart").detail.startsWith("Sun at 6° · golden hour "))
        assertTrue(byKey.getValue("Sunrise").detail.startsWith("On the horizon, "))
        assertTrue(byKey.getValue(EventRows.NOON_KEY).detail.startsWith("Highest at "))
    }

    @Test
    fun missingEventsAreExplainedOnce() {
        val day = SunCalendar.sunDay(LocalDate(2026, 12, 15), 69.6492, 18.9553, "Europe/Oslo")
        val rows = rows(day, 69.6492, 18.9553)
        val sunrise = rows.first { it.event == SunEvent.Sunrise }
        assertNull(sunrise.timeMillis)
        assertEquals(EventRows.MISSING_TEXT, sunrise.detail)
        assertEquals(1, rows.count { it.detail == EventRows.MISSING_TEXT })
        assertNotNull(rows.first { it.event == SunEvent.NauticalDawn }.timeMillis)
    }

    @Test
    fun nextEventFollowsTheSelectedTime() {
        val afternoon = LocalDateTime(2026, 11, 28, 14, 30).toInstant(TimeZone.of("Europe/Berlin")).toEpochMilliseconds()
        val next = EventRows.nextIndex(munichRows, afternoon)
        assertEquals(SunEvent.GoldenHourEveningStart, munichRows[next].event)
        assertEquals(-1, EventRows.nextIndex(munichRows, munichDay.dayEndMillis))
        assertEquals(0, EventRows.nextIndex(munichRows, munichDay.dayStartMillis))
    }

    @Test
    fun relativeLabels() {
        assertEquals("in less than a minute", relativeLabel(30_000L))
        assertEquals("in 1 h 12 min", relativeLabel(72 * 60_000L))
        assertEquals("in 5 min", relativeLabel(5 * 60_000L))
    }

    @Test
    fun degreesUseATypographicMinus() {
        assertEquals("−12°", signedDegrees(-12.0, 0))
        assertEquals("19.6°", signedDegrees(19.62, 1))
        assertEquals("0.0°", signedDegrees(-0.01, 1))
    }
}
