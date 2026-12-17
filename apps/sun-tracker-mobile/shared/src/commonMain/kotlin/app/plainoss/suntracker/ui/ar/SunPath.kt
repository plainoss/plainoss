package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.getOrPutBounded
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** A moment on the sun path, such as an hour tick or sunrise, labelled with its local clock time. */
data class PathMark(val epochMillis: Long, val direction: Direction, val label: String)

/**
 * The sun's track across one local day, sampled once so that drawing a frame only projects.
 * [azimuths] and [altitudes] are parallel arrays (apparent altitude, degrees).
 */
@OptIn(ExperimentalAtomicApi::class)
class SunPath(
    val azimuths: DoubleArray,
    val altitudes: DoubleArray,
    val hours: List<PathMark>,
    val sunrise: PathMark?,
    val sunset: PathMark?,
) {
    val size: Int get() = azimuths.size

    companion object {
        private const val HOUR_MILLIS = 3_600_000L
        private const val MAX_CACHE = 8
        private const val RETAIN_CACHE = 4

        private data class PathKey(
            val dayStartMillis: Long,
            val dayEndMillis: Long,
            val latBits: Long,
            val lonBits: Long,
            val zoneId: String,
            val stepMinutes: Int,
        )

        private val cache = AtomicReference<Map<PathKey, SunPath>>(emptyMap())

        /** Samples [day] every [stepMinutes] from local midnight to the next. */
        fun of(day: SunDay, latitude: Double, longitude: Double, zoneId: String, stepMinutes: Int = 5): SunPath {
            val key = PathKey(
                day.dayStartMillis,
                day.dayEndMillis,
                latitude.toRawBits(),
                longitude.toRawBits(),
                zoneId,
                stepMinutes,
            )
            return cache.getOrPutBounded(key, MAX_CACHE, RETAIN_CACHE) {
                val step = stepMinutes * 60_000L
                val times = generateSequence(day.dayStartMillis) { it + step }.takeWhile { it < day.dayEndMillis }.toList() + day.dayEndMillis
                val positions = times.map { SolarCalculator.position(it, latitude, longitude) }

                fun mark(t: Long, label: String): PathMark {
                    val p = SolarCalculator.position(t, latitude, longitude)
                    return PathMark(t, Direction(p.azimuth, p.altitude), label)
                }

                val hours = generateSequence(day.dayStartMillis) { it + HOUR_MILLIS }
                    .takeWhile { it < day.dayEndMillis }
                    .map { mark(it, SunCalendar.formatTime(it, zoneId)) }
                    .toList()
                SunPath(
                    azimuths = DoubleArray(positions.size) { positions[it].azimuth },
                    altitudes = DoubleArray(positions.size) { positions[it].altitude },
                    hours = hours,
                    sunrise = day.sunrise?.let { mark(it, SunCalendar.formatTime(it, zoneId)) },
                    sunset = day.sunset?.let { mark(it, SunCalendar.formatTime(it, zoneId)) },
                )
            }
        }
    }
}
