package app.plainoss.suntracker.ui.ar

import org.jetbrains.compose.resources.StringResource
import app.plainoss.suntracker.resources.*
import app.plainoss.suntracker.sky.CameraPose
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Which way to turn the phone towards an off-screen target. */
enum class Turn(val label: StringResource) {
    Up(Res.string.ar_turn_up),
    Right(Res.string.ar_turn_right),
    Down(Res.string.ar_turn_down),
    Left(Res.string.ar_turn_left),
}

/** A sentence as a string resource and its format arguments, so callers resolve it in the device language. */
data class Phrase(val id: StringResource, val args: List<Any> = emptyList())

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
    fun describe(pose: CameraPose, sunAzimuth: Double, sunAltitude: Double): Phrase {
        val side = wrap180(sunAzimuth - PoseMath.heading(pose)).roundToInt()
        val rise = (sunAltitude - PoseMath.pitch(pose)).roundToInt()
        val horizontal = when {
            abs(side) <= 2 -> 0
            abs(side) >= 178 -> 1
            side > 0 -> 2
            else -> 3
        }
        val vertical = when {
            abs(rise) <= 2 -> 0
            rise > 0 -> 1
            else -> 2
        }
        val args = listOfNotNull(abs(side).takeIf { horizontal >= 2 }, abs(rise).takeIf { vertical >= 1 })
        return Phrase(PHRASES[horizontal][vertical], args)
    }

    /** Rows: ahead, behind, right, left. Columns: level, up, down. */
    private val PHRASES = listOf(
        listOf(Res.string.ar_sun_ahead_level, Res.string.ar_sun_ahead_up, Res.string.ar_sun_ahead_down),
        listOf(Res.string.ar_sun_behind_level, Res.string.ar_sun_behind_up, Res.string.ar_sun_behind_down),
        listOf(Res.string.ar_sun_right_level, Res.string.ar_sun_right_up, Res.string.ar_sun_right_down),
        listOf(Res.string.ar_sun_left_level, Res.string.ar_sun_left_up, Res.string.ar_sun_left_down),
    )
}
