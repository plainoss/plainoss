package app.plainoss.foundation.geometry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Normalized 2D point in `[0f, 1f]` viewport coordinates (`(0, 0)` top-left, `(1, 1)` bottom-right).
 */
data class NormPoint(
    val x: Float,
    val y: Float,
) {
    fun clamped(): NormPoint = NormPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))

    fun distanceTo(other: NormPoint): Float = hypot(other.x - x, other.y - y)

    fun lerp(other: NormPoint, t: Float): NormPoint =
        NormPoint(x + (other.x - x) * t, y + (other.y - y) * t)
}

/**
 * Normalized axis-aligned rectangle in `[0f, 1f]` viewport coordinates.
 */
data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val center: NormPoint get() = NormPoint((left + right) / 2f, (top + bottom) / 2f)

    fun contains(point: NormPoint): Boolean =
        point.x in left..right && point.y in top..bottom

    fun overlaps(other: NormRect): Boolean =
        max(left, other.left) < min(right, other.right) &&
            max(top, other.top) < min(bottom, other.bottom)
}

/**
 * Normalized line segment between [start] and [end].
 */
data class NormSegment(
    val start: NormPoint,
    val end: NormPoint,
) {
    val length: Float get() = start.distanceTo(end)
    val midpoint: NormPoint get() = start.lerp(end, 0.5f)
}

/**
 * Normalized circular arc with angles measured in degrees clockwise from the +X axis.
 */
data class NormArc(
    val center: NormPoint,
    val radius: Float,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
) {
    /** Samples [steps] + 1 points evenly along the arc for native Canvas path rendering. */
    fun samplePoints(steps: Int = 24): List<NormPoint> {
        require(steps >= 1) { "steps must be >= 1 (got $steps)" }
        return List(steps + 1) { index ->
            val fraction = index.toFloat() / steps.toFloat()
            val rad = (startAngleDeg + sweepAngleDeg * fraction) * (PI / 180.0)
            NormPoint(
                x = center.x + (radius * cos(rad)).toFloat(),
                y = center.y + (radius * sin(rad)).toFloat(),
            )
        }
    }
}
