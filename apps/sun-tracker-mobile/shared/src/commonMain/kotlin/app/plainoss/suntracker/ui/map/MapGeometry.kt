package app.plainoss.suntracker.ui.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** Pure 2D point in pixels. */
data class PointF(val x: Float, val y: Float) {
    operator fun plus(other: PointF): PointF = PointF(x + other.x, y + other.y)
    operator fun minus(other: PointF): PointF = PointF(x - other.x, y - other.y)
    operator fun times(scale: Float): PointF = PointF(x * scale, y * scale)
    operator fun div(divisor: Float): PointF = PointF(x / divisor, y / divisor)
    fun distance(): Float = hypot(x, y)

    companion object {
        val Zero = PointF(0f, 0f)
    }
}

/** Pure axis-aligned bounds in pixels. */
data class BoundsF(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)

    fun contains(point: PointF): Boolean = point.x in left..right && point.y in top..bottom

    fun deflate(delta: Float): BoundsF = BoundsF(left + delta, top + delta, right - delta, bottom - delta)
}

/** Screen geometry for the map overlays; plain math so it is covered by JVM and iOS tests. */
object MapGeometry {
    private const val RAD = PI / 180.0
    private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

    /** Google Maps' world is 256 logical (dp/pt) pixels wide at zoom 0. */
    private const val WORLD_DP_AT_ZOOM_0 = 256.0
    const val MIN_ZOOM = 3.0
    const val MAX_ZOOM = 22.0

    /**
     * Point at [radius] px from [center] in compass direction [azimuth], on a map rotated by
     * [bearing] (the camera bearing; 0 = north up). Mercator keeps local angles, so a ground
     * bearing maps to a screen angle with only the camera rotation removed.
     */
    fun polar(center: PointF, radius: Float, azimuth: Double, bearing: Double = 0.0): PointF {
        val angle = (azimuth - bearing) * RAD
        return PointF(center.x + radius * sin(angle).toFloat(), center.y - radius * cos(angle).toFloat())
    }

    /**
     * Clips segment [a]→[b] to [bounds] (Liang–Barsky). Returns null when the segment lies
     * completely outside; the second point differs from [b] when the segment was cut.
     */
    fun clip(a: PointF, b: PointF, bounds: BoundsF): Pair<PointF, PointF>? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        var t0 = 0f
        var t1 = 1f
        val checks = listOf(
            -dx to a.x - bounds.left,
            dx to bounds.right - a.x,
            -dy to a.y - bounds.top,
            dy to bounds.bottom - a.y,
        )
        for ((p, q) in checks) {
            if (p == 0f) {
                if (q < 0f) return null
                continue
            }
            val r = q / p
            if (p < 0f) {
                if (r > t1) return null
                if (r > t0) t0 = r
            } else {
                if (r < t0) return null
                if (r < t1) t1 = r
            }
        }
        return PointF(a.x + t0 * dx, a.y + t0 * dy) to PointF(a.x + t1 * dx, a.y + t1 * dy)
    }

    /** Zoom at which [meters] on the ground at [latitude] spans [targetDp] on screen. */
    fun zoomForLength(meters: Double, targetDp: Double, latitude: Double): Double {
        val worldMeters = EARTH_CIRCUMFERENCE_M * cos(latitude * RAD).coerceAtLeast(0.01)
        val zoom = ln(worldMeters * targetDp / (WORLD_DP_AT_ZOOM_0 * meters.coerceAtLeast(0.01))) / ln(2.0)
        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    /** Radius of the compass ring: fits the free area around [center], within [minPx]..[maxPx]. */
    fun ringRadius(center: PointF, visible: BoundsF, minPx: Float, maxPx: Float): Float {
        val room = min(min(center.x - visible.left, visible.right - center.x), min(center.y - visible.top, visible.bottom - center.y))
        return room.coerceIn(minPx, maxPx)
    }

    /** Indices of [points] to label so that no two labels are closer than [minDistance] px. */
    fun spacedIndices(points: List<PointF>, minDistance: Float): List<Int> {
        val kept = mutableListOf<Int>()
        points.forEachIndexed { i, p ->
            if (kept.none { hypot(points[it].x - p.x, points[it].y - p.y) < minDistance }) kept += i
        }
        return kept
    }

    /** Index 0..7 of the eight winds clockwise from north. */
    fun windIndex(azimuth: Double): Int = (((azimuth % 360 + 360) % 360 + 22.5) / 45).toInt() % 8

    /**
     * Layout of the side-elevation drawing: the sun on the left shines past a pole whose shadow
     * falls to the right. Returns null when the sun is too low for a shadow.
     */
    fun sideElevation(altitude: Double, width: Float, height: Float): SideElevation? {
        if (altitude < 0.5) return null
        val margin = min(width, height) * 0.08f
        val groundY = height - margin
        val poleX = width * 0.34f
        val poleTop = PointF(poleX, groundY - (groundY - margin) * 0.62f)
        val poleHeight = groundY - poleTop.y
        val a = altitude * RAD
        val shadow = (poleHeight / tan(a)).toFloat()
        val room = width - margin - poleX
        val clipped = shadow > room
        val tipX = poleX + min(shadow, room)
        // The ray meets the ground at the tip, or leaves the drawing at its right edge.
        val rayEnd = if (clipped) PointF(tipX, poleTop.y + (room * tan(a)).toFloat()) else PointF(tipX, groundY)
        val back = min((poleX - margin) / cos(a), (poleTop.y - margin) / sin(a)).toFloat()
        val sun = PointF(poleX - back * cos(a).toFloat(), poleTop.y - back * sin(a).toFloat())
        return SideElevation(groundY, PointF(poleX, groundY), poleTop, tipX, rayEnd, sun, clipped)
    }
}

/** Points of the side-elevation diagram in px; [clipped] when the shadow runs past the drawing. */
data class SideElevation(
    val groundY: Float,
    val poleBase: PointF,
    val poleTop: PointF,
    val shadowTipX: Float,
    val rayEnd: PointF,
    val sun: PointF,
    val clipped: Boolean,
)

/** Shared constants and hit/offset math for dragging the map pin directly. */
object PinDragMath {
    /** How far below the pin its drag grip sits, and how far above the finger a dragged pin rides (dp/pt). */
    const val HANDLE_OFFSET_DP = 56f

    /** Touches within this distance of the pin or its grip pick it up; everything else pans the map (dp/pt). */
    const val GRAB_RADIUS_DP = 32f

    /** True when [touch] is close enough to [target] to grab it. */
    fun isOnPin(touch: PointF, target: PointF?, radiusPx: Float): Boolean =
        target != null && (touch - target).distance() <= radiusPx

    /**
     * Where the pin goes relative to the finger for a drag that starts at [touch]: the grip keeps its
     * offset, and a grab on the pin itself lifts the pin [liftPx] above the finger so it stays visible.
     */
    fun grabOffset(touch: PointF, pin: PointF, liftPx: Float): PointF {
        val offset = pin - touch
        return if (offset.y > -liftPx / 2) PointF(0f, -liftPx) else offset
    }
}
