package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunEvent
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** A stretch of local clock time, in minutes since midnight. */
internal data class MinuteRange(val start: Float, val end: Float)

/**
 * One column of the year graph.
 *
 * @property levels for each of [YearBands.levels], the clock ranges when the sun is above that level.
 */
internal data class YearDay(val date: LocalDate, val levels: List<List<MinuteRange>>, val dayLengthMillis: Long)

internal data class YearGraph(val year: Int, val days: List<YearDay>) {
    val shortest: YearDay by lazy { days.minBy { it.dayLengthMillis } }
    val longest: YearDay by lazy { days.maxBy { it.dayLengthMillis } }

    /** Column under [x] in a chart [width] wide, clamped to the year. */
    fun dayIndexAt(x: Float, width: Float): Int =
        if (width <= 0f) 0 else (x / width * days.size).toInt().coerceIn(0, days.lastIndex)
}

/** Builds the classic sun graph: per day, when each twilight level and daylight begins and ends. */
internal object YearBands {
    /** From darkest to brightest: astronomical, nautical and civil twilight, then daylight. */
    val levels = listOf(
        SunEvent.AstronomicalDawn to SunEvent.AstronomicalDusk,
        SunEvent.NauticalDawn to SunEvent.NauticalDusk,
        SunEvent.CivilDawn to SunEvent.CivilDusk,
        SunEvent.Sunrise to SunEvent.Sunset,
    )

    fun forDay(day: SunDay, minuteOf: (Long) -> Float): List<List<MinuteRange>> = levels.map { (rise, set) ->
        litRanges(
            rise = day[rise]?.let(minuteOf),
            set = day[set]?.let(minuteOf),
            alwaysAbove = day.solarMidnightAltitude > rise.altitude,
        )
    }

    /**
     * Clock ranges with the sun above a level that it crosses upwards at [rise] and downwards at [set].
     * A missing crossing means the stretch runs over midnight; with neither, the whole day is lit
     * when [alwaysAbove] and dark otherwise. A set before the rise (sun dipping below only around
     * midnight) gives two ranges.
     */
    fun litRanges(rise: Float?, set: Float?, alwaysAbove: Boolean): List<MinuteRange> {
        val day = MinuteRange(0f, MINUTES_PER_DAY)
        return when {
            rise == null && set == null -> if (alwaysAbove) listOf(day) else emptyList()
            rise == null -> listOf(MinuteRange(0f, set!!))
            set == null -> listOf(MinuteRange(rise, MINUTES_PER_DAY))
            rise <= set -> listOf(MinuteRange(rise, set))
            else -> listOf(MinuteRange(0f, set), MinuteRange(rise, MINUTES_PER_DAY))
        }
    }

    private data class CacheKey(val year: Int, val lat: Double, val lon: Double, val zoneId: String)

    private val cache = object : LinkedHashMap<CacheKey, YearGraph>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, YearGraph>?): Boolean = size > 6
    }

    /** Returns an already-computed graph if present in the bounded cache, or null. */
    fun peek(year: Int, latitude: Double, longitude: Double, zoneId: String): YearGraph? =
        synchronized(cache) { cache[CacheKey(year, latitude, longitude, zoneId)] }

    /** Heavy (hundreds of milliseconds): run off the main thread. Cached across YearCard & YearStrip. */
    fun compute(year: Int, latitude: Double, longitude: Double, zoneId: String): YearGraph {
        val key = CacheKey(year, latitude, longitude, zoneId)
        synchronized(cache) { cache[key] }?.let { return it }
        val first = LocalDate(year, 1, 1)
        val days = SunCalendar.year(year, latitude, longitude, zoneId).mapIndexed { i, day ->
            val clock = DayClock(first.plus(DatePeriod(days = i)), zoneId)
            YearDay(clock.date, forDay(day, clock::minuteOf), day.dayLengthMillis)
        }
        return YearGraph(year, days).also { graph -> synchronized(cache) { cache[key] = graph } }
    }
}
