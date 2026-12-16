package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.sky.CameraPose
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Which way to turn the device towards an off-screen target. */
enum class Turn {
    Up,
    Right,
    Down,
    Left,
}

enum class HorizontalRelative {
    Ahead,
    Behind,
    Right,
    Left,
}

enum class VerticalRelative {
    Level,
    Up,
    Down,
}

/** Structured relative direction from the camera to the sun; UI formats this in the active locale. */
data class RelativeSun(
    val horizontal: HorizontalRelative,
    val vertical: VerticalRelative,
    val horizontalDegrees: Int,
    val verticalDegrees: Int,
)

/** Where to draw an edge arrow: its tip position in pixels and the turn it asks for. */
data class EdgeArrow(val x: Double, val y: Double, val angleDegrees: Double, val turn: Turn)

/** Guidance towards the sun when it is not in view, plus a spoken description of where it is. */
object SunGuidance {
    /**
     * Places an arrow on a rectangle inset by [margin] from the screen edges, where the ray from
     * the centre at [angleDegrees] (0 = up, clockwise, as from `SkyProjection.directionAngle`)
     * leaves it: the ray (sin θ, −cos θ) is scaled by the smaller of the two distances to the
     * vertical and horizontal edges.
     */
    fun edgeArrow(width: Double, height: Double, margin: Double, angleDegrees: Double): EdgeArrow {
        val dx = sin(angleDegrees * RAD)
        val dy = -cos(angleDegrees * RAD)
        val halfW = (width / 2 - margin).coerceAtLeast(0.0)
        val halfH = (height / 2 - margin).coerceAtLeast(0.0)
        val tx = if (abs(dx) < 1e-9) Double.MAX_VALUE else halfW / abs(dx)
        val ty = if (abs(dy) < 1e-9) Double.MAX_VALUE else halfH / abs(dy)
        val t = minOf(tx, ty)
        return EdgeArrow(width / 2 + dx * t, height / 2 + dy * t, wrap360(angleDegrees), turnFor(angleDegrees))
    }

    /** The quarter the arrow points into decides the instruction. */
    fun turnFor(angleDegrees: Double): Turn = when (wrap360(angleDegrees)) {
        in 45.0..135.0 -> Turn.Right
        in 135.0..225.0 -> Turn.Down
        in 225.0..315.0 -> Turn.Left
        else -> Turn.Up
    }

    /**
     * Describes the sun relative to where the camera points, e.g. 40° right and 12° up.
     * Bearing differences are wrapped to ±180° so the shorter turn is named.
     */
    fun describe(pose: CameraPose, sunAzimuth: Double, sunAltitude: Double): RelativeSun {
        val side = wrap180(sunAzimuth - PoseMath.heading(pose)).roundToInt()
        val rise = (sunAltitude - PoseMath.pitch(pose)).roundToInt()
        val horizontal = when {
            abs(side) <= 2 -> HorizontalRelative.Ahead
            abs(side) >= 178 -> HorizontalRelative.Behind
            side > 0 -> HorizontalRelative.Right
            else -> HorizontalRelative.Left
        }
        val vertical = when {
            abs(rise) <= 2 -> VerticalRelative.Level
            rise > 0 -> VerticalRelative.Up
            else -> VerticalRelative.Down
        }
        return RelativeSun(
            horizontal = horizontal,
            vertical = vertical,
            horizontalDegrees = abs(side),
            verticalDegrees = abs(rise),
        )
    }
}
