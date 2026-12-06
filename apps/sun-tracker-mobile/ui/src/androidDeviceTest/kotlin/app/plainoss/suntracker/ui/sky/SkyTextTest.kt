package app.plainoss.suntracker.ui.sky

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.evaluate
import app.plainoss.suntracker.ui.i18n.shortLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Sky tab's sentences, read from the English string resources. */
@RunWith(AndroidJUnit4::class)
class SkyTextTest {
    @get:Rule
    val compose = createComposeRule()

    private val berlin = "Europe/Berlin"

    private fun at(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.of(zone)).toEpochMilliseconds()

    @Test
    fun countdownWithinTheDayUsesHoursAndMinutes() {
        val from = at(berlin, 2026, 11, 28, 15, 10)
        val texts = compose.evaluate {
            listOf(
                countdownText(HorizonEvent(from + 72 * 60_000L, false), from, berlin),
                countdownText(HorizonEvent(from + 5 * 60_000L, true), from, berlin),
                countdownText(HorizonEvent(from + 30_000L, false), from, berlin),
            )
        }
        assertEquals(listOf("Sunset in 1 h 12 min", "Sunrise in 5 min", "Sunset in under a minute"), texts)
    }

    @Test
    fun countdownBeyondADayNamesTheDate() {
        val from = at(berlin, 2026, 12, 15, 12, 0)
        val event = HorizonEvent(at(berlin, 2027, 1, 15, 10, 30), true)
        val date = SunCalendar.localDate(event.epochMillis, berlin).shortLabel()
        assertEquals("Sunrise on $date", compose.evaluate { countdownText(event, from, berlin) })
    }

    @Test
    fun polarDaysSaySo() {
        val ordinary = SkyDay.compute(Fixtures.munich, LocalDate(2026, 11, 28)).today
        val polarNight = SkyDay.compute(Fixtures.tromso, LocalDate(2026, 12, 15)).today
        val midnightSun = SkyDay.compute(Fixtures.tromso, LocalDate(2026, 6, 21)).today
        val texts = compose.evaluate {
            listOf(
                polarMessage(ordinary),
                dayLengthText(ordinary),
                polarMessage(polarNight),
                dayLengthText(polarNight),
                polarMessage(midnightSun),
                dayLengthText(midnightSun),
            )
        }
        assertNull(texts[0])
        assertTrue(texts[1]!!.startsWith("8 h"))
        // Apostrophes are escaped in the resource files; they must come out plain.
        assertEquals("Sun doesn't rise today", texts[2])
        assertEquals("None, polar night", texts[3])
        assertEquals("Sun doesn't set today", texts[4])
        assertEquals("24 h, midnight sun", texts[5])
    }

    @Test
    fun describesTheSunForScreenReaders() {
        val texts = compose.evaluate {
            listOf(
                compassName(202.5),
                compassName(359.0),
                skyDescription(14.2, 202.5, SunPhase.GoldenHour),
                skyDescription(-12.6, 359.0, SunPhase.NauticalTwilight),
            )
        }
        assertEquals(
            listOf(
                "south-southwest",
                "north",
                "Sun at 14° altitude, south-southwest, golden hour",
                "Sun 13° below the horizon, north, nautical twilight",
            ),
            texts,
        )
    }
}
