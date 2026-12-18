package app.plainoss.speedometer.trip

import app.plainoss.speedometer.core.TripStats
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.trip.TripCodec.line

/**
 * A running or paused trip saved so it survives the process being killed. Like
 * [TripSummary] it holds no coordinates: only totals, the speed series and the over-limit
 * stretches.
 *
 * Every time is a duration or a wall-clock instant, never an elapsed-clock stamp: the
 * elapsed clock restarts at a reboot. Offsets ([series], [overLimit],
 * [TripStats.maxAtOffsetMs]) are relative to the trip start, as in [TripSummary].
 */
data class TripCheckpoint(
    /** The trip was manually paused when saved. */
    val paused: Boolean,
    /** Wall-clock start, epoch milliseconds. */
    val startEpochMs: Long,
    /** Wall-clock time of this checkpoint, epoch milliseconds. */
    val savedAtEpochMs: Long,
    /** Time from start to this checkpoint, including pauses (the chart's x range so far). */
    val spanMs: Long,
    val stats: TripStats,
    /** Width of the series buckets, so the restored series keeps growing the same way. */
    val bucketMs: Long,
    /** Speed buckets with their sample counts, so later samples merge with the right weight. */
    val series: List<SeriesPoint>,
    /** Closed stretches over the limit; one in progress is closed at the checkpoint. */
    val overLimit: List<OverLimitSegment>,
) {
    /** True while the trip may be picked up again: saved less than [RESUME_WINDOW_MS] ago. */
    fun resumable(nowEpochMs: Long): Boolean = nowEpochMs - savedAtEpochMs < RESUME_WINDOW_MS

    /** The trip as finished at this checkpoint, for history when it is too old to resume. */
    fun summary(limitMps: Double?) = TripSummary(
        startEpochMs = startEpochMs,
        endEpochMs = startEpochMs + spanMs,
        durationMs = stats.elapsedMs,
        movingMs = stats.movingMs,
        distanceM = stats.distanceM,
        maxMps = stats.maxMps,
        maxAtOffsetMs = stats.maxAtOffsetMs,
        altMinM = stats.altMinM,
        altMaxM = stats.altMaxM,
        limitMps = limitMps,
        series = SpeedSeries.downsample(series, SpeedSeries.TRIP_MAX_POINTS),
        overLimit = overLimit,
    )

    companion object {
        /** A checkpoint older than this is finished into history instead of resumed. */
        const val RESUME_WINDOW_MS = 2 * 60 * 60 * 1000L
    }
}

/**
 * Text form of a [TripCheckpoint], the same style as [TripCodec]:
 *
 * ```
 * speedometer-active-trip 1
 * status=recording
 * start=1764590400000
 * saved=1764592200000
 * span=1800000
 * elapsed=1790000
 * moving=1500000
 * distance=20512.30
 * max=31.20
 * maxAt=900000
 * altMin=512.30
 * altMax=618.00
 * bucket=3000
 * series=0:0:120:85:3,3000:110:210:180:3,...
 * over=1200000-1260000,...
 * ```
 *
 * Series entries add the bucket's sample count as a fifth field. Forward tolerant like
 * [TripCodec]: any version ≥ 1, unknown keys and extra fields ignored, optional keys may be
 * missing. Corrupt text decodes to null.
 */
object TripCheckpointCodec {
    const val MAGIC = "speedometer-active-trip"
    const val VERSION = 1

    fun encode(checkpoint: TripCheckpoint): String = buildString {
        val stats = checkpoint.stats
        append(MAGIC).append(' ').append(VERSION).append('\n')
        line("status", if (checkpoint.paused) "paused" else "recording")
        line("start", checkpoint.startEpochMs.toString())
        line("saved", checkpoint.savedAtEpochMs.toString())
        line("span", checkpoint.spanMs.toString())
        line("elapsed", stats.elapsedMs.toString())
        line("moving", stats.movingMs.toString())
        line("distance", Units.fixed(stats.distanceM, 2))
        line("max", Units.fixed(stats.maxMps, 2))
        stats.maxAtOffsetMs?.let { line("maxAt", it.toString()) }
        stats.altMinM?.let { line("altMin", Units.fixed(it, 2)) }
        stats.altMaxM?.let { line("altMax", Units.fixed(it, 2)) }
        line("bucket", checkpoint.bucketMs.toString())
        if (checkpoint.series.isNotEmpty()) line("series", TripCodec.encodeSeries(checkpoint.series, withCount = true))
        if (checkpoint.overLimit.isNotEmpty()) line("over", TripCodec.encodeOver(checkpoint.overLimit))
    }

    fun decode(text: String?): TripCheckpoint? {
        val fields = TripCodec.readFields(text, MAGIC) ?: return null
        fun long(key: String) = fields[key]?.toLongOrNull()?.takeIf { it >= 0 }
        fun double(key: String) = fields[key]?.toDoubleOrNull()?.takeIf { it.isFinite() }

        val start = long("start") ?: return null
        val saved = long("saved") ?: return null
        val span = long("span") ?: return null
        val elapsed = long("elapsed") ?: return null
        val moving = long("moving") ?: return null
        val distance = double("distance")?.takeIf { it >= 0 } ?: return null
        val altMin = double("altMin")
        val altMax = double("altMax")
        return TripCheckpoint(
            paused = fields["status"] == "paused",
            startEpochMs = start,
            savedAtEpochMs = saved,
            spanMs = span,
            stats = TripStats(
                distanceM = distance,
                movingMs = moving.coerceAtMost(elapsed),
                elapsedMs = elapsed,
                maxMps = double("max")?.coerceAtLeast(0.0) ?: 0.0,
                maxAtOffsetMs = long("maxAt"),
                // Both or neither, as the engine keeps them.
                altMinM = altMin?.takeIf { altMax != null },
                altMaxM = altMax?.takeIf { altMin != null },
            ),
            bucketMs = long("bucket")?.takeIf { it > 0 } ?: DEFAULT_BUCKET_MS,
            series = TripCodec.decodeSeries(fields["series"], readCount = true),
            overLimit = TripCodec.decodeOver(fields["over"]),
        )
    }

    private const val DEFAULT_BUCKET_MS = 1_000L
}
