package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.ShadowSweep
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.SunState

/** A sun direction at a moment, e.g. where the sun rises. */
data class TimedBearing(val epochMillis: Long, val azimuth: Double, val time: String)

/** One sample of the sun's day path. */
data class PathSample(val azimuth: Double, val altitude: Double, val phase: SunPhase)

/** Tip of the pole shadow at a full local hour. */
data class SweepPoint(val azimuth: Double, val length: Double, val hourLabel: String)

/** Which spoken summary template applies for the current sunrise/sunset/shadow combination. */
enum class OverlaySummaryKind {
    SunriseSunsetLit,
    SunriseSunsetNight,
    SunriseOnlyLit,
    SunriseOnlyNight,
    SunsetOnlyLit,
    SunsetOnlyNight,
    NoEventsLit,
    NoEventsNight,
}

/**
 * Everything about the selected day that the map overlay draws. It only depends on place,
 * date and pole height, so it is built once per combination and not on every camera move.
 *
 * @property path runs of the day path while the sun is above [PATH_MIN_ALTITUDE]; a new run starts after each gap.
 */
data class DayOverlay(
    val sunrise: TimedBearing?,
    val sunset: TimedBearing?,
    val path: List<List<PathSample>>,
    val sweep: List<SweepPoint>,
) {
    val maxAltitude: Double = path.flatten().maxOfOrNull { it.altitude } ?: 0.0
    val minAltitude: Double = path.flatten().minOfOrNull { it.altitude } ?: 0.0

    companion object {
        /** The path includes blue and golden hour, so twilight shows as a faint lead-in. */
        const val PATH_MIN_ALTITUDE = -6.0
        private const val PATH_STEP_MILLIS = 5 * 60_000L

        fun of(state: SunState): DayOverlay {
            val day = state.day
            val lat = state.latitude
            val lon = state.longitude
            fun bearing(t: Long?) = t?.let {
                TimedBearing(it, SolarCalculator.position(it, lat, lon).azimuth, SunCalendar.formatTime(it, state.zoneId))
            }

            val runs = mutableListOf<MutableList<PathSample>>()
            var inRun = false
            var t = day.dayStartMillis
            while (t <= day.dayEndMillis) {
                val sun = SolarCalculator.position(t, lat, lon)
                if (sun.geometricAltitude >= PATH_MIN_ALTITUDE) {
                    if (!inRun) runs += mutableListOf<PathSample>()
                    runs.last() += PathSample(sun.azimuth, sun.altitude, SunPhase.of(sun.geometricAltitude))
                    inRun = true
                } else {
                    inRun = false
                }
                t += PATH_STEP_MILLIS
            }

            val sweep = ShadowSweep.sample(day, lat, lon, state.poleHeightMeters).map {
                val hour = SunCalendar.localDateTime(it.epochMillis, state.zoneId).hour
                SweepPoint(it.shadow.azimuth, it.shadow.length, hour.toString())
            }
            return DayOverlay(bearing(day.sunrise), bearing(day.sunset), runs, sweep)
        }

        /**
         * Ground length the camera zooms to fit: today's shadow, kept to a useful scale. Never
         * less than [MIN_FIT_METERS], so short shadows still show the surrounding streets.
         */
        fun fitLength(state: SunState): Double =
            (state.shadow?.length?.coerceAtMost(state.poleHeightMeters * 4) ?: (state.poleHeightMeters * 3))
                .coerceAtLeast(MIN_FIT_METERS)

        /** About a building's width; at this scale map tiles still show streets and blocks. */
        const val MIN_FIT_METERS = 15.0

        /** Classifies the spoken summary sentence by which of sunrise, sunset and shadow exist. */
        fun summaryKind(state: SunState, day: DayOverlay): OverlaySummaryKind {
            val lit = state.shadow != null
            return when {
                day.sunrise != null && day.sunset != null ->
                    if (lit) OverlaySummaryKind.SunriseSunsetLit else OverlaySummaryKind.SunriseSunsetNight
                day.sunrise != null ->
                    if (lit) OverlaySummaryKind.SunriseOnlyLit else OverlaySummaryKind.SunriseOnlyNight
                day.sunset != null ->
                    if (lit) OverlaySummaryKind.SunsetOnlyLit else OverlaySummaryKind.SunsetOnlyNight
                else ->
                    if (lit) OverlaySummaryKind.NoEventsLit else OverlaySummaryKind.NoEventsNight
            }
        }
    }
}
