import Foundation

public struct SpeedMeasurement: Sendable, Equatable {
    public static let maxDopplerAccMps = 2.5
    public static let unknownDopplerAccMps = 1.0
    public static let minSigmaMps = 0.3
    public static let minDeriveMs: Int64 = 500
    public static let maxDeriveMs: Int64 = 5_000
    public static let maxDeriveAccM = 25.0

    public let mps: Double
    public let sigmaMps: Double
    public let doppler: Bool

    public var variance: Double { sigmaMps * sigmaMps }

    public init(mps: Double, sigmaMps: Double, doppler: Bool) {
        self.mps = mps
        self.sigmaMps = sigmaMps
        self.doppler = doppler
    }

    public static func from(sample: LocationSample, previous: LocationSample?) -> SpeedMeasurement? {
        if let doppler = sample.speedMps, doppler.isFinite,
           (sample.speedAccMps == nil || (sample.speedAccMps ?? .infinity) <= maxDopplerAccMps) {
            let sigma = max(sample.speedAccMps ?? unknownDopplerAccMps, minSigmaMps)
            return SpeedMeasurement(mps: max(0.0, doppler), sigmaMps: sigma, doppler: true)
        }
        guard let previous else { return nil }
        let dtMs = sample.elapsedMs - previous.elapsedMs
        guard dtMs >= minDeriveMs && dtMs <= maxDeriveMs else { return nil }
        guard sample.hAccM <= maxDeriveAccM && previous.hAccM <= maxDeriveAccM else { return nil }
        let dt = Double(dtMs) / 1000.0
        let d = Geo.distanceM(lat1: previous.lat, lon1: previous.lon, lat2: sample.lat, lon2: sample.lon)
        let sigma = max((sample.hAccM + previous.hAccM) / dt, minSigmaMps)
        let mps = d <= max(sample.hAccM, previous.hAccM) ? 0.0 : d / dt
        return SpeedMeasurement(mps: mps, sigmaMps: sigma, doppler: false)
    }
}

public struct SpeedFilter: Sendable, Equatable {
    public static let maxSpeedMps = 120.0
    public static let maxAccelMps2 = 15.0
    public static let processNoise = 4.0
    public static let reseedAfter = 3
    public static let zeroClampMps = 0.8

    public let speedMps: Double
    public let variance: Double
    public let updatedAtMs: Int64?
    public let rejectStreak: Int

    public var isReady: Bool { updatedAtMs != nil }
    public var sigmaMps: Double { sqrt(variance) }

    public init(
        speedMps: Double = 0.0,
        variance: Double = 0.0,
        updatedAtMs: Int64? = nil,
        rejectStreak: Int = 0
    ) {
        self.speedMps = speedMps
        self.variance = variance
        self.updatedAtMs = updatedAtMs
        self.rejectStreak = rejectStreak
    }

    public func update(elapsedMs: Int64, measurement m: SpeedMeasurement) -> SpeedFilter {
        guard m.mps.isFinite, m.mps <= Self.maxSpeedMps else { return self }
        guard let last = updatedAtMs else {
            return SpeedFilter(speedMps: m.mps, variance: m.variance, updatedAtMs: elapsedMs)
        }
        guard elapsedMs > last else { return self }
        let dt = Double(elapsedMs - last) / 1000.0
        let jump = abs(m.mps - speedMps)
        if jump > Self.maxAccelMps2 * dt + 2 * m.sigmaMps {
            if rejectStreak + 1 >= Self.reseedAfter {
                return SpeedFilter(speedMps: m.mps, variance: m.variance, updatedAtMs: elapsedMs)
            }
            return SpeedFilter(speedMps: speedMps, variance: variance, updatedAtMs: updatedAtMs, rejectStreak: rejectStreak + 1)
        }
        let predicted = variance + Self.processNoise * dt
        let gain = predicted / (predicted + m.variance)
        return SpeedFilter(
            speedMps: max(0.0, speedMps + gain * (m.mps - speedMps)),
            variance: (1.0 - gain) * predicted,
            updatedAtMs: elapsedMs
        )
    }

    public static func clamp(filtered: Double, dopplerAccMps: Double?) -> Double {
        if filtered < zeroClampMps || (dopplerAccMps != nil && filtered < (dopplerAccMps ?? 0.0)) {
            return 0.0
        }
        return filtered
    }
}
