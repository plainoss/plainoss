package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.core.PhaseSpan
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SkyDaysTest {
    private val munich = Place("Munich", "", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val tromso = Place("Tromsø", "", GeoPoint(69.6492, 18.9553), "Europe/Oslo")
    private val berlin = "Europe/Berlin"

    private fun at(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.of(zone)).toEpochMilliseconds()

    @Test
    fun countdownWithinTheDayUsesHoursAndMinutes() {
        val from = at(berlin, 2026, 11, 28, 15, 10)
        assertEquals("Sunset in 1 h 12 min", countdownText(HorizonEvent(from + 72 * 60_000L, false), from, berlin))
        assertEquals("Sunrise in 5 min", countdownText(HorizonEvent(from + 5 * 60_000L, true), from, berlin))
        assertEquals("Sunset in under a minute", countdownText(HorizonEvent(from + 30_000L, false), from, berlin))
    }

    @Test
    fun countdownBeyondADayNamesTheDate() {
        val from = at(berlin, 2026, 12, 15, 12, 0)
        val event = HorizonEvent(at(berlin, 2027, 1, 15, 10, 30), true)
        assertEquals("Sunrise on Fri, 15 Jan", countdownText(event, from, berlin))
    }

    @Test
    fun nextEventIsTheFirstStrictlyAfterTheSelectedTime() {
        val events = listOf(HorizonEvent(100, true), HorizonEvent(200, false), HorizonEvent(300, true))
        assertEquals(events[1], nextHorizonEvent(events, 100))
        assertEquals(events[0], nextHorizonEvent(events, 0))
        assertNull(nextHorizonEvent(events, 300))
    }

    @Test
    fun ordinaryDayHasSunriseBeforeSunsetAndShorterDaysInAutumn() {
        val day = SkyDay.compute(munich, LocalDate(2026, 11, 28))
        assertEquals(listOf(true, false, true, false), day.horizonEvents.map { it.isSunrise })
        assertTrue(day.dayLengthChangeMillis < 0)
        assertNull(polarMessage(day.today))
        assertTrue(dayLengthText(day.today).startsWith("8 h"), dayLengthText(day.today))
        assertNotNull(phaseWindows(day.spans, SunPhase.GoldenHour, munich.zoneId))
    }

    @Test
    fun polarNightSaysSoAndFindsTheReturnOfTheSun() {
        val day = SkyDay.compute(tromso, LocalDate(2026, 12, 15))
        assertEquals("Sun doesn't rise today", polarMessage(day.today))
        assertEquals("None, polar night", dayLengthText(day.today))
        assertTrue(day.horizonEvents.isEmpty())
        val back = assertNotNull(firstHorizonEventFrom(LocalDate(2026, 12, 17), tromso))
        assertTrue(back.isSunrise)
        val date = Instant.fromEpochMilliseconds(back.epochMillis).toLocalDateTime(TimeZone.of(tromso.zoneId)).date
        assertEquals(2027, date.year)
        assertEquals(Month.JANUARY, date.month)
    }

    @Test
    fun midnightSunSaysTheSunDoesNotSet() {
        val day = SkyDay.compute(tromso, LocalDate(2026, 6, 21))
        assertEquals("Sun doesn't set today", polarMessage(day.today))
        assertEquals("24 h, midnight sun", dayLengthText(day.today))
    }

    @Test
    fun phaseWindowsListEveryStretchOfThePhase() {
        val spans = listOf(
            PhaseSpan(SunPhase.BlueHour, at(berlin, 2026, 11, 28, 7, 0), at(berlin, 2026, 11, 28, 7, 12)),
            PhaseSpan(SunPhase.GoldenHour, at(berlin, 2026, 11, 28, 7, 12), at(berlin, 2026, 11, 28, 8, 5)),
            PhaseSpan(SunPhase.Daylight, at(berlin, 2026, 11, 28, 8, 5), at(berlin, 2026, 11, 28, 15, 40)),
            PhaseSpan(SunPhase.GoldenHour, at(berlin, 2026, 11, 28, 15, 40), at(berlin, 2026, 11, 28, 16, 30)),
        )
        assertEquals("07:12–08:05 · 15:40–16:30", phaseWindows(spans, SunPhase.GoldenHour, berlin))
        assertEquals("07:00–07:12", phaseWindows(spans, SunPhase.BlueHour, berlin))
        assertNull(phaseWindows(spans, SunPhase.Night, berlin))
    }
}
