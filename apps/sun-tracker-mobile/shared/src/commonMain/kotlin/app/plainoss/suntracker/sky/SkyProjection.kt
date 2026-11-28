package app.plainoss.suntracker.sky

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

private const val RAD = PI / 180.0
private const val DEG = 180.0 / PI

/** A unit vector in East-North-Up world coordinates. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z

    companion object {
        /** Direction for an azimuth (from north, clockwise) and altitude in degrees. */
        fun fromHorizontal(azimuth: Double, altitude: Double): Vec3 {
            val alt = altitude * RAD
            val az = azimuth * RAD
            return Vec3(cos(alt) * sin(az), cos(alt) * cos(az), sin(alt))
        }
    }
}

/**
 * Camera orientation as three orthonormal axes in East-North-Up coordinates:
 * [right] points to the right of the screen, [up] to the top, [forward] out of the back camera.
 * Platforms fill this from their rotation sensors (Android rotation vector, iOS CoreMotion).
 */
data class CameraPose(val right: Vec3, val up: Vec3, val forward: Vec3) {
    companion object {
        /** Pose for a camera looking at [heading] (true north based) tilted up by [pitch], no roll. */
        fun fromHeadingPitch(heading: Double, pitch: Double, roll: Double = 0.0): CameraPose {
            val forward = Vec3.fromHorizontal(heading, pitch)
            val flatRight = Vec3(cos(heading * RAD), -sin(heading * RAD), 0.0)
            val upNoRoll = Vec3.fromHorizontal(heading, pitch + 90.0)
            val r = roll * RAD
            val right = Vec3(
                flatRight.x * cos(r) + upNoRoll.x * sin(r),
                flatRight.y * cos(r) + upNoRoll.y * sin(r),
                flatRight.z * cos(r) + upNoRoll.z * sin(r),
            )
            val up = Vec3(
                upNoRoll.x * cos(r) - flatRight.x * sin(r),
                upNoRoll.y * cos(r) - flatRight.y * sin(r),
                upNoRoll.z * cos(r) - flatRight.z * sin(r),
            )
            return CameraPose(right, up, forward)
        }
    }
}

/** Screen position in pixels, plus whether the point is in front of the camera. */
data class ScreenPoint(val x: Double, val y: Double, val inFront: Boolean) {
    fun isVisible(width: Double, height: Double): Boolean = inFront && x in 0.0..width && y in 0.0..height
}

/**
 * Pinhole projection of sky directions onto a screen of [width]×[height] pixels whose
 * vertical field of view is [verticalFovDegrees].
 */
class SkyProjection(
    private val width: Double,
    private val height: Double,
    verticalFovDegrees: Double,
) {
    private val focal = (height / 2) / tan(verticalFovDegrees / 2 * RAD)

    val horizontalFovDegrees: Double = 2 * atan((width / 2) / focal) * DEG

    fun project(pose: CameraPose, azimuth: Double, altitude: Double): ScreenPoint {
        val d = Vec3.fromHorizontal(azimuth, altitude)
        val z = d.dot(pose.forward)
        val x = d.dot(pose.right)
        val y = d.dot(pose.up)
        val safeZ = if (z > 1e-6) z else 1e-6
        return ScreenPoint(
            x = width / 2 + focal * x / safeZ,
            y = height / 2 - focal * y / safeZ,
            inFront = z > 0,
        )
    }

    /**
     * Angle (degrees, 0 = up, clockwise) from the screen centre towards a direction that is
     * off screen, for drawing an edge arrow.
     */
    fun directionAngle(pose: CameraPose, azimuth: Double, altitude: Double): Double {
        val d = Vec3.fromHorizontal(azimuth, altitude)
        val x = d.dot(pose.right)
        val y = d.dot(pose.up)
        return (kotlin.math.atan2(x, y) * DEG + 360.0) % 360.0
    }
}
