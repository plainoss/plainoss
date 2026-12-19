import Foundation

public struct TripCheckpoint: Sendable, Equatable {
    public static let resumeWindowMs: Int64 = 2 * 60 * 60 * 1_000

    public let paused: Bool
    public let startEpochMs: Int64
    public let savedAtEpochMs: Int64
    public let spanMs: Int64
    public let stats: TripStats
    public let bucketMs: Int64
    public let series: [SeriesPoint]
    public let overLimit: [OverLimitSegment]

    public init(
        paused: Bool,
        startEpochMs: Int64,
        savedAtEpochMs: Int64,
        spanMs: Int64,
        stats: TripStats,
        bucketMs: Int64,
        series: [SeriesPoint],
        overLimit: [OverLimitSegment]
    ) {
        self.paused = paused
        self.startEpochMs = startEpochMs
        self.savedAtEpochMs = savedAtEpochMs
        self.spanMs = spanMs
        self.stats = stats
        self.bucketMs = bucketMs
        self.series = series
        self.overLimit = overLimit
    }

    public func resumable(nowEpochMs: Int64) -> Bool {
        nowEpochMs - savedAtEpochMs < Self.resumeWindowMs
    }

    public func summary(limitMps: Double?) -> TripSummary {
        TripSummary(
            startEpochMs: startEpochMs,
            endEpochMs: startEpochMs + spanMs,
            durationMs: stats.elapsedMs,
            movingMs: stats.movingMs,
            distanceM: stats.distanceM,
            maxMps: stats.maxMps,
            maxAtOffsetMs: stats.maxAtOffsetMs,
            altMinM: stats.altMinM,
            altMaxM: stats.altMaxM,
            limitMps: limitMps,
            series: SpeedSeries.downsample(series, maxPoints: SpeedSeries.tripMaxPoints),
            overLimit: overLimit
        )
    }
}

public enum TripCheckpointCodec {
    public static let magic = "speedometer-active-trip"
    public static let version = 1
    private static let defaultBucketMs: Int64 = 1_000

    public static func encode(_ checkpoint: TripCheckpoint) -> String {
        let stats = checkpoint.stats
        var out = "\(magic) \(version)\n"
        out += TripCodec.line("status", checkpoint.paused ? "paused" : "recording")
        out += TripCodec.line("start", String(checkpoint.startEpochMs))
        out += TripCodec.line("saved", String(checkpoint.savedAtEpochMs))
        out += TripCodec.line("span", String(checkpoint.spanMs))
        out += TripCodec.line("elapsed", String(stats.elapsedMs))
        out += TripCodec.line("moving", String(stats.movingMs))
        out += TripCodec.line("distance", Units.fixed(stats.distanceM, decimals: 2))
        out += TripCodec.line("max", Units.fixed(stats.maxMps, decimals: 2))
        if let maxAt = stats.maxAtOffsetMs { out += TripCodec.line("maxAt", String(maxAt)) }
        if let altMin = stats.altMinM { out += TripCodec.line("altMin", Units.fixed(altMin, decimals: 2)) }
        if let altMax = stats.altMaxM { out += TripCodec.line("altMax", Units.fixed(altMax, decimals: 2)) }
        out += TripCodec.line("bucket", String(checkpoint.bucketMs))
        if !checkpoint.series.isEmpty {
            out += TripCodec.line("series", TripCodec.encodeSeries(checkpoint.series, withCount: true))
        }
        if !checkpoint.overLimit.isEmpty {
            out += TripCodec.line("over", TripCodec.encodeOver(checkpoint.overLimit))
        }
        return out
    }

    public static func decode(_ text: String?) -> TripCheckpoint? {
        guard let fields = TripCodec.readFields(text, magic: magic) else { return nil }
        func nonNegLong(_ key: String) -> Int64? {
            guard let raw = fields[key], let v = Int64(raw), v >= 0 else { return nil }
            return v
        }
        func finiteDouble(_ key: String) -> Double? {
            guard let raw = fields[key], let v = Double(raw), v.isFinite else { return nil }
            return v
        }

        guard let start = nonNegLong("start"),
              let saved = nonNegLong("saved"),
              let span = nonNegLong("span"),
              let elapsed = nonNegLong("elapsed"),
              let moving = nonNegLong("moving"),
              let distance = finiteDouble("distance"), distance >= 0 else {
            return nil
        }

        let altMin = finiteDouble("altMin")
        let altMax = finiteDouble("altMax")
        let hasBothAlt = altMin != nil && altMax != nil
        let bucket = nonNegLong("bucket").flatMap { $0 > 0 ? $0 : nil } ?? defaultBucketMs

        return TripCheckpoint(
            paused: fields["status"] == "paused",
            startEpochMs: start,
            savedAtEpochMs: saved,
            spanMs: span,
            stats: TripStats(
                distanceM: distance,
                movingMs: min(moving, elapsed),
                elapsedMs: elapsed,
                maxMps: max(0.0, finiteDouble("max") ?? 0.0),
                maxAtOffsetMs: nonNegLong("maxAt"),
                altMinM: hasBothAlt ? altMin : nil,
                altMaxM: hasBothAlt ? altMax : nil
            ),
            bucketMs: bucket,
            series: TripCodec.decodeSeries(fields["series"], readCount: true),
            overLimit: TripCodec.decodeOver(fields["over"])
        )
    }
}
