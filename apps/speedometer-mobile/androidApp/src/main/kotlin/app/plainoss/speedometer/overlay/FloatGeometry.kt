package app.plainoss.speedometer.overlay

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A screen side the Float widget rests against. Physical, not start/end: it follows the glass. */
enum class FloatSide { Left, Right }

/** Integer pixel rectangle in display coordinates (left/top inclusive, right/bottom exclusive). */
data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
}

/** Top-left corner of a window in display pixels. */
data class FloatPoint(val x: Int, val y: Int)

/**
 * Float position as fractions of the free space in the usable area: [x] 0 = left edge,
 * 1 = right edge; [y] 0 = top, 1 = bottom. Fractions survive rotation and size changes.
 */
data class FloatFractions(val x: Float, val y: Float) {
    val side: FloatSide get() = if (x < 0.5f) FloatSide.Left else FloatSide.Right

    companion object {
        /** First launch: right edge, upper third (the usable area already excludes the status bar). */
        val Default = FloatFractions(1f, 0.22f)

        /** Saved fractions, or [Default] when the widget was never moved; out-of-range values are clamped. */
        fun of(x: Float?, y: Float?): FloatFractions {
            if (x == null || y == null || !x.isFinite() || !y.isFinite()) return Default
            return FloatFractions(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        }
    }
}

/**
 * Pure placement math for the Float widget: resting positions on the side edges, snapping
 * after a drag (with fling), fractions for persistence and the close-target hit test.
 * All values are pixels; [margin] keeps the widget off the very edge.
 */
object FloatGeometry {
    /** How far ahead a fling is projected vertically, in seconds. */
    const val FLING_PROJECTION_S = 0.12f

    /** Free vertical travel for a widget of height [h]. */
    private fun freeY(h: Int, area: Area, margin: Int) = (area.height - 2 * margin - h).coerceAtLeast(0)

    /** Left x of a widget of width [w] resting on [side]. */
    fun restingX(side: FloatSide, w: Int, area: Area, margin: Int): Int = when (side) {
        FloatSide.Left -> area.left + margin
        FloatSide.Right -> area.right - margin - w
    }

    /** Clamps a top y so a widget of height [h] stays inside the usable area. */
    fun clampY(y: Int, h: Int, area: Area, margin: Int): Int =
        y.coerceIn(area.top + margin, area.top + margin + freeY(h, area, margin))

    /** Resting top-left for [fractions]. */
    fun place(fractions: FloatFractions, w: Int, h: Int, area: Area, margin: Int): FloatPoint {
        val y = area.top + margin + (fractions.y * freeY(h, area, margin)).roundToInt()
        return FloatPoint(restingX(fractions.side, w, area, margin), y)
    }

    /** Fractions for a widget resting at [point]; the side is decided by its centre. */
    fun fractions(point: FloatPoint, w: Int, h: Int, area: Area, margin: Int): FloatFractions {
        val side = sideOf(point.x + w / 2, area)
        val free = freeY(h, area, margin)
        val fy = if (free == 0) 0f else ((point.y - area.top - margin).toFloat() / free).coerceIn(0f, 1f)
        return FloatFractions(if (side == FloatSide.Left) 0f else 1f, fy)
    }

    fun sideOf(centerX: Int, area: Area): FloatSide = if (centerX < area.centerX) FloatSide.Left else FloatSide.Right

    /**
     * Where a released widget settles: the nearest side edge, or the side a fast horizontal
     * fling points to ([vx], [vy] in px/s; [flingPx] the minimum fling speed). The vertical
     * position follows the fling a little and is clamped to the usable area.
     */
    fun snap(point: FloatPoint, w: Int, h: Int, vx: Float, vy: Float, area: Area, margin: Int, flingPx: Float): FloatPoint {
        val side = when {
            abs(vx) >= flingPx && abs(vx) > abs(vy) * 0.5f -> if (vx < 0) FloatSide.Left else FloatSide.Right
            else -> sideOf(point.x + w / 2, area)
        }
        val projected = point.y + (vy * FLING_PROJECTION_S).roundToInt()
        return FloatPoint(restingX(side, w, area, margin), clampY(projected, h, area, margin))
    }

    /** True when a widget centre at ([cx], [cy]) is within [radius] of the close target centre. */
    fun overTarget(cx: Float, cy: Float, targetX: Float, targetY: Float, radius: Float): Boolean =
        hypot(cx - targetX, cy - targetY) <= radius

    /** Keeps a dragged widget at least partly on screen (it may cover the bars while dragged). */
    fun clampDrag(point: FloatPoint, w: Int, h: Int, display: Area): FloatPoint = FloatPoint(
        point.x.coerceIn(display.left - w / 2, display.right - w / 2),
        point.y.coerceIn(display.top, (display.bottom - h).coerceAtLeast(display.top)),
    )
}
