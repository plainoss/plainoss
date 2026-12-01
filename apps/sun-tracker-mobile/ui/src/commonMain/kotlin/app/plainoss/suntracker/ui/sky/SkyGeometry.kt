package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.resources.*
import androidx.compose.runtime.Composable
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.ui.theme.Names
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** One sampled point of the sun's daily path, in horizontal coordinates (apparent altitude). */
data class TrackSample(val epochMillis: Long, val azimuth: Double, val altitude: Double)

/** The sun's path across one local day, sampled every [STEP_MINUTES]. */
class SunTrack(val samples: List<TrackSample>) {
    val maxAltitude: Double = samples.maxOfOrNull { it.altitude } ?: 0.0

    companion object {
        /** Ten minutes keeps the drawn arc smooth while costing only ~145 position evaluations. */
        const val STEP_MINUTES = 10

        fun forDay(day: SunDay, latitude: Double, longitude: Double): SunTrack {
            val step = STEP_MINUTES * 60_000L
            val times = generateSequence(day.dayStartMillis) { it + step }.takeWhile { it < day.dayEndMillis } + day.dayEndMillis
            return SunTrack(
                times.map { t ->
                    val p = SolarCalculator.position(t, latitude, longitude)
                    TrackSample(t, p.azimuth, p.altitude)
                }.toList(),
            )
        }
    }
}

/** The direction the sky view faces: towards the equator, where the sun spends its day. */
fun equatorFacingAzimuth(latitude: Double): Double = if (latitude >= 0.0) 180.0 else 0.0

/** [azimuth] relative to [centre], wrapped into −180 until 180 degrees (negative = left). */
fun relativeAzimuth(azimuth: Double, centre: Double): Double = ((azimuth - centre) % 360.0 + 540.0) % 360.0 - 180.0

/**
 * Maps sky directions onto the screen: azimuth runs linearly across [width] over [fieldDegrees]
 * centred on [centreAzimuth]; altitude runs linearly from the [horizon] line (0°) up to [top]
 * at [altitudeScale] degrees. Negative altitudes continue below the horizon on the same scale.
 */
data class SkyFrame(
    val width: Float,
    val top: Float,
    val horizon: Float,
    val centreAzimuth: Double,
    val fieldDegrees: Double,
    val altitudeScale: Double,
) {
    fun x(azimuth: Double): Float = (width / 2.0 + relativeAzimuth(azimuth, centreAzimuth) / fieldDegrees * width).toFloat()

    fun y(altitude: Double): Float = (horizon - altitude / altitudeScale * (horizon - top)).toFloat()

    fun isInField(azimuth: Double): Boolean = abs(relativeAzimuth(azimuth, centreAzimuth)) <= fieldDegrees / 2

    companion object {
        /** The design's nominal field; wide enough for winter arcs, narrow enough to feel like a view. */
        const val NOMINAL_FIELD = 240.0

        /** Upper bound so summer arcs that start far north still leave a little of the sky behind them. */
        const val MAX_FIELD = 330.0

        /** Breathing room on each side of the arc's lowest visible point, in degrees. */
        const val FIELD_MARGIN = 8.0

        /**
         * Smallest altitude mapped to the top margin. Low winter arcs are stretched up to this,
         * but never further, so a 20° winter noon sits halfway up and does not look like a
         * summer noon.
         */
        const val MIN_ALTITUDE_SCALE = 40.0

        /** Headroom above the day's highest point, so the arc never touches the hero text. */
        const val ALTITUDE_HEADROOM = 1.35

        fun forTrack(track: SunTrack, latitude: Double, width: Float, top: Float, horizon: Float): SkyFrame {
            val centre = equatorFacingAzimuth(latitude)
            val widest = track.samples.filter { it.altitude >= 0.0 }.maxOfOrNull { abs(relativeAzimuth(it.azimuth, centre)) }
            val field = widest?.let { (2 * (it + FIELD_MARGIN)).coerceIn(NOMINAL_FIELD, MAX_FIELD) } ?: NOMINAL_FIELD
            return SkyFrame(width, top, horizon, centre, field, altitudeScale(track.maxAltitude))
        }

        fun altitudeScale(maxAltitude: Double): Double = (maxAltitude * ALTITUDE_HEADROOM).coerceIn(MIN_ALTITUDE_SCALE, 90.0)
    }
}

/** A projected track sample. */
data class ArcPoint(val epochMillis: Long, val x: Float, val y: Float)

/** A continuous run of the arc that is entirely above (or entirely below) the horizon. */
data class ArcSegment(val points: List<ArcPoint>, val aboveHorizon: Boolean)

/**
 * Splits the day's track into drawable segments. A segment ends where the sun crosses the
 * horizon (the crossing point is interpolated and shared by both sides so the line stays joined)
 * and where the azimuth wraps around behind the viewer, which would otherwise streak across the sky.
 */
fun arcSegments(track: SunTrack, frame: SkyFrame): List<ArcSegment> {
    val result = mutableListOf<ArcSegment>()
    var current = mutableListOf<ArcPoint>()
    var above: Boolean? = null

    fun project(s: TrackSample) = ArcPoint(s.epochMillis, frame.x(s.azimuth), frame.y(s.altitude))
    fun flush(nextAbove: Boolean?) {
        if (current.size >= 2) result += ArcSegment(current, above ?: false)
        current = mutableListOf()
        above = nextAbove
    }

    track.samples.forEachIndexed { i, s ->
        val isAbove = s.altitude >= 0.0
        if (i > 0) {
            val prev = track.samples[i - 1]
            val wraps = abs(relativeAzimuth(s.azimuth, frame.centreAzimuth) - relativeAzimuth(prev.azimuth, frame.centreAzimuth)) > 180.0
            when {
                wraps -> flush(isAbove)
                isAbove != above -> {
                    val f = prev.altitude / (prev.altitude - s.altitude)
                    val crossing = TrackSample(
                        epochMillis = prev.epochMillis + ((s.epochMillis - prev.epochMillis) * f).roundToLong(),
                        azimuth = prev.azimuth + relativeAzimuth(s.azimuth, prev.azimuth) * f,
                        altitude = 0.0,
                    )
                    current += project(crossing)
                    flush(isAbove)
                    current += project(crossing)
                }
            }
        } else {
            above = isAbove
        }
        current += project(s)
    }
    flush(null)
    return result
}

/**
 * Time on the arc closest to a tap at ([x], [y]), interpolated along the nearest segment piece,
 * or null when the tap is further than [maxDistance] pixels from every visible piece.
 * Pieces entirely below [visibleBottom] (hidden under the controls) are ignored.
 */
fun nearestArcTime(segments: List<ArcSegment>, x: Float, y: Float, maxDistance: Float, visibleBottom: Float): Long? {
    var best: Long? = null
    var bestDistance = maxDistance
    for (segment in segments) {
        for ((a, b) in segment.points.zipWithNext()) {
            if (a.y > visibleBottom && b.y > visibleBottom) continue
            val dx = b.x - a.x
            val dy = b.y - a.y
            val lengthSq = dx * dx + dy * dy
            val f = if (lengthSq == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / lengthSq).coerceIn(0f, 1f)
            val distance = hypot(a.x + dx * f - x, a.y + dy * f - y)
            if (distance <= bestDistance) {
                bestDistance = distance
                best = a.epochMillis + ((b.epochMillis - a.epochMillis) * f).roundToLong()
            }
        }
    }
    return best
}

/** Spoken compass direction, e.g. "south-southwest", for screen readers. */
@Composable
fun compassName(azimuth: Double): String {
    val normalized = (azimuth % 360.0 + 360.0) % 360.0
    return stringArrayResource(Res.array.sky_compass_names)[(normalized / 22.5).roundToInt() % 16]
}

/** Screen-reader summary of the sky, e.g. "Sun at 14° altitude, south-southwest, golden hour". */
@Composable
fun skyDescription(altitude: Double, azimuth: Double, phase: SunPhase): String {
    val degrees = abs(altitude).roundToInt()
    val text = if (altitude >= 0.0) Res.string.sky_description_above else Res.string.sky_description_below
    return stringResource(text, degrees, compassName(azimuth), stringResource(Names.phaseInSentenceRes(phase)))
}
