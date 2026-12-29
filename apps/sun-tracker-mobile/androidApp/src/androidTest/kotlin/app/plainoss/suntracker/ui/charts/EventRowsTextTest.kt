package app.plainoss.suntracker.ui.charts

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.ui.evaluate
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The event list's wording, read from the English string resources. */
@RunWith(AndroidJUnit4::class)
class EventRowsTextTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun detailsDescribeAltitudeAndPhaseLength() {
        val day = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val byKey = EventRows.build(day) { SolarCalculator.position(it, 48.1374, 11.5755).azimuth }.associateBy { it.key }
        val texts = compose.evaluate {
            listOf(
                byKey.getValue("AstronomicalDawn").detail.text(),
                byKey.getValue("CivilDawn").detail.text(),
                byKey.getValue("GoldenHourEveningStart").detail.text(),
                byKey.getValue("Sunrise").detail.text(),
                byKey.getValue(EventRows.NOON_KEY).detail.text(),
                byKey.getValue(EventRows.NOON_KEY).name(),
                byKey.getValue("CivilDawn").name(),
            )
        }
        assertEquals("Sun at −18°", texts[0])
        assertTrue(texts[1].startsWith("Sun at −6° · blue hour "))
        assertTrue(texts[2].startsWith("Sun at 6° · golden hour "))
        assertTrue(texts[3].startsWith("On the horizon, "))
        assertTrue(texts[4].startsWith("Highest at "))
        assertEquals("Solar noon", texts[5])
        assertEquals("Civil dawn", texts[6])
    }

    @Test
    fun missingAndUnknownDetails() {
        val texts = compose.evaluate {
            listOf(
                EventDetail.Missing.text(),
                EventDetail.Horizon(null).text(),
                EventDetail.Altitude(6.0, SunPhase.GoldenHour, 65 * 60_000L).text(),
            )
        }
        assertEquals(listOf("Doesn't happen today at this latitude", "Sun on the horizon", "Sun at 6° · golden hour 1 h 5 min"), texts)
    }

    @Test
    fun relativeLabels() {
        val texts = compose.evaluate { listOf(relativeLabel(30_000L), relativeLabel(72 * 60_000L), relativeLabel(5 * 60_000L)) }
        assertEquals(listOf("in less than a minute", "in 1 h 12 min", "in 5 min"), texts)
    }
}
