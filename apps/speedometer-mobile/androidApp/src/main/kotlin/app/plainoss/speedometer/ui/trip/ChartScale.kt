package app.plainoss.speedometer.ui.trip

import app.plainoss.speedometer.trip.TripSummary
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** A value axis from 0 to [max] with grid lines every [step]. */
data class ValueAxis(val max: Double, val step: Double) {
    val lines: List<Double> get() = generateSequence(step) { it + step }.takeWhile { it <= max + step * 1e-6 }.toList()
}

/** Pure axis math for the trip chart; unit tested without a device. */
object ChartScale {
    /** Room above the top speed (or limit) so the max marker and its label fit. */
    const val HEADROOM = 1.15

    /** The smallest 1, 2, 2.5 or 5 × 10ⁿ that is at least [value] (positive). */
    fun niceCeil(value: Double): Double {
        if (value <= 0 || !value.isFinite()) return 1.0
        val magnitude = 10.0.pow(floor(log10(value)))
        val normalized = value / magnitude
        val nice = NICE.first { normalized <= it + 1e-9 }
        return nice * magnitude
    }

    /**
     * Speed axis in display units: covers the top speed and the limit with [HEADROOM], with
     * about [lines] nice grid steps. Never below 10 so a parked trip still has a sensible axis.
     */
    fun speedAxis(maxSpeed: Double, limit: Double?, lines: Int = 4): ValueAxis {
        val top = maxOf(maxSpeed, limit ?: 0.0, 10.0 / HEADROOM) * HEADROOM
        val step = niceCeil(top / lines)
        return ValueAxis(ceil(top / step - 1e-9) * step, step)
    }

    /** Chart x range: the wall-clock span, or at least the last point and one second. */
    fun spanMs(summary: TripSummary): Long {
        val last = summary.series.lastOrNull()?.offsetMs ?: 0L
        return maxOf(summary.spanMs, last, 1_000L)
    }

    /**
     * Time ticks (offsets in ms) at a whole-minute step giving at most [maxTicks] ticks
     * after 0; seconds steps for trips under two minutes. Always starts at 0.
     */
    fun timeTicks(spanMs: Long, maxTicks: Int = 4): List<Long> {
        if (spanMs <= 0) return listOf(0L)
        val step = TIME_STEPS_MS.firstOrNull { spanMs / it <= maxTicks } ?: TIME_STEPS_MS.last()
        return (0..(spanMs / step)).map { it * step }
    }

    private val NICE = doubleArrayOf(1.0, 2.0, 2.5, 5.0, 10.0)

    private val TIME_STEPS_MS = longArrayOf(
        15_000, 30_000, 60_000, 2 * 60_000, 5 * 60_000, 10 * 60_000, 15 * 60_000, 30 * 60_000,
        60 * 60_000, 2 * 60 * 60_000, 3 * 60 * 60_000, 6 * 60 * 60_000, 12 * 60 * 60_000, 24 * 60 * 60_000,
    )
}
