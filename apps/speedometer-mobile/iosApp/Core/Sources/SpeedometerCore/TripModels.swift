import Foundation

public struct OverLimitSegment: Sendable, Equatable {
    public let startOffsetMs: Int64
    public let endOffsetMs: Int64

    public var durationMs: Int64 { endOffsetMs - startOffsetMs }

    public init(startOffsetMs: Int64, endOffsetMs: Int64) {
        self.startOffsetMs = startOffsetMs
        self.endOffsetMs = endOffsetMs
    }
}

public struct TripSummary: Sendable, Equatable, Identifiable {
    public var id: Int64 { startEpochMs }

    public let startEpochMs: Int64
    public let endEpochMs: Int64
    public let durationMs: Int64
    public let movingMs: Int64
    public let distanceM: Double
    public let maxMps: Double
    public let maxAtOffsetMs: Int64?
    public let altMinM: Double?
    public let altMaxM: Double?
    public let limitMps: Double?
    public let series: [SeriesPoint]
    public let overLimit: [OverLimitSegment]

    public var avgMps: Double? {
        movingMs < 1_000 ? nil : distanceM / (Double(movingMs) / 1000.0)
    }

    public var spanMs: Int64 { endEpochMs - startEpochMs }
    public var overLimitMs: Int64 { overLimit.reduce(0) { $0 + $1.durationMs } }
    public var isTrivial: Bool { distanceM < 50.0 || movingMs < 10_000 }

    public init(
        startEpochMs: Int64,
        endEpochMs: Int64,
        durationMs: Int64,
        movingMs: Int64,
        distanceM: Double,
        maxMps: Double,
        maxAtOffsetMs: Int64? = nil,
        altMinM: Double? = nil,
        altMaxM: Double? = nil,
        limitMps: Double? = nil,
        series: [SeriesPoint] = [],
        overLimit: [OverLimitSegment] = []
    ) {
        self.startEpochMs = startEpochMs
        self.endEpochMs = endEpochMs
        self.durationMs = durationMs
        self.movingMs = movingMs
        self.distanceM = distanceM
        self.maxMps = maxMps
        self.maxAtOffsetMs = maxAtOffsetMs
        self.altMinM = altMinM
        self.altMaxM = altMaxM
        self.limitMps = limitMps
        self.series = series
        self.overLimit = overLimit
    }
}
