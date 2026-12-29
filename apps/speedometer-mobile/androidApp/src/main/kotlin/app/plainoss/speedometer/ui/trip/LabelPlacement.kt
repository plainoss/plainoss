package app.plainoss.speedometer.ui.trip

import kotlin.math.max
import kotlin.math.min

/** An axis-aligned rectangle in canvas pixels. */
data class LabelRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun overlaps(other: LabelRect): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    fun inflate(by: Float) = LabelRect(left - by, top - by, right + by, bottom + by)
}

/** What the chart draws at one x: from [top] (highest pixel, the max) to [bottom] (the min). */
data class InkColumn(val x: Float, val top: Float, val bottom: Float)

/** Where a label goes; [clear] is false when every spot touches the chart and it needs a backing chip. */
data class LabelSpot(val rect: LabelRect, val clear: Boolean)

/** Pure placement of chart labels so the speed line never runs through them; unit tested without a device. */
object LabelPlacement {
    /** Candidate x positions along the line, from the right edge leftwards. */
    private const val SLOTS = 6

    /**
     * Places the "limit N" label of size [width] × [height] next to the dashed limit line at
     * [lineY], inside [plot]. Tries above the line first, right-aligned and then further left,
     * then below it, and takes the first spot clear of [ink] (the drawn series, sorted by x)
     * and of [avoid] (other labels) by [margin]. When no spot is clear, returns the one
     * touching the least ink, marked not [LabelSpot.clear].
     */
    fun limitLabel(
        lineY: Float,
        width: Float,
        height: Float,
        plot: LabelRect,
        gap: Float,
        margin: Float,
        ink: List<InkColumn>,
        avoid: List<LabelRect> = emptyList(),
    ): LabelSpot {
        val usable = (plot.width - width).coerceAtLeast(0f)
        val xs = (0 until SLOTS).map { plot.right - width - usable * it / (SLOTS - 1) }
        val above = lineY - gap - height
        val below = lineY + gap
        val candidates = buildList {
            if (above >= plot.top - height / 2) xs.forEach { add(LabelRect(it, above, it + width, above + height)) }
            if (below + height <= plot.bottom) xs.forEach { add(LabelRect(it, below, it + width, below + height)) }
            if (isEmpty()) add(LabelRect(xs.first(), above, xs.first() + width, above + height))
        }
        var best = candidates.first()
        var bestCost = Float.MAX_VALUE
        for (rect in candidates) {
            val padded = rect.inflate(margin)
            val cost = inkCost(padded, ink) + if (avoid.any { it.overlaps(padded) }) padded.width else 0f
            if (cost == 0f) return LabelSpot(rect, clear = true)
            if (cost < bestCost) {
                best = rect
                bestCost = cost
            }
        }
        return LabelSpot(best, clear = false)
    }

    /**
     * How many horizontal pixels of [rect] the ink crosses. Between two columns the ink is
     * interpolated linearly, as the chart's path draws it.
     */
    fun inkCost(rect: LabelRect, ink: List<InkColumn>): Float {
        if (ink.isEmpty()) return 0f
        if (ink.size == 1) {
            val c = ink[0]
            return if (c.x in rect.left..rect.right && c.top < rect.bottom && c.bottom > rect.top) 1f else 0f
        }
        var cost = 0f
        for (i in 0 until ink.size - 1) {
            val a = ink[i]
            val b = ink[i + 1]
            val x0 = max(a.x, rect.left)
            val x1 = min(b.x, rect.right)
            if (x0 > x1) continue
            fun at(x: Float, ya: Float, yb: Float) = if (b.x == a.x) ya else ya + (yb - ya) * (x - a.x) / (b.x - a.x)
            val top = min(at(x0, a.top, b.top), at(x1, a.top, b.top))
            val bottom = max(at(x0, a.bottom, b.bottom), at(x1, a.bottom, b.bottom))
            if (top < rect.bottom && bottom > rect.top) cost += max(x1 - x0, 1f)
        }
        return cost
    }
}
