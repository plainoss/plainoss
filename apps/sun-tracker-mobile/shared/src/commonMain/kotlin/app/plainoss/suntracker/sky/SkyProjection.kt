package app.plainoss.suntracker.sky

import kotlin.math.PI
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
data class ScreenPoint(val x: Double, val y: Double, val inFront: Boolean)

/** Near-plane clipped endpoints of a sky segment on screen. */
data class ProjectedSegment(val start: ScreenPoint, val end: ScreenPoint)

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
     * Projects the sky segment between ([az0], [alt0]) and ([az1], [alt1]) after clipping it
     * against the near plane `z = nearZ` in camera space, so segments crossing behind the camera
     * stay accurate and never blow up screen coordinates.
     */
    fun projectSegment(
        pose: CameraPose,
        az0: Double,
        alt0: Double,
        az1: Double,
        alt1: Double,
        nearZ: Double = 0.05,
    ): ProjectedSegment? {
        val d0 = Vec3.fromHorizontal(az0, alt0)
        val d1 = Vec3.fromHorizontal(az1, alt1)
        var x0 = d0.dot(pose.right)
        var y0 = d0.dot(pose.up)
        var z0 = d0.dot(pose.forward)
        var x1 = d1.dot(pose.right)
        var y1 = d1.dot(pose.up)
        var z1 = d1.dot(pose.forward)
        if (z0 <= nearZ && z1 <= nearZ) return null
        if (z0 < nearZ) {
            val t = (nearZ - z0) / (z1 - z0)
            x0 += (x1 - x0) * t
            y0 += (y1 - y0) * t
            z0 = nearZ
        } else if (z1 < nearZ) {
            val t = (nearZ - z1) / (z0 - z1)
            x1 += (x0 - x1) * t
            y1 += (y0 - y1) * t
            z1 = nearZ
        }
        return ProjectedSegment(
            start = ScreenPoint(width / 2 + focal * x0 / z0, height / 2 - focal * y0 / z0, true),
            end = ScreenPoint(width / 2 + focal * x1 / z1, height / 2 - focal * y1 / z1, true),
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
