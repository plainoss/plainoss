package app.plainoss.suntracker.ui.charts

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DayClockTest {
    private val berlin = "Europe/Berlin"
    private val hour = 3_600_000L

    @Test
    fun ordinaryDayMapsMidnightToMidnight() {
        val clock = DayClock(LocalDate(2026, 11, 28), berlin)
        assertEquals(24 * hour, clock.endMillis - clock.startMillis)
        assertEquals(0f, clock.minuteOf(clock.startMillis))
        assertEquals(MINUTES_PER_DAY, clock.minuteOf(clock.endMillis))
        assertEquals(870f, clock.minuteOf(clock.epochAt(870f)))
    }

    @Test
    fun springForwardDaySkipsTheMissingHour() {
        val clock = DayClock(LocalDate(2026, 3, 29), berlin)
        assertEquals(23 * hour, clock.endMillis - clock.startMillis)
        assertEquals(MINUTES_PER_DAY, clock.minuteOf(clock.endMillis))
        // 01:00 to 03:00 on the clock is only one real hour.
        assertEquals(hour, clock.epochAt(180f) - clock.epochAt(60f))
        // 02:30 does not exist; it resolves to just after the gap.
        assertEquals(210f, clock.minuteOf(clock.epochAt(150f)))
    }

    @Test
    fun fallBackDayRepeatsAnHour() {
        val clock = DayClock(LocalDate(2026, 10, 25), berlin)
        assertEquals(25 * hour, clock.endMillis - clock.startMillis)
        assertEquals(120f, clock.minuteOf(clock.startMillis + 2 * hour))
        assertEquals(120f, clock.minuteOf(clock.startMillis + 3 * hour))
        assertEquals(clock.endMillis, clock.epochAt(MINUTES_PER_DAY))
    }

    @Test
    fun neighbouringDaysContinuePastTheEdges() {
        val clock = DayClock(LocalDate(2026, 11, 28), berlin)
        assertEquals(MINUTES_PER_DAY + 60f, clock.minuteOf(clock.endMillis + hour))
        assertEquals(-60f, clock.minuteOf(clock.startMillis - hour))
        assertEquals(clock.endMillis + hour, clock.epochAt(60f, dayOffset = 1))
    }
}
