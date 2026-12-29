package app.plainoss.speedometer.trip

import kotlin.math.max
import kotlin.math.min

/**
 * One time bucket of speeds. [offsetMs] is the bucket start relative to the series origin;
 * [count] is how many samples it holds (1 after decoding a saved trip).
 */
data class SeriesPoint(
    val offsetMs: Long,
    val minMps: Double,
    val maxMps: Double,
    val meanMps: Double,
    val count: Int = 1,
) {
    fun merge(other: SeriesPoint): SeriesPoint {
        val n = count + other.count
        return SeriesPoint(
            offsetMs = offsetMs,
            minMps = min(minMps, other.minMps),
            maxMps = max(maxMps, other.maxMps),
            meanMps = (meanMps * count + other.meanMps * other.count) / n,
            count = n,
        )
    }
}

/**
 * Speed over time in fixed-width buckets that keep min, max and mean, so downsampling
 * never shaves off a peak. Two flavours:
 * - [trip]: whole trip, at most 600 buckets; when full, the bucket width doubles.
 * - [recent]: the last 90 s at one-second buckets for the sparkline; origin 0 makes
 *   [SeriesPoint.offsetMs] the absolute elapsed time.
 */
data class SpeedSeries(
    val originMs: Long,
    val bucketMs: Long,
    val maxPoints: Int,
    /** Keep only buckets within this span of the newest one; null keeps all. */
    val windowMs: Long?,
    val points: List<SeriesPoint> = emptyList(),
) {
    init {
        require(bucketMs > 0 && maxPoints >= 2) { "Bad series shape" }
    }

    /** Highest speed seen in the series; 0 when empty. */
    val peakMps: Double
        get() {
            var peak = 0.0
            for (i in points.indices) {
                val v = points[i].maxMps
                if (v > peak) peak = v
            }
            return peak
        }

    /** Adds a speed sample at [elapsedMs]; samples older than the newest bucket are ignored. */
    fun add(elapsedMs: Long, mps: Double): SpeedSeries {
        val offset = elapsedMs - originMs
        if (offset < 0 || !mps.isFinite()) return this
        val start = offset / bucketMs * bucketMs
        val sample = SeriesPoint(start, mps, mps, mps)
        val last = points.lastOrNull()
        var next = when {
            last == null || start > last.offsetMs -> points + sample
            start == last.offsetMs -> points.dropLast(1) + last.merge(sample)
            else -> return this
        }
        windowMs?.let { w -> next = next.dropWhile { it.offsetMs < start - w } }
        var width = bucketMs
        while (next.size > maxPoints) {
            width *= 2
            next = rebucket(next, width)
        }
        return copy(bucketMs = width, points = next)
    }

    companion object {
        const val TRIP_MAX_POINTS = 600
        const val RECENT_WINDOW_MS = 90_000L

        fun trip(startMs: Long) = SpeedSeries(startMs, 1_000L, TRIP_MAX_POINTS, null)

        fun recent() = SpeedSeries(0L, 1_000L, 2 * (RECENT_WINDOW_MS / 1_000L).toInt(), RECENT_WINDOW_MS)

        /** Regroups [points] into buckets [width] wide, aligned to multiples of it. */
        fun rebucket(points: List<SeriesPoint>, width: Long): List<SeriesPoint> {
            val out = ArrayList<SeriesPoint>(points.size / 2 + 1)
            for (p in points) {
                val start = p.offsetMs / width * width
                val last = out.lastOrNull()
                if (last != null && last.offsetMs == start) out[out.size - 1] = last.merge(p) else out += p.copy(offsetMs = start)
            }
            return out
        }

        /**
         * Reduces any point list to at most [maxPoints] by merging neighbours in equal
         * time spans; min/max survive, so the peak is kept.
         */
        fun downsample(points: List<SeriesPoint>, maxPoints: Int): List<SeriesPoint> {
            require(maxPoints >= 1)
            if (points.size <= maxPoints) return points
            var width = max(1L, (points.last().offsetMs - points.first().offsetMs) / maxPoints + 1)
            var out = rebucket(points, width)
            while (out.size > maxPoints) {
                width *= 2
                out = rebucket(points, width)
            }
            return out
        }
    }
}
