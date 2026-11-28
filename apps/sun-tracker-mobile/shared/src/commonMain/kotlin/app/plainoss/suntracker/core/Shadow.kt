package app.plainoss.suntracker.core

import kotlin.math.tan

/**
 * Shadow cast by a vertical pole on level ground.
 *
 * @property length same unit as the pole height.
 * @property azimuth direction the shadow points, degrees clockwise from true north.
 */
data class Shadow(val length: Double, val azimuth: Double, val sunAltitude: Double) {
    companion object {
        /** Shortest altitude used for shadows; below it the shadow is effectively endless. */
        const val MIN_ALTITUDE = 0.5

        /** Returns null when the sun is too low to cast a measurable shadow. */
        fun of(poleHeight: Double, sun: SunPosition): Shadow? {
            require(poleHeight >= 0.0) { "Pole height must not be negative" }
            if (sun.altitude < MIN_ALTITUDE) return null
            return Shadow(poleHeight / tan(sun.altitude * RAD), norm360(sun.azimuth + 180.0), sun.altitude)
        }
    }
}

/** A shadow at a specific time, for drawing sweeps and tip traces across a day. */
data class TimedShadow(val epochMillis: Long, val shadow: Shadow)

object ShadowSweep {
    /**
     * Shadows sampled every [stepMinutes] while the sun is up. Lengths are capped at
     * [maxLength] so a long morning shadow does not dominate a drawing.
     */
    fun sample(
        day: SunDay,
        latitude: Double,
        longitude: Double,
        poleHeight: Double,
        stepMinutes: Int = 60,
        maxLength: Double = poleHeight * 12,
    ): List<TimedShadow> {
        val step = stepMinutes * 60_000L
        return generateSequence(day.dayStartMillis) { it + step }
            .takeWhile { it <= day.dayEndMillis }
            .mapNotNull { t ->
                Shadow.of(poleHeight, SolarCalculator.position(t, latitude, longitude))
                    ?.takeIf { it.length <= maxLength }
                    ?.let { TimedShadow(t, it) }
            }
            .toList()
    }
}
