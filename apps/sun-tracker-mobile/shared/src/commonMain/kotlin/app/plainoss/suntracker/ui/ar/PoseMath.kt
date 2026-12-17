package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal const val RAD = PI / 180.0
internal const val DEG = 180.0 / PI

/** Wraps an angle in degrees to −180 until 180. */
fun wrap180(degrees: Double): Double = ((degrees + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

/** Wraps an angle in degrees to 0 until 360. */
fun wrap360(degrees: Double): Double = (degrees % 360.0 + 360.0) % 360.0

/**
 * Turns rotation matrices into [CameraPose]s in true-north East-North-Up coordinates.
 *
 * Android's rotation matrix R (row-major, from `SensorManager.getRotationMatrix*`) maps device
 * coordinates to a world frame with X = east, Y = magnetic north, Z = up. Its columns are the
 * device axes in that frame: x̂ to the right of the natural (portrait) screen, ŷ to its top and
 * ẑ out of the screen towards the user. The back camera therefore looks along −R·ẑ.
 */
object PoseMath {
    /**
     * Converts Core Motion's attitude matrix (reference-frame-to-device convention) into the
     * row-major ENU rotation matrix that [cameraPose] expects (device axes as columns in East-North-Up).
     */
    fun enuFromRefToDevice(
        m11: Double, m12: Double, m13: Double,
        m21: Double, m22: Double, m23: Double,
        m31: Double, m32: Double, m33: Double,
    ): DoubleArray = doubleArrayOf(
        -m12, -m22, -m32,
        m11, m21, m31,
        m13, m23, m33,
    )

    /**
     * Converts a device-to-reference attitude matrix into the row-major ENU rotation matrix that
     * [cameraPose] expects.
     */
    fun enuFromDeviceToRef(
        m11: Double, m12: Double, m13: Double,
        m21: Double, m22: Double, m23: Double,
        m31: Double, m32: Double, m33: Double,
    ): DoubleArray = doubleArrayOf(
        -m21, -m22, -m23,
        m11, m12, m13,
        m31, m32, m33,
    )

    /** Alias kept for compatibility with [enuFromRefToDevice]. */
    fun coreMotionEnuRotation(
        m11: Double, m12: Double, m13: Double,
        m21: Double, m22: Double, m23: Double,
        m31: Double, m32: Double, m33: Double,
    ): DoubleArray = enuFromRefToDevice(m11, m12, m13, m21, m22, m23, m31, m32, m33)

    /**
     * Verifies against Core Motion's gravity vector (which points down in the device frame)
     * whether [CMRotationMatrix] maps device->reference (`true`) or reference->device (`false`).
     * Returns null when the device is too flat to distinguish the two conventions.
     */
    fun detectDeviceToRef(
        m13: Double, m23: Double,
        m31: Double, m32: Double, m33: Double,
        gx: Double, gy: Double, gz: Double,
    ): Boolean? {
        if (gx * gx + gy * gy <= 0.04) return null
        val row3DotUp = -(m31 * gx + m32 * gy + m33 * gz)
        val col3DotUp = -(m13 * gx + m23 * gy + m33 * gz)
        if (maxOf(row3DotUp, col3DotUp) <= 0.9) return null
        if (abs(row3DotUp - col3DotUp) <= 0.2) return null
        return row3DotUp > col3DotUp
    }

    /**
     * Camera pose for the device rotation [r] (row-major 3×3) on a display turned by
     * [displayRotation] quarter turns (`Surface.ROTATION_*`), with the magnetic world frame
     * rotated by [declinationDegrees] (east positive) so azimuths are relative to true north.
     */
    fun cameraPose(r: DoubleArray, displayRotation: Int, declinationDegrees: Double): CameraPose {
        require(r.size == 9) { "Rotation matrix must have 9 entries" }
        val x = Vec3(r[0], r[3], r[6])
        val y = Vec3(r[1], r[4], r[7])
        val z = Vec3(r[2], r[5], r[8])
        val (right, up) = when (displayRotation and 3) {
            0 -> x to y
            1 -> -y to x
            2 -> -x to -y
            else -> y to -x
        }
        return CameraPose(
            right = toTrueNorth(right, declinationDegrees),
            up = toTrueNorth(up, declinationDegrees),
            forward = toTrueNorth(-z, declinationDegrees),
        )
    }

    /**
     * Rotates a vector from the magnetic ENU frame into the true-north frame. A direction at
     * magnetic azimuth m has true azimuth m + D, i.e. a clockwise turn by D seen from above:
     * x' = x·cos D + y·sin D, y' = −x·sin D + y·cos D.
     */
    fun toTrueNorth(v: Vec3, declinationDegrees: Double): Vec3 {
        val d = declinationDegrees * RAD
        return Vec3(v.x * cos(d) + v.y * sin(d), -v.x * sin(d) + v.y * cos(d), v.z)
    }

    /** Altitude of the camera axis above the horizon, degrees. */
    fun pitch(pose: CameraPose): Double = asin(pose.forward.z.coerceIn(-1.0, 1.0)) * DEG

    /**
     * Compass heading the user faces, degrees from true north. Taken from the camera axis; when
     * that points almost straight up or down its horizontal part is noise, so the top of the
     * screen (which then points away from the user) decides instead.
     */
    fun heading(pose: CameraPose): Double {
        val f = pose.forward
        val source = if (hypot(f.x, f.y) > 0.2) f else pose.up
        return wrap360(atan2(source.x, source.y) * DEG)
    }

    private operator fun Vec3.unaryMinus() = Vec3(-x, -y, -z)
}
