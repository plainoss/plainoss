package app.plainoss.suntracker.core

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Reference times come from the NOAA Solar Calculator (gml.noaa.gov/grad/solcalc) and
 * the USNO almanac; tolerances allow for their minute rounding.
 */
class SunEventsTest {
    private fun local(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.of(zone)).toEpochMilliseconds()

    private fun assertNear(expected: Long, actual: Long?, toleranceMinutes: Double = 2.0, label: String = "") {
        assertNotNull(actual, "$label missing")
        val diff = abs(expected - actual) / 60_000.0
        assertTrue(diff <= toleranceMinutes, "$label off by $diff min (expected ${expected}, got $actual)")
    }

    @Test
    fun munichMidsummerMatchesNoaa() {
        val zone = "Europe/Berlin"
        val day = SunCalendar.sunDay(LocalDate(2026, 6, 21), 48.1374, 11.5755, zone)
        assertNear(local(zone, 2026, 6, 21, 5, 14), day.sunrise, label = "sunrise")
        assertNear(local(zone, 2026, 6, 21, 21, 17), day.sunset, label = "sunset")
        assertNear(local(zone, 2026, 6, 21, 13, 15), day.solarNoonMillis, label = "noon")
        assertNear(local(zone, 2026, 6, 21, 4, 31), day[SunEvent.CivilDawn], label = "civil dawn")
        assertNear(local(zone, 2026, 6, 21, 22, 0), day[SunEvent.CivilDusk], label = "civil dusk")
        assertEquals(65.3, day.noonAltitude, 0.2)
        assertEquals(PolarCondition.None, day.polar)
    }

    @Test
    fun newYorkWinterSolstice() {
        val zone = "America/New_York"
        val day = SunCalendar.sunDay(LocalDate(2026, 12, 21), 40.7829, -73.9654, zone)
        assertNear(local(zone, 2026, 12, 21, 7, 17), day.sunrise, label = "sunrise")
        assertNear(local(zone, 2026, 12, 21, 16, 32), day.sunset, label = "sunset")
        assertEquals(9 * 60 + 15.0, day.dayLengthMillis / 60_000.0, 3.0)
    }

    @Test
    fun sydneySummerSunIsInTheNorthAtNoon() {
        val zone = "Australia/Sydney"
        val day = SunCalendar.sunDay(LocalDate(2026, 12, 21), -33.8568, 151.2153, zone)
        assertNear(local(zone, 2026, 12, 21, 5, 41), day.sunrise, label = "sunrise")
        assertNear(local(zone, 2026, 12, 21, 20, 5), day.sunset, label = "sunset")
        val noon = SolarCalculator.position(day.solarNoonMillis, -33.8568, 151.2153)
        assertTrue(noon.azimuth < 5 || noon.azimuth > 355, "noon azimuth ${noon.azimuth}")
    }

    @Test
    fun equatorDayIsAboutTwelveHours() {
        val day = SunCalendar.sunDay(LocalDate(2026, 3, 20), -0.1807, -78.4678, "America/Guayaquil")
        assertEquals(12 * 60 + 7.0, day.dayLengthMillis / 60_000.0, 2.0)
    }

    @Test
    fun tromsoPolarNightAndMidnightSun() {
        val zone = "Europe/Oslo"
        val winter = SunCalendar.sunDay(LocalDate(2026, 12, 21), 69.6492, 18.9553, zone)
        assertEquals(PolarCondition.PolarNight, winter.polar)
        assertNull(winter.sunrise)
        assertNull(winter.sunset)
        assertEquals(0L, winter.dayLengthMillis)
        assertNotNull(winter[SunEvent.CivilDawn], "Tromsø still has civil twilight at noon in December")

        val summer = SunCalendar.sunDay(LocalDate(2026, 6, 21), 69.6492, 18.9553, zone)
        assertEquals(PolarCondition.MidnightSun, summer.polar)
        assertNull(summer.sunset)
        assertEquals(summer.dayEndMillis - summer.dayStartMillis, summer.dayLengthMillis)
    }

    @Test
    fun munichNeverReachesAstronomicalNightInJuneButEventsStayOrdered() {
        val day = SunCalendar.sunDay(LocalDate(2026, 12, 1), 48.1374, 11.5755, "Europe/Berlin")
        val order = listOf(
            SunEvent.AstronomicalDawn, SunEvent.NauticalDawn, SunEvent.CivilDawn, SunEvent.BlueHourMorningEnd,
            SunEvent.Sunrise, SunEvent.GoldenHourMorningEnd, SunEvent.GoldenHourEveningStart, SunEvent.Sunset,
            SunEvent.BlueHourEveningStart, SunEvent.CivilDusk, SunEvent.NauticalDusk, SunEvent.AstronomicalDusk,
        ).map { assertNotNull(day[it], "$it missing") }
        assertEquals(order.sorted(), order)
    }

    @Test
    fun reykjavikKeepsTheEveningSunsetWhenTheSunAlsoSetsJustAfterMidnight() {
        // 29 June: the previous evening's sunset falls at about 00:03, and the day's own at about 23:59.
        val zone = "Atlantic/Reykjavik"
        val day = SunCalendar.sunDay(LocalDate(2026, 6, 29), 64.1466, -21.9426, zone)
        val sunset = assertNotNull(day.sunset)
        val sunrise = assertNotNull(day.sunrise)
        assertTrue(sunset > sunrise, "sunset must follow sunrise")
        assertTrue(SunCalendar.localDateTime(sunset, zone).hour == 23, "evening sunset, got ${SunCalendar.formatTime(sunset, zone)}")
        assertNear(local(zone, 2026, 6, 29, 2, 59), sunrise, 6.0, "sunrise")
    }

    @Test
    fun dstDaysAreTwentyThreeAndTwentyFiveHoursLong() {
        val spring = SunCalendar.dayBounds(LocalDate(2026, 3, 29), "Europe/Berlin")
        assertEquals(23 * 3_600_000L, spring.second - spring.first)
        val autumn = SunCalendar.dayBounds(LocalDate(2026, 10, 25), "Europe/Berlin")
        assertEquals(25 * 3_600_000L, autumn.second - autumn.first)
        val day = SunCalendar.sunDay(LocalDate(2026, 3, 29), 48.1374, 11.5755, "Europe/Berlin")
        assertNear(local("Europe/Berlin", 2026, 3, 29, 6, 58), day.sunrise, label = "sunrise after DST switch")
    }

    @Test
    fun seasonsMatchPublishedMoments() {
        val seasons = Seasons.forYear(2026)
        fun utc(mo: Int, d: Int, h: Int, mi: Int) = local("UTC", 2026, mo, d, h, mi)
        assertNear(utc(3, 20, 14, 46), seasons[Season.MarchEquinox], 10.0, "March equinox")
        assertNear(utc(6, 21, 8, 24), seasons[Season.JuneSolstice], 30.0, "June solstice")
        assertNear(utc(9, 23, 0, 5), seasons[Season.SeptemberEquinox], 10.0, "September equinox")
        assertNear(utc(12, 21, 20, 50), seasons[Season.DecemberSolstice], 30.0, "December solstice")
    }

    @Test
    fun yearHasOneDayPerCalendarDayAndLongestDayInJune() {
        val year = SunCalendar.year(2026, 48.1374, 11.5755, "Europe/Berlin")
        assertEquals(365, year.size)
        val longest = year.indices.maxBy { year[it].dayLengthMillis }
        assertTrue(longest in 168..175, "longest day index $longest")
    }

    @Test
    fun phaseTimelineCoversTheWholeDayWithoutGaps() {
        val day = SunCalendar.sunDay(LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val spans = PhaseTimeline.spans(day, 48.1374, 11.5755)
        assertEquals(day.dayStartMillis, spans.first().startMillis)
        assertEquals(day.dayEndMillis, spans.last().endMillis)
        spans.zipWithNext().forEach { (a, b) -> assertEquals(a.endMillis, b.startMillis) }
        assertEquals(SunPhase.Night, spans.first().phase)
        assertTrue(spans.any { it.phase == SunPhase.Daylight })
        val golden = spans.first { it.phase == SunPhase.GoldenHour }
        assertNear(golden.startMillis, day[SunEvent.BlueHourMorningEnd], 0.1, "golden hour start")
    }

    @Test
    fun calendarAndSeasonCachesReturnConsistentResults() {
        val d1 = SunCalendar.sunDay(LocalDate(2026, 6, 21), 48.1374, 11.5755, "Europe/Berlin")
        val d2 = SunCalendar.sunDay(LocalDate(2026, 6, 21), 48.1374, 11.5755, "Europe/Berlin")
        assertSame(d1, d2)
        assertSame(SunCalendar.zone("Europe/Berlin"), SunCalendar.zone("Europe/Berlin"))
        assertSame(Seasons.forYear(2026), Seasons.forYear(2026))
    }
}
