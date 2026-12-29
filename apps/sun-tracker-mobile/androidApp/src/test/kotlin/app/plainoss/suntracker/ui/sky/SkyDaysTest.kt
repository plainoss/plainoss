package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.core.PhaseSpan
import app.plainoss.suntracker.core.PolarCondition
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
        assertEquals(PolarCondition.None, day.today.polar)
        assertNotNull(phaseWindows(day.spans, SunPhase.GoldenHour, munich.zoneId))
    }

    @Test
    fun polarNightSaysSoAndFindsTheReturnOfTheSun() {
        val day = SkyDay.compute(tromso, LocalDate(2026, 12, 15))
        assertEquals(PolarCondition.PolarNight, day.today.polar)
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
        assertEquals(PolarCondition.MidnightSun, day.today.polar)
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
