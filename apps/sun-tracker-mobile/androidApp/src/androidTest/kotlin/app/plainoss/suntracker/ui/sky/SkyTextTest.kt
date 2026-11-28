package app.plainoss.suntracker.ui.sky

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.i18n.shortLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Sky tab's sentences, read from the English string resources. */
@RunWith(AndroidJUnit4::class)
class SkyTextTest {
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val berlin = "Europe/Berlin"

    private fun at(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.of(zone)).toEpochMilliseconds()

    @Test
    fun countdownWithinTheDayUsesHoursAndMinutes() {
        val from = at(berlin, 2026, 11, 28, 15, 10)
        assertEquals("Sunset in 1 h 12 min", countdownText(resources, HorizonEvent(from + 72 * 60_000L, false), from, berlin))
        assertEquals("Sunrise in 5 min", countdownText(resources, HorizonEvent(from + 5 * 60_000L, true), from, berlin))
        assertEquals("Sunset in under a minute", countdownText(resources, HorizonEvent(from + 30_000L, false), from, berlin))
    }

    @Test
    fun countdownBeyondADayNamesTheDate() {
        val from = at(berlin, 2026, 12, 15, 12, 0)
        val event = HorizonEvent(at(berlin, 2027, 1, 15, 10, 30), true)
        val date = SunCalendar.localDate(event.epochMillis, berlin).shortLabel()
        assertEquals("Sunrise on $date", countdownText(resources, event, from, berlin))
    }

    @Test
    fun polarDaysSaySo() {
        val ordinary = SkyDay.compute(Fixtures.munich, LocalDate(2026, 11, 28))
        assertNull(polarMessage(resources, ordinary.today))
        assertTrue(dayLengthText(resources, ordinary.today).startsWith("8 h"))
        val polarNight = SkyDay.compute(Fixtures.tromso, LocalDate(2026, 12, 15))
        assertEquals("Sun doesn't rise today", polarMessage(resources, polarNight.today))
        assertEquals("None, polar night", dayLengthText(resources, polarNight.today))
        val midnightSun = SkyDay.compute(Fixtures.tromso, LocalDate(2026, 6, 21))
        assertEquals("Sun doesn't set today", polarMessage(resources, midnightSun.today))
        assertEquals("24 h, midnight sun", dayLengthText(resources, midnightSun.today))
    }

    @Test
    fun describesTheSunForScreenReaders() {
        assertEquals("south-southwest", compassName(resources, 202.5))
        assertEquals("north", compassName(resources, 359.0))
        assertEquals("Sun at 14° altitude, south-southwest, golden hour", skyDescription(resources, 14.2, 202.5, SunPhase.GoldenHour))
        assertEquals("Sun 13° below the horizon, north, nautical twilight", skyDescription(resources, -12.6, 359.0, SunPhase.NauticalTwilight))
    }
}
