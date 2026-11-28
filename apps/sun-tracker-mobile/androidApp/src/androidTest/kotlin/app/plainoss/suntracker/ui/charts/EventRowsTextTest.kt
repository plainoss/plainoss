package app.plainoss.suntracker.ui.charts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The event list's wording, read from the English string resources. */
@RunWith(AndroidJUnit4::class)
class EventRowsTextTest {
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @Test
    fun detailsDescribeAltitudeAndPhaseLength() {
        val day = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val byKey = EventRows.build(day) { SolarCalculator.position(it, 48.1374, 11.5755).azimuth }.associateBy { it.key }
        assertEquals("Sun at −18°", byKey.getValue("AstronomicalDawn").detail.text(resources))
        assertTrue(byKey.getValue("CivilDawn").detail.text(resources).startsWith("Sun at −6° · blue hour "))
        assertTrue(byKey.getValue("GoldenHourEveningStart").detail.text(resources).startsWith("Sun at 6° · golden hour "))
        assertTrue(byKey.getValue("Sunrise").detail.text(resources).startsWith("On the horizon, "))
        assertTrue(byKey.getValue(EventRows.NOON_KEY).detail.text(resources).startsWith("Highest at "))
        assertEquals("Solar noon", byKey.getValue(EventRows.NOON_KEY).name(resources))
        assertEquals("Civil dawn", byKey.getValue("CivilDawn").name(resources))
    }

    @Test
    fun missingAndUnknownDetails() {
        assertEquals("Doesn't happen today at this latitude", EventDetail.Missing.text(resources))
        assertEquals("Sun on the horizon", EventDetail.Horizon(null).text(resources))
        assertEquals("Sun at 6° · golden hour 1 h 5 min", EventDetail.Altitude(6.0, SunPhase.GoldenHour, 65 * 60_000L).text(resources))
    }

    @Test
    fun relativeLabels() {
        assertEquals("in less than a minute", relativeLabel(resources, 30_000L))
        assertEquals("in 1 h 12 min", relativeLabel(resources, 72 * 60_000L))
        assertEquals("in 5 min", relativeLabel(resources, 5 * 60_000L))
    }
}
