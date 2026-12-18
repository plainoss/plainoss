package app.plainoss.suntracker.ui.ar

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Adaptive spherical smoothing of device rotations. Each update slerps from the previous
 * orientation towards the new one by a fraction that grows with the angle between them:
 * sensor jitter of a fraction of a degree is damped hard, while a deliberate turn of
 * [fastAngleDegrees] or more is followed at once, so the overlay feels steady but not laggy.
 */
class PoseSmoother(
    private val minFraction: Double = 0.12,
    private val fastAngleDegrees: Double = 15.0,
) {
    private var current: Quaternion? = null

    /** Feeds a row-major rotation matrix and returns the smoothed one. */
    fun update(matrix: DoubleArray): DoubleArray = update(matrix, null)

    /**
     * Feeds a row-major rotation matrix and returns the smoothed one. When [maxPhysicalStepDegrees]
     * is provided (from integrated gyroscope rotation rate × dt), sudden magnetometer jumps that
     * far exceed physical device rotation are damped at [minFraction] instead of snapping.
     */
    fun update(matrix: DoubleArray, maxPhysicalStepDegrees: Double?): DoubleArray {
        val target = Quaternion.fromMatrix(matrix)
        val previous = current
        val next = if (previous == null) {
            target
        } else {
            val angle = previous.angleTo(target)
            val fraction = if (
                maxPhysicalStepDegrees != null &&
                maxPhysicalStepDegrees.isFinite() &&
                angle > maxOf(maxPhysicalStepDegrees * 2.5 + 3.0, 6.0)
            ) {
                minFraction
            } else {
                (minFraction + (1 - minFraction) * angle / fastAngleDegrees).coerceIn(minFraction, 1.0)
            }
            previous.slerp(target, fraction)
        }
        current = next
        return next.toMatrix()
    }

    fun reset() {
        current = null
    }
}

/** Unit quaternion (w, x, y, z) for rotation interpolation. */
internal data class Quaternion(val w: Double, val x: Double, val y: Double, val z: Double) {
    fun dot(o: Quaternion) = w * o.w + x * o.x + y * o.y + z * o.z

    /** Rotation angle in degrees between this orientation and [o]. */
    fun angleTo(o: Quaternion): Double = 2 * acos(abs(dot(o)).coerceAtMost(1.0)) * DEG

    /** Shortest-path spherical interpolation; falls back to normalised lerp for tiny angles. */
    fun slerp(to: Quaternion, t: Double): Quaternion {
        var d = dot(to)
        val end = if (d < 0) Quaternion(-to.w, -to.x, -to.y, -to.z).also { d = -d } else to
        if (d > 0.9995) return lerp(end, t).normalized()
        val theta = acos(d)
        val a = sin((1 - t) * theta) / sin(theta)
        val b = sin(t * theta) / sin(theta)
        return Quaternion(a * w + b * end.w, a * x + b * end.x, a * y + b * end.y, a * z + b * end.z)
    }

    private fun lerp(to: Quaternion, t: Double) =
        Quaternion(w + (to.w - w) * t, x + (to.x - x) * t, y + (to.y - y) * t, z + (to.z - z) * t)

    fun normalized(): Quaternion {
        val n = sqrt(dot(this))
        return Quaternion(w / n, x / n, y / n, z / n)
    }

    /** Row-major 3×3 rotation matrix. */
    fun toMatrix(): DoubleArray = doubleArrayOf(
        1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
        2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
        2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y),
    )

    companion object {
        /** Shepperd's method: picks the numerically largest component first. */
        fun fromMatrix(m: DoubleArray): Quaternion {
            val trace = m[0] + m[4] + m[8]
            val q = when {
                trace > 0 -> {
                    val s = sqrt(trace + 1.0) * 2
                    Quaternion(0.25 * s, (m[7] - m[5]) / s, (m[2] - m[6]) / s, (m[3] - m[1]) / s)
                }
                m[0] > m[4] && m[0] > m[8] -> {
                    val s = sqrt(1.0 + m[0] - m[4] - m[8]) * 2
                    Quaternion((m[7] - m[5]) / s, 0.25 * s, (m[1] + m[3]) / s, (m[2] + m[6]) / s)
                }
                m[4] > m[8] -> {
                    val s = sqrt(1.0 + m[4] - m[0] - m[8]) * 2
                    Quaternion((m[2] - m[6]) / s, (m[1] + m[3]) / s, 0.25 * s, (m[5] + m[7]) / s)
                }
                else -> {
                    val s = sqrt(1.0 + m[8] - m[0] - m[4]) * 2
                    Quaternion((m[3] - m[1]) / s, (m[2] + m[6]) / s, (m[5] + m[7]) / s, 0.25 * s)
                }
            }
            return q.normalized()
        }
    }
}
