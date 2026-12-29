import Foundation

public struct TripDelta: Sendable, Equatable {
    public static let none = TripDelta()

    public let distanceM: Double
    public let movingMs: Int64

    public init(distanceM: Double = 0.0, movingMs: Int64 = 0) {
        self.distanceM = distanceM
        self.movingMs = movingMs
    }

    public static func + (lhs: TripDelta, rhs: TripDelta) -> TripDelta {
        TripDelta(distanceM: lhs.distanceM + rhs.distanceM, movingMs: lhs.movingMs + rhs.movingMs)
    }
}

public struct TrackPoint: Sendable, Equatable {
    public let elapsedMs: Int64
    public let lat: Double
    public let lon: Double
    public let hAccM: Double

    public init(elapsedMs: Int64, lat: Double, lon: Double, hAccM: Double) {
        self.elapsedMs = elapsedMs
        self.lat = lat
        self.lon = lon
        self.hAccM = hAccM
    }
}

public struct TripAccumulator: Sendable, Equatable {
    public static let continuousMs: Int64 = 3_000
    public static let maxGapMs: Int64 = 30_000
    public static let minBridgeM = 5.0
    public static let maxPointAccM = 25.0

    public let lastFixMs: Int64?
    public let lastPoint: TrackPoint?
    public let startPending: TripDelta
    public let stopPending: TripDelta

    public init(
        lastFixMs: Int64? = nil,
        lastPoint: TrackPoint? = nil,
        startPending: TripDelta = .none,
        stopPending: TripDelta = .none
    ) {
        self.lastFixMs = lastFixMs
        self.lastPoint = lastPoint
        self.startPending = startPending
        self.stopPending = stopPending
    }

    public func onFix(
        sample: LocationSample,
        speedMps: Double,
        before: MotionDetector,
        after: MotionDetector,
        autoPause: Bool
    ) -> (TripAccumulator, TripDelta) {
        if let last = lastFixMs, sample.elapsedMs <= last {
            return (self, .none)
        }
        let point: TrackPoint? = sample.hAccM <= Self.maxPointAccM
            ? TrackPoint(elapsedMs: sample.elapsedMs, lat: sample.lat, lon: sample.lon, hAccM: sample.hAccM)
            : nil
        let base = TripAccumulator(lastFixMs: sample.elapsedMs, lastPoint: point ?? lastPoint)
        guard let last = lastFixMs else {
            return (base, .none)
        }
        let dtMs = sample.elapsedMs - last

        if dtMs > Self.continuousMs {
            let bridged = (before.moving && dtMs <= Self.maxGapMs) ? Self.bridge(from: lastPoint, to: point) : .none
            let delta = (!autoPause && dtMs <= Self.maxGapMs)
                ? TripDelta(distanceM: bridged.distanceM, movingMs: dtMs)
                : bridged
            return (base, delta)
        }

        let segment = TripDelta(distanceM: speedMps * Double(dtMs) / 1000.0, movingMs: dtMs)
        var next = base
        let delta: TripDelta
        if after.moving && !before.moving {
            delta = startPending + segment
        } else if after.moving {
            if speedMps < MotionDetector.stopMps {
                next = TripAccumulator(
                    lastFixMs: base.lastFixMs,
                    lastPoint: base.lastPoint,
                    startPending: base.startPending,
                    stopPending: stopPending + segment
                )
                delta = .none
            } else {
                delta = stopPending + segment
            }
        } else if before.moving {
            delta = .none
        } else {
            if after.fastStreak > 0 {
                next = TripAccumulator(
                    lastFixMs: base.lastFixMs,
                    lastPoint: base.lastPoint,
                    startPending: startPending + segment,
                    stopPending: base.stopPending
                )
            }
            delta = .none
        }
        let finalDelta = autoPause ? delta : TripDelta(distanceM: delta.distanceM, movingMs: dtMs)
        return (next, finalDelta)
    }

    private static func bridge(from: TrackPoint?, to: TrackPoint?) -> TripDelta {
        guard let from, let to else { return .none }
        let dtMs = to.elapsedMs - from.elapsedMs
        guard dtMs > 0, dtMs <= maxGapMs else { return .none }
        let d = Geo.distanceM(lat1: from.lat, lon1: from.lon, lat2: to.lat, lon2: to.lon)
        guard d > max(minBridgeM, to.hAccM) else { return .none }
        guard d / (Double(dtMs) / 1000.0) <= SpeedFilter.maxSpeedMps else { return .none }
        return TripDelta(distanceM: d, movingMs: dtMs)
    }
}

public struct TripStats: Sendable, Equatable {
    public let distanceM: Double
    public let movingMs: Int64
    public let elapsedMs: Int64
    public let maxMps: Double
    public let maxAtOffsetMs: Int64?
    public let altMinM: Double?
    public let altMaxM: Double?

    public init(
        distanceM: Double = 0.0,
        movingMs: Int64 = 0,
        elapsedMs: Int64 = 0,
        maxMps: Double = 0.0,
        maxAtOffsetMs: Int64? = nil,
        altMinM: Double? = nil,
        altMaxM: Double? = nil
    ) {
        self.distanceM = distanceM
        self.movingMs = movingMs
        self.elapsedMs = elapsedMs
        self.maxMps = maxMps
        self.maxAtOffsetMs = maxAtOffsetMs
        self.altMinM = altMinM
        self.altMaxM = altMaxM
    }

    public var avgMps: Double? {
        movingMs < 1_000 ? nil : distanceM / (Double(movingMs) / 1000.0)
    }

    public static func + (lhs: TripStats, rhs: TripDelta) -> TripStats {
        TripStats(
            distanceM: lhs.distanceM + rhs.distanceM,
            movingMs: lhs.movingMs + rhs.movingMs,
            elapsedMs: lhs.elapsedMs,
            maxMps: lhs.maxMps,
            maxAtOffsetMs: lhs.maxAtOffsetMs,
            altMinM: lhs.altMinM,
            altMaxM: lhs.altMaxM
        )
    }

    public func withElapsed(_ elapsedMs: Int64) -> TripStats {
        TripStats(
            distanceM: distanceM,
            movingMs: movingMs,
            elapsedMs: elapsedMs,
            maxMps: maxMps,
            maxAtOffsetMs: maxAtOffsetMs,
            altMinM: altMinM,
            altMaxM: altMaxM
        )
    }

    public func withMax(mps: Double, offsetMs: Int64) -> TripStats {
        guard mps > maxMps else { return self }
        return TripStats(
            distanceM: distanceM,
            movingMs: movingMs,
            elapsedMs: elapsedMs,
            maxMps: mps,
            maxAtOffsetMs: offsetMs,
            altMinM: altMinM,
            altMaxM: altMaxM
        )
    }

    public func withAltitude(_ m: Double) -> TripStats {
        TripStats(
            distanceM: distanceM,
            movingMs: movingMs,
            elapsedMs: elapsedMs,
            maxMps: maxMps,
            maxAtOffsetMs: maxAtOffsetMs,
            altMinM: altMinM.map { min($0, m) } ?? m,
            altMaxM: altMaxM.map { max($0, m) } ?? m
        )
    }
}
