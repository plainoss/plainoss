package app.plainoss.speedometer.trip

/** A stretch of the trip with the speed alert active, as offsets from trip start. */
data class OverLimitSegment(val startOffsetMs: Long, val endOffsetMs: Long) {
    val durationMs: Long get() = endOffsetMs - startOffsetMs
}

/**
 * A finished trip as shown in the summary and saved in history. By design it holds no
 * coordinates or route: only times, totals, the downsampled speed series and the
 * over-limit stretches.
 */
data class TripSummary(
    /** Wall-clock start, epoch milliseconds (also the natural file/sort key). */
    val startEpochMs: Long,
    /** Wall-clock end, epoch milliseconds. */
    val endEpochMs: Long,
    /** Time from start to end excluding manual pauses. */
    val durationMs: Long,
    val movingMs: Long,
    val distanceM: Double,
    val maxMps: Double,
    /** Offset from start of the max, for the chart marker; null when no max was recorded. */
    val maxAtOffsetMs: Long? = null,
    val altMinM: Double? = null,
    val altMaxM: Double? = null,
    /** Speed alert limit when the trip ended; null when the alert was off. */
    val limitMps: Double? = null,
    /** Speed over time, offsets from start, at most 600 points. */
    val series: List<SeriesPoint> = emptyList(),
    val overLimit: List<OverLimitSegment> = emptyList(),
) {
    /** Moving average, null when the trip never moved. */
    val avgMps: Double? get() = if (movingMs < 1_000) null else distanceM / (movingMs / 1000.0)

    /** Wall-clock span from start to end, including pauses: the chart's x range. */
    val spanMs: Long get() = endEpochMs - startEpochMs

    val overLimitMs: Long get() = overLimit.sumOf { it.durationMs }

    /** Too short to be worth saving (under 50 m or never moving): offer Discard first. */
    val isTrivial: Boolean get() = distanceM < 50.0 || movingMs < 10_000
}
