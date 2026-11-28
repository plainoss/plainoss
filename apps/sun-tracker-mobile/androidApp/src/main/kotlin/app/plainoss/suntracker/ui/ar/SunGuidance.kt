package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.sky.CameraPose
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Which way to turn the phone towards an off-screen target. */
enum class Turn(val label: String) { Up("Turn up"), Right("Turn right"), Down("Turn down"), Left("Turn left") }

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
     * Describes the sun relative to where the camera points, e.g. "Sun is 40° to your right
     * and 12° up". Bearing differences are wrapped to ±180° so the shorter turn is named.
     */
    fun describe(pose: CameraPose?, sunAzimuth: Double, sunAltitude: Double): String {
        val position = if (sunAltitude < 0) " The sun is below the horizon." else ""
        if (pose == null) {
            return "Sun at ${Format.degrees(sunAltitude, 0)} altitude, bearing " +
                "${Format.degrees(sunAzimuth, 0)} ${Format.compass(sunAzimuth)}.$position"
        }
        val side = wrap180(sunAzimuth - PoseMath.heading(pose)).roundToInt()
        val rise = (sunAltitude - PoseMath.pitch(pose)).roundToInt()
        val horizontal = when {
            abs(side) <= 2 -> "straight ahead"
            abs(side) >= 178 -> "behind you"
            side > 0 -> "$side° to your right"
            else -> "${-side}° to your left"
        }
        val vertical = when {
            abs(rise) <= 2 -> "level with your view"
            rise > 0 -> "$rise° up"
            else -> "${-rise}° down"
        }
        return "Sun is $horizontal and $vertical.$position"
    }
}
