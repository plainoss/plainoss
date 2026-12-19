package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.SunCalendar
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

internal const val MINUTES_PER_DAY = 1440f
private const val MILLIS_PER_DAY = 86_400_000

/**
 * Maps instants to local wall-clock minutes of one calendar day and back. The charts are
 * laid out by clock time, so DST days (23 or 25 hours) still read 00–24 and the
 * clock change shows up honestly as a jump.
 */
internal class DayClock(val date: LocalDate, val zoneId: String) {
    private val zone = SunCalendar.zone(zoneId)
    val startMillis: Long
    val endMillis: Long

    init {
        val (start, end) = SunCalendar.dayBounds(date, zoneId)
        startMillis = start
        endMillis = end
    }

    /** Local clock minutes since midnight of [date]; instants on later or earlier days continue past 1440 or below 0. */
    fun minuteOf(epochMillis: Long): Float {
        val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
        val days = local.date.toEpochDays() - date.toEpochDays()
        return days * MINUTES_PER_DAY + local.time.toMillisecondOfDay() / 60_000f
    }

    /**
     * The instant whose local clock reads [minute] on [date] moved by [dayOffset] days. A time inside a
     * spring-forward gap resolves to just after the gap; in the repeated autumn hour the first pass wins.
     */
    fun epochAt(minute: Float, dayOffset: Int = 0): Long = epochAt(date.plus(DatePeriod(days = dayOffset)), minute, zoneId)

    companion object {
        fun epochAt(date: LocalDate, minute: Float, zoneId: String): Long {
            val millis = (minute.coerceIn(0f, MINUTES_PER_DAY) * 60_000f).roundToInt()
            val (day, millisOfDay) = if (millis >= MILLIS_PER_DAY) date.plus(DatePeriod(days = 1)) to 0 else date to millis
            return LocalDateTime(day, LocalTime.fromMillisecondOfDay(millisOfDay))
                .toInstant(SunCalendar.zone(zoneId))
                .toEpochMilliseconds()
        }
    }
}
