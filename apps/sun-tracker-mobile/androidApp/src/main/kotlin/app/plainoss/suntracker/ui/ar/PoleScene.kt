package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.core.Shadow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A sky direction: azimuth from true north (clockwise) and altitude, both in degrees. */
data class Direction(val azimuth: Double, val altitude: Double)

/**
 * A virtual vertical pole standing on level ground in front of the user, and its shadow.
 * Every point is a [Direction] seen from the user's eye, so it projects like any sky point.
 *
 * @property shadowTip null when the sun is too low to cast a measurable shadow.
 * @property shadowClipped true when the real shadow is longer than what is drawn.
 */
data class PoleScene(
    val base: Direction,
    val top: Direction,
    val shadowTip: Direction?,
    val shadowClipped: Boolean,
)

/**
 * Ground-plane geometry with the eye at height e above level ground. A ground-level point at
 * horizontal distance d is seen at altitude −atan(e / d); a point at height h at atan((h − e) / d).
 */
object GroundPlane {
    const val EYE_HEIGHT_M = 1.5
    const val POLE_DISTANCE_M = 3.0

    /** Direction from the eye to the point [east], [north] metres from the user's feet and [height] above ground. */
    fun directionTo(east: Double, north: Double, height: Double, eyeHeight: Double = EYE_HEIGHT_M): Direction {
        val distance = hypot(east, north)
        return Direction(
            azimuth = wrap360(atan2(east, north) * DEG),
            altitude = atan2(height - eyeHeight, distance) * DEG,
        )
    }

    /**
     * Pole of [poleHeight] metres placed [distance] metres away at [anchorAzimuth], with its
     * shadow along [shadow]'s azimuth, drawn at most [maxShadowLength] metres long.
     */
    fun pole(
        anchorAzimuth: Double,
        poleHeight: Double,
        shadow: Shadow?,
        distance: Double = POLE_DISTANCE_M,
        eyeHeight: Double = EYE_HEIGHT_M,
        maxShadowLength: Double = 25.0,
    ): PoleScene {
        val baseEast = distance * sin(anchorAzimuth * RAD)
        val baseNorth = distance * cos(anchorAzimuth * RAD)
        val tip = shadow?.let {
            val length = it.length.coerceAtMost(maxShadowLength)
            directionTo(
                baseEast + length * sin(it.azimuth * RAD),
                baseNorth + length * cos(it.azimuth * RAD),
                0.0,
                eyeHeight,
            )
        }
        return PoleScene(
            base = directionTo(baseEast, baseNorth, 0.0, eyeHeight),
            top = directionTo(baseEast, baseNorth, poleHeight, eyeHeight),
            shadowTip = tip,
            shadowClipped = shadow != null && shadow.length > maxShadowLength,
        )
    }
}
