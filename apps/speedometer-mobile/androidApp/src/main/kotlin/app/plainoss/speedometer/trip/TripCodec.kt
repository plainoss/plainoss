package app.plainoss.speedometer.trip

import app.plainoss.speedometer.core.Units
import kotlin.math.roundToLong

/**
 * Compact, versioned text form of a [TripSummary], one file per trip:
 *
 * ```
 * speedometer-trip 1
 * start=1764590400000
 * end=1764594000000
 * duration=3540000
 * moving=3000000
 * distance=41234.56
 * max=33.33
 * maxAt=1800000
 * altMin=512.3
 * altMax=618.0
 * limit=13.89
 * series=0:0:120:85,6000:110:210:180,...
 * over=1200000-1260000,...
 * ```
 *
 * Series entries are `Δoffset:min:max:mean` with the offset delta-coded in ms and speeds
 * in cm/s. Distances and altitudes keep two decimals (cm); speeds are cm/s.
 *
 * Forward tolerant: any header version ≥ 1 is read, unknown keys and extra series fields
 * are ignored, optional keys may be missing. A future incompatible format must change the
 * magic word instead of bumping the version. Corrupt files decode to null.
 */
object TripCodec {
    const val MAGIC = "speedometer-trip"
    const val VERSION = 1

    fun encode(trip: TripSummary): String = buildString {
        append(MAGIC).append(' ').append(VERSION).append('\n')
        line("start", trip.startEpochMs.toString())
        line("end", trip.endEpochMs.toString())
        line("duration", trip.durationMs.toString())
        line("moving", trip.movingMs.toString())
        line("distance", Units.fixed(trip.distanceM, 2))
        line("max", Units.fixed(trip.maxMps, 2))
        trip.maxAtOffsetMs?.let { line("maxAt", it.toString()) }
        trip.altMinM?.let { line("altMin", Units.fixed(it, 2)) }
        trip.altMaxM?.let { line("altMax", Units.fixed(it, 2)) }
        trip.limitMps?.let { line("limit", Units.fixed(it, 2)) }
        if (trip.series.isNotEmpty()) line("series", encodeSeries(trip.series, withCount = false))
        if (trip.overLimit.isNotEmpty()) line("over", encodeOver(trip.overLimit))
    }

    fun decode(text: String?): TripSummary? {
        val fields = readFields(text, MAGIC) ?: return null
        fun long(key: String) = fields[key]?.toLongOrNull()?.takeIf { it >= 0 }
        fun double(key: String) = fields[key]?.toDoubleOrNull()?.takeIf { it.isFinite() }

        val start = long("start") ?: return null
        val end = long("end") ?: return null
        val duration = long("duration") ?: return null
        val moving = long("moving") ?: return null
        val distance = double("distance")?.takeIf { it >= 0 } ?: return null
        if (end < start) return null
        return TripSummary(
            startEpochMs = start,
            endEpochMs = end,
            durationMs = duration,
            movingMs = moving,
            distanceM = distance,
            maxMps = double("max")?.coerceAtLeast(0.0) ?: 0.0,
            maxAtOffsetMs = long("maxAt"),
            altMinM = double("altMin"),
            altMaxM = double("altMax"),
            limitMps = double("limit")?.takeIf { it > 0 },
            series = decodeSeries(fields["series"]),
            overLimit = decodeOver(fields["over"]),
        )
    }

    /**
     * Header check plus `key=value` lines (the first occurrence of a key wins). Null when
     * [text] is empty, the magic word differs or the version is not a number ≥ 1.
     */
    internal fun readFields(text: String?, magic: String): Map<String, String>? {
        val lines = text?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toList() ?: return null
        val header = lines.firstOrNull()?.split(' ') ?: return null
        if (header.size < 2 || header[0] != magic) return null
        val version = header[1].toIntOrNull() ?: return null
        if (version < 1) return null
        val fields = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val eq = line.indexOf('=')
            if (eq > 0) fields.getOrPut(line.substring(0, eq)) { line.substring(eq + 1) }
        }
        return fields
    }

    /** `Δoffset:min:max:mean[:count]` entries, speeds in cm/s. */
    internal fun encodeSeries(points: List<SeriesPoint>, withCount: Boolean): String {
        var previous = 0L
        return points.joinToString(",") { p ->
            val delta = p.offsetMs - previous
            previous = p.offsetMs
            val base = "$delta:${cms(p.minMps)}:${cms(p.maxMps)}:${cms(p.meanMps)}"
            if (withCount) "$base:${p.count}" else base
        }
    }

    internal fun encodeOver(segments: List<OverLimitSegment>): String =
        segments.joinToString(",") { "${it.startOffsetMs}-${it.endOffsetMs}" }

    /**
     * All-or-nothing: offsets are delta coded, so one bad entry would shift the rest. With
     * [readCount], a fifth field holds the bucket's sample count (missing or bad → 1).
     */
    internal fun decodeSeries(value: String?, readCount: Boolean = false): List<SeriesPoint> {
        if (value.isNullOrEmpty()) return emptyList()
        var offset = 0L
        val out = ArrayList<SeriesPoint>()
        for (entry in value.split(',')) {
            val f = entry.split(':')
            if (f.size < 4) return emptyList()
            val delta = f[0].toLongOrNull()?.takeIf { it >= 0 } ?: return emptyList()
            val min = f[1].toLongOrNull() ?: return emptyList()
            val max = f[2].toLongOrNull() ?: return emptyList()
            val mean = f[3].toLongOrNull() ?: return emptyList()
            val count = if (readCount) f.getOrNull(4)?.toIntOrNull()?.takeIf { it > 0 } ?: 1 else 1
            offset += delta
            out += SeriesPoint(offset, min / 100.0, max / 100.0, mean / 100.0, count)
        }
        return out
    }

    /** Lenient: segments are independent, so bad ones are skipped. */
    internal fun decodeOver(value: String?): List<OverLimitSegment> {
        if (value.isNullOrEmpty()) return emptyList()
        return value.split(',').mapNotNull { entry ->
            val parts = entry.split('-')
            if (parts.size != 2) return@mapNotNull null
            val a = parts[0].toLongOrNull() ?: return@mapNotNull null
            val b = parts[1].toLongOrNull() ?: return@mapNotNull null
            if (a < 0 || b < a) null else OverLimitSegment(a, b)
        }
    }

    internal fun StringBuilder.line(key: String, value: String) {
        append(key).append('=').append(value).append('\n')
    }

    private fun cms(mps: Double): Long = (mps * 100).roundToLong()
}
