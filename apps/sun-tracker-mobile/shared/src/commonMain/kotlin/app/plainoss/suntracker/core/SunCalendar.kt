package app.plainoss.suntracker.core

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Calendar-aware helpers that tie the sun engine to a location's local time zone. */
object SunCalendar {
    fun zone(zoneId: String): TimeZone = runCatching { TimeZone.of(zoneId) }.getOrDefault(TimeZone.UTC)

    fun localDateTime(epochMillis: Long, zoneId: String): LocalDateTime =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone(zoneId))

    fun localDate(epochMillis: Long, zoneId: String): LocalDate = localDateTime(epochMillis, zoneId).date

    /** Local midnight to the next local midnight, in epoch millis. */
    fun dayBounds(date: LocalDate, zoneId: String): Pair<Long, Long> {
        val tz = zone(zoneId)
        val start = date.atStartOfDayIn(tz).toEpochMilliseconds()
        val end = date.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).toEpochMilliseconds()
        return start to end
    }

    fun sunDay(date: LocalDate, latitude: Double, longitude: Double, zoneId: String): SunDay {
        val (start, end) = dayBounds(date, zoneId)
        return SunEvents.forDay(start, end, latitude, longitude)
    }

    fun sunDayAt(epochMillis: Long, latitude: Double, longitude: Double, zoneId: String): SunDay =
        sunDay(localDate(epochMillis, zoneId), latitude, longitude, zoneId)

    /** Keeps the local wall-clock time but moves to [date]; used when the user changes the day. */
    fun withDate(epochMillis: Long, date: LocalDate, zoneId: String): Long {
        val time = localDateTime(epochMillis, zoneId).time
        return LocalDateTime(date, time).toInstant(zone(zoneId)).toEpochMilliseconds()
    }

    /** "HH:mm" in the location's zone. */
    fun formatTime(epochMillis: Long, zoneId: String): String {
        val t = localDateTime(epochMillis, zoneId)
        return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
    }

    /** Offset from UTC in minutes at the given moment (DST-aware). */
    fun offsetMinutes(epochMillis: Long, zoneId: String): Int =
        zone(zoneId).let { tz ->
            val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(tz)
            val asUtc = local.toInstant(TimeZone.UTC).toEpochMilliseconds()
            ((asUtc - epochMillis) / 60_000L).toInt()
        }

    /** One [SunDay] per calendar day of [year]. */
    fun year(year: Int, latitude: Double, longitude: Double, zoneId: String): List<SunDay> {
        val first = LocalDate(year, 1, 1)
        val days = (LocalDate(year + 1, 1, 1).toEpochDays() - first.toEpochDays()).toInt()
        return (0 until days).map { sunDay(first.plus(DatePeriod(days = it)), latitude, longitude, zoneId) }
    }
}

enum class Season { MarchEquinox, JuneSolstice, SeptemberEquinox, DecemberSolstice }

object Seasons {
    /**
     * Moments of the equinoxes and solstices in [year], found from the sun's declination:
     * equinoxes are its zero crossings, solstices its extremes. Accurate to a few minutes.
     */
    fun forYear(year: Int): Map<Season, Long> {
        fun utc(month: Int, day: Int) = LocalDate(year, month, day).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        fun decl(t: Long) = SolarCalculator.position(t, 0.0, 0.0).declination
        fun zero(from: Long, to: Long): Long {
            var lo = from
            var hi = to
            val loSign = decl(lo) < 0
            while (hi - lo > 1_000L) {
                val mid = (lo + hi) / 2
                if ((decl(mid) < 0) == loSign) lo = mid else hi = mid
            }
            return (lo + hi) / 2
        }
        fun extreme(from: Long, to: Long, max: Boolean): Long {
            var lo = from
            var hi = to
            while (hi - lo > 60_000L) {
                val m1 = lo + (hi - lo) / 3
                val m2 = hi - (hi - lo) / 3
                val better = if (max) decl(m1) > decl(m2) else decl(m1) < decl(m2)
                if (better) hi = m2 else lo = m1
            }
            return (lo + hi) / 2
        }
        return mapOf(
            Season.MarchEquinox to zero(utc(3, 15), utc(3, 25)),
            Season.JuneSolstice to extreme(utc(6, 15), utc(6, 27), max = true),
            Season.SeptemberEquinox to zero(utc(9, 18), utc(9, 28)),
            Season.DecemberSolstice to extreme(utc(12, 15), utc(12, 27), max = false),
        )
    }
}
