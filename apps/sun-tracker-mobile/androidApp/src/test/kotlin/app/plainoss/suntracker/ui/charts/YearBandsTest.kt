package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.SunCalendar
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YearBandsTest {
    @Test
    fun litRangesCoverEveryCrossingCase() {
        assertEquals(listOf(MinuteRange(400f, 1000f)), YearBands.litRanges(400f, 1000f, alwaysAbove = false))
        assertEquals(listOf(MinuteRange(0f, 90f), MinuteRange(130f, MINUTES_PER_DAY)), YearBands.litRanges(130f, 90f, false))
        assertEquals(listOf(MinuteRange(0f, 1000f)), YearBands.litRanges(null, 1000f, false))
        assertEquals(listOf(MinuteRange(400f, MINUTES_PER_DAY)), YearBands.litRanges(400f, null, false))
        assertEquals(listOf(MinuteRange(0f, MINUTES_PER_DAY)), YearBands.litRanges(null, null, alwaysAbove = true))
        assertEquals(emptyList(), YearBands.litRanges(null, null, alwaysAbove = false))
    }

    @Test
    fun munichYearShowsTheDstJump() {
        val graph = YearBands.compute(2026, 48.1374, 11.5755, "Europe/Berlin")
        assertEquals(365, graph.days.size)
        assertEquals(LocalDate(2026, 1, 1), graph.days.first().date)
        val sunrise = { date: LocalDate -> graph.days.first { it.date == date }.levels[3].single().start }
        val jump = sunrise(LocalDate(2026, 3, 29)) - sunrise(LocalDate(2026, 3, 28))
        assertTrue(jump in 55f..60f, "sunrise moves about an hour later on the clock, was $jump")
        assertEquals(12, graph.shortest.date.month.ordinal + 1)
        assertEquals(6, graph.longest.date.month.ordinal + 1)
    }

    @Test
    fun polarDaysAreAllDarkOrAllLight() {
        fun levels(date: LocalDate): List<List<MinuteRange>> {
            val clock = DayClock(date, "Europe/Oslo")
            return YearBands.forDay(SunCalendar.sunDay(date, 69.6492, 18.9553, "Europe/Oslo"), clock::minuteOf)
        }
        val winter = levels(LocalDate(2026, 12, 15))
        assertTrue(winter[3].isEmpty(), "no daylight in the polar night")
        assertTrue(winter[0].isNotEmpty(), "but some twilight around noon")
        val summer = levels(LocalDate(2026, 6, 21))
        assertEquals(listOf(MinuteRange(0f, MINUTES_PER_DAY)), summer[3])
    }

    @Test
    fun columnHitTesting() {
        val graph = YearGraph(2026, List(365) { YearDay(LocalDate(2026, 1, 1), emptyList(), 0L) })
        assertEquals(0, graph.dayIndexAt(-5f, 365f))
        assertEquals(10, graph.dayIndexAt(10.5f, 365f))
        assertEquals(364, graph.dayIndexAt(400f, 365f))
    }

    @Test
    fun altitudeScaleLeavesHeadroom() {
        assertEquals(10.0, DayModel.altitudeTop(-3.0))
        assertEquals(30.0, DayModel.altitudeTop(19.6))
        assertEquals(70.0, DayModel.altitudeTop(64.9))
        assertEquals(90.0, DayModel.altitudeTop(88.0))
    }
}
