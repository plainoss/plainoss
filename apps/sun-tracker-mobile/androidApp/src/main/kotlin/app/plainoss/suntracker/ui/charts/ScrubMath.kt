package app.plainoss.suntracker.ui.charts

import kotlin.math.abs

/** Snapping and tick detection while scrubbing time across a chart. */
internal object ScrubMath {
    /** [candidate] pulled onto the nearest target within [windowMillis], else unchanged. */
    fun snap(candidate: Long, targets: Collection<Long>, windowMillis: Long): Long =
        targets.filter { abs(it - candidate) <= windowMillis }.minByOrNull { abs(it - candidate) } ?: candidate

    /** True when moving from [from] to [to] passes or lands on any target (but does not merely start on one). */
    fun crossesAny(from: Long, to: Long, targets: Collection<Long>): Boolean =
        from != to && targets.any { it != from && it in minOf(from, to)..maxOf(from, to) }
}
