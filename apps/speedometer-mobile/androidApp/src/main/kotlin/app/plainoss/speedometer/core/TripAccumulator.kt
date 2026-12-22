package app.plainoss.speedometer.core

import kotlin.math.max

/** Distance and moving time added by one fix. */
data class TripDelta(val distanceM: Double = 0.0, val movingMs: Long = 0) {
    operator fun plus(other: TripDelta) = TripDelta(distanceM + other.distanceM, movingMs + other.movingMs)

    companion object {
        val NONE = TripDelta()
    }
}

/** A fix position kept only in memory to bridge signal gaps; never stored. */
data class TrackPoint(val elapsedMs: Long, val lat: Double, val lon: Double, val hAccM: Double)

/**
 * Turns fixes into distance and moving time. Feeds both the odometer and the trip, which
 * is why it emits increments ([TripDelta]) instead of totals.
 *
 * - Fixes ≤ 3 s apart while moving add filtered speed × Δt.
 * - Gaps of 3–30 s after moving (a tunnel) add the straight-line distance between the two
 *   fixes, if it exceeds max(5 m, accuracy) and implies ≤ 120 m/s; their time counts as moving.
 * - Nothing is added while stopped. The intervals that confirm a start (two fast fixes) are
 *   credited once motion is confirmed; the intervals that confirm a stop (5 s slow) are
 *   dropped once the stop is confirmed, so a red light freezes moving time exactly.
 * - With auto-pause off, every interval up to 30 s counts as moving time; distance still
 *   only accrues while moving.
 */
data class TripAccumulator(
    val lastFixMs: Long? = null,
    /** Last fix accurate enough to bridge a gap from. */
    val lastPoint: TrackPoint? = null,
    val startPending: TripDelta = TripDelta.NONE,
    val stopPending: TripDelta = TripDelta.NONE,
) {
    fun onFix(
        sample: LocationSample,
        speedMps: Double,
        before: MotionDetector,
        after: MotionDetector,
        autoPause: Boolean,
    ): Pair<TripAccumulator, TripDelta> {
        val last = lastFixMs
        if (last != null && sample.elapsedMs <= last) return this to TripDelta.NONE
        val point = if (sample.hAccM <= MAX_POINT_ACC_M) {
            TrackPoint(sample.elapsedMs, sample.lat, sample.lon, sample.hAccM)
        } else {
            null
        }
        val base = TripAccumulator(lastFixMs = sample.elapsedMs, lastPoint = point ?: lastPoint)
        if (last == null) return base to TripDelta.NONE
        val dtMs = sample.elapsedMs - last

        if (dtMs > CONTINUOUS_MS) {
            val bridged = if (before.moving && dtMs <= MAX_GAP_MS) bridge(lastPoint, point) else TripDelta.NONE
            val delta = if (!autoPause && dtMs <= MAX_GAP_MS) bridged.copy(movingMs = dtMs) else bridged
            return base to delta
        }

        val segment = TripDelta(speedMps * dtMs / 1000.0, dtMs)
        var next = base
        val delta = when {
            after.moving && !before.moving -> startPending + segment
            after.moving -> if (speedMps < MotionDetector.STOP_MPS) {
                next = base.copy(stopPending = stopPending + segment)
                TripDelta.NONE
            } else {
                stopPending + segment
            }
            before.moving -> TripDelta.NONE // stop confirmed: drop the slow tail
            else -> {
                if (after.fastStreak > 0) next = base.copy(startPending = startPending + segment)
                TripDelta.NONE
            }
        }
        return next to if (autoPause) delta else delta.copy(movingMs = dtMs)
    }

    private fun bridge(from: TrackPoint?, to: TrackPoint?): TripDelta {
        if (from == null || to == null) return TripDelta.NONE
        val dtMs = to.elapsedMs - from.elapsedMs
        if (dtMs <= 0 || dtMs > MAX_GAP_MS) return TripDelta.NONE
        val d = Geo.distanceM(from.lat, from.lon, to.lat, to.lon)
        if (d <= max(MIN_BRIDGE_M, to.hAccM)) return TripDelta.NONE
        if (d / (dtMs / 1000.0) > SpeedFilter.MAX_SPEED_MPS) return TripDelta.NONE
        return TripDelta(d, dtMs)
    }

    companion object {
        const val CONTINUOUS_MS = 3_000L
        const val MAX_GAP_MS = 30_000L
        const val MIN_BRIDGE_M = 5.0
        const val MAX_POINT_ACC_M = 25.0
    }
}

/**
 * Running totals for a trip. Average is distance over moving time; max only counts fixes
 * whose speed is trustworthy (see SpeedActions).
 */
data class TripStats(
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    /** Time since start, excluding manual pauses. */
    val elapsedMs: Long = 0,
    val maxMps: Double = 0.0,
    /** Offset from trip start of the max; null before any. */
    val maxAtOffsetMs: Long? = null,
    val altMinM: Double? = null,
    val altMaxM: Double? = null,
) {
    /** Moving average; null until a second of moving time exists. */
    val avgMps: Double? get() = if (movingMs < 1_000) null else distanceM / (movingMs / 1000.0)

    operator fun plus(delta: TripDelta) = copy(distanceM = distanceM + delta.distanceM, movingMs = movingMs + delta.movingMs)

    fun withMax(mps: Double, offsetMs: Long) = if (mps > maxMps) copy(maxMps = mps, maxAtOffsetMs = offsetMs) else this

    fun withAltitude(m: Double) = copy(
        altMinM = altMinM?.let { minOf(it, m) } ?: m,
        altMaxM = altMaxM?.let { maxOf(it, m) } ?: m,
    )
}
