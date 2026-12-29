package app.plainoss.suntracker.core

/** The light phase for a sun altitude, from darkest to brightest. */
enum class SunPhase(val minAltitude: Double) {
    Night(Double.NEGATIVE_INFINITY),
    AstronomicalTwilight(-18.0),
    NauticalTwilight(-12.0),
    BlueHour(-6.0),
    GoldenHour(-4.0),
    Daylight(6.0),
    ;

    companion object {
        fun of(altitude: Double): SunPhase = entries.last { altitude >= it.minAltitude }
    }
}

/** A contiguous stretch of one [SunPhase] inside a day, used to paint phase bands. */
data class PhaseSpan(val phase: SunPhase, val startMillis: Long, val endMillis: Long)

object PhaseTimeline {
    /** Splits [day] into phase spans by sampling the altitude every [stepMinutes]. */
    fun spans(day: SunDay, latitude: Double, longitude: Double, stepMinutes: Int = 2): List<PhaseSpan> {
        val step = stepMinutes * 60_000L
        val result = mutableListOf<PhaseSpan>()
        var spanStart = day.dayStartMillis
        var current = SunPhase.of(SolarCalculator.position(spanStart, latitude, longitude).geometricAltitude)
        var t = spanStart + step
        while (t < day.dayEndMillis) {
            val phase = SunPhase.of(SolarCalculator.position(t, latitude, longitude).geometricAltitude)
            if (phase != current) {
                val boundary = boundaryTime(t - step, t, current, latitude, longitude)
                result += PhaseSpan(current, spanStart, boundary)
                spanStart = boundary
                current = phase
            }
            t += step
        }
        result += PhaseSpan(current, spanStart, day.dayEndMillis)
        return result
    }

    private fun boundaryTime(start: Long, end: Long, from: SunPhase, latitude: Double, longitude: Double): Long {
        var lo = start
        var hi = end
        while (hi - lo > 1_000L) {
            val mid = (lo + hi) / 2
            if (SunPhase.of(SolarCalculator.position(mid, latitude, longitude).geometricAltitude) == from) lo = mid else hi = mid
        }
        return hi
    }
}
