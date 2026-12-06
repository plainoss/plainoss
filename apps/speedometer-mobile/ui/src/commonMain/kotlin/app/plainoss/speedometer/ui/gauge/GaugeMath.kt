package app.plainoss.speedometer.ui.gauge

import app.plainoss.speedometer.trip.SeriesPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Pure geometry and trend helpers shared by the gauges; unit tested without a device. */
object GaugeMath {
    /** The dial starts at the lower left (135°, clockwise from 3 o'clock) and sweeps 270°. */
    const val DIAL_START_DEG = 135f
    const val DIAL_SWEEP_DEG = 270f

    /** Seconds ahead the Tape's trend vector points. */
    const val TREND_SECONDS = 10

    /** Window of recent speeds the trend is fitted over. */
    const val TREND_WINDOW_MS = 5_000L

    /** Accelerations beyond this are GPS noise for a road vehicle; clamp them. */
    const val MAX_ACCEL_MPS2 = 6.0

    /** Dial angle in degrees for a 0–1 [fraction]; slightly past the ends so the needle can rest on the stops. */
    fun dialAngle(fraction: Float): Float = DIAL_START_DEG + DIAL_SWEEP_DEG * fraction.coerceIn(-0.01f, 1.02f)

    /**
     * Least-squares slope of the mean speed over the last [windowMs] of [points] (offsets in
     * elapsed ms, as in `SpeedState.recent`), in m/s per second. Null with fewer than three
     * points in the window, so a fresh fix does not draw a wild vector.
     */
    fun accel(points: List<SeriesPoint>, nowMs: Long, windowMs: Long = TREND_WINDOW_MS): Double? {
        val recent = points.filter { it.offsetMs >= nowMs - windowMs && it.offsetMs <= nowMs }
        if (recent.size < 3) return null
        val xs = recent.map { it.offsetMs / 1000.0 }
        val ys = recent.map { it.meanMps }
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            num += (xs[i] - mx) * (ys[i] - my)
            den += (xs[i] - mx) * (xs[i] - mx)
        }
        if (den <= 0.0) return null
        return (num / den).coerceIn(-MAX_ACCEL_MPS2, MAX_ACCEL_MPS2)
    }

    /** Speed in [TREND_SECONDS] at the current trend, never below zero. */
    fun predicted(speed: Double, accelPerSecond: Double): Double = (speed + accelPerSecond * TREND_SECONDS).coerceAtLeast(0.0)

    /**
     * Tick values on a moving tape centred on [center] showing [halfSpan] either way, every
     * [step] units, never below [floor].
     */
    fun tapeTicks(center: Double, halfSpan: Double, step: Int, floor: Int = 0): List<Int> {
        require(step > 0) { "step must be positive" }
        val from = maxOf(floor.toDouble(), floor((center - halfSpan) / step) * step).toInt()
        val to = (ceil((center + halfSpan) / step) * step).toInt()
        if (to < from) return emptyList()
        return (from..to step step).toList()
    }

    /** Wraps a heading tick value into 0 until 360. */
    fun wrapDeg(deg: Int): Int = ((deg % 360) + 360) % 360

    /** Speed in whole units minus the limit: positive is over, negative under. */
    fun limitDelta(speed: Int, limit: Int): Int = speed - limit

    /** Signed shortest rotation from [from] to [to] in degrees (−180 to 180), for animating a heading. */
    fun shortestTurn(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180) d -= 360.0
        if (d < -180) d += 360.0
        return if (abs(d) < 1e-9) 0.0 else d
    }
}
