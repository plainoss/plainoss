package app.plainoss.suntracker.core

/**
 * Altitude thresholds that define named moments of the day. Morning events are
 * upward crossings, evening events downward crossings of the same altitude.
 */
enum class SunEvent(val altitude: Double, val rising: Boolean) {
    AstronomicalDawn(-18.0, true),
    NauticalDawn(-12.0, true),
    CivilDawn(-6.0, true),
    BlueHourMorningEnd(-4.0, true),
    Sunrise(-0.833, true),
    GoldenHourMorningEnd(6.0, true),
    GoldenHourEveningStart(6.0, false),
    Sunset(-0.833, false),
    BlueHourEveningStart(-4.0, false),
    CivilDusk(-6.0, false),
    NauticalDusk(-12.0, false),
    AstronomicalDusk(-18.0, false),
}

/** Sun behaviour on a day without a sunrise or sunset. */
enum class PolarCondition { None, MidnightSun, PolarNight }

/**
 * Named sun moments for one local calendar day.
 *
 * @property events epoch millis of each event that happens on this day; absent when the sun never crosses that altitude.
 * @property dayLengthMillis time the sun spends above the horizon during the day.
 */
data class SunDay(
    val dayStartMillis: Long,
    val dayEndMillis: Long,
    val events: Map<SunEvent, Long>,
    val solarNoonMillis: Long,
    val noonAltitude: Double,
    val solarMidnightAltitude: Double,
    val dayLengthMillis: Long,
    val polar: PolarCondition,
) {
    operator fun get(event: SunEvent): Long? = events[event]
    val sunrise: Long? get() = events[SunEvent.Sunrise]
    val sunset: Long? get() = events[SunEvent.Sunset]
}

object SunEvents {
    private const val STEP_MILLIS = 5L * 60_000L

    /**
     * Computes the day's events between [dayStartMillis] and [dayEndMillis] (local midnight to the
     * next local midnight, which can be 23 or 25 hours long on DST days).
     */
    fun forDay(dayStartMillis: Long, dayEndMillis: Long, latitude: Double, longitude: Double): SunDay {
        val altitude = { t: Long -> SolarCalculator.position(t, latitude, longitude).geometricAltitude }
        val span = (dayEndMillis - dayStartMillis).coerceAtLeast(1L)
        val count = ((span - 1) / STEP_MILLIS).toInt() + 2
        val times = LongArray(count) { i ->
            if (i == count - 1) dayEndMillis else dayStartMillis + i * STEP_MILLIS
        }
        val samples = DoubleArray(times.size) { altitude(times[it]) }

        val events = buildMap {
            for (event in SunEvent.entries) {
                findCrossing(times, samples, event.altitude, event.rising, altitude)?.let { put(event, it) }
            }
        }

        var peak = 0
        var trough = 0
        for (i in samples.indices) {
            if (samples[i] > samples[peak]) peak = i
            if (samples[i] < samples[trough]) trough = i
        }
        val solarNoon = refineExtremum(times, peak, altitude, maximum = true)
        val noonAltitude = altitude(solarNoon)
        val midnightAltitude = altitude(refineExtremum(times, trough, altitude, maximum = false))

        val horizon = SunEvent.Sunrise.altitude
        val polar = when {
            samples.all { it > horizon } -> PolarCondition.MidnightSun
            samples.all { it <= horizon } -> PolarCondition.PolarNight
            else -> PolarCondition.None
        }
        return SunDay(
            dayStartMillis = dayStartMillis,
            dayEndMillis = dayEndMillis,
            events = events,
            solarNoonMillis = solarNoon,
            noonAltitude = noonAltitude,
            solarMidnightAltitude = midnightAltitude,
            dayLengthMillis = timeAbove(times, samples, horizon, altitude),
            polar = polar,
        )
    }

    /**
     * Morning events take the day's first upward crossing, evening events its last downward
     * crossing. Near the polar circles the sun can set twice in one local day (just after
     * midnight and again before the next midnight); the evening one is the day's sunset.
     */
    private fun findCrossing(
        times: LongArray,
        samples: DoubleArray,
        target: Double,
        rising: Boolean,
        altitude: (Long) -> Double,
    ): Long? {
        val indices = if (rising) 1 until samples.size else (samples.size - 1) downTo 1
        for (i in indices) {
            val a = samples[i - 1] - target
            val b = samples[i] - target
            val crosses = if (rising) a < 0 && b >= 0 else a >= 0 && b < 0
            if (crosses) return bisect(times[i - 1], times[i], target, altitude)
        }
        return null
    }

    private fun bisect(start: Long, end: Long, target: Double, altitude: (Long) -> Double): Long {
        var lo = start
        var hi = end
        val loBelow = altitude(lo) < target
        while (hi - lo > 500L) {
            val mid = (lo + hi) / 2
            if ((altitude(mid) < target) == loBelow) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    /** Golden-section style refinement of a sampled extremum to about one second. */
    private fun refineExtremum(times: LongArray, index: Int, altitude: (Long) -> Double, maximum: Boolean): Long {
        var lo = times[(index - 1).coerceAtLeast(0)]
        var hi = times[(index + 1).coerceAtMost(times.lastIndex)]
        val better = { a: Double, b: Double -> if (maximum) a > b else a < b }
        while (hi - lo > 1_000L) {
            val m1 = lo + (hi - lo) / 3
            val m2 = hi - (hi - lo) / 3
            if (better(altitude(m1), altitude(m2))) hi = m2 else lo = m1
        }
        return (lo + hi) / 2
    }

    private fun timeAbove(times: LongArray, samples: DoubleArray, horizon: Double, altitude: (Long) -> Double): Long {
        var total = 0L
        for (i in 1 until samples.size) {
            val aUp = samples[i - 1] > horizon
            val bUp = samples[i] > horizon
            total += when {
                aUp && bUp -> times[i] - times[i - 1]
                aUp -> bisect(times[i - 1], times[i], horizon, altitude) - times[i - 1]
                bUp -> times[i] - bisect(times[i - 1], times[i], horizon, altitude)
                else -> 0L
            }
        }
        return total
    }
}
