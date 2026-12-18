import Foundation

/// The light phase for a sun altitude, from darkest to brightest.
public enum SunPhase: String, CaseIterable, Sendable, Hashable {
    case night = "Night"
    case astronomicalTwilight = "AstronomicalTwilight"
    case nauticalTwilight = "NauticalTwilight"
    case blueHour = "BlueHour"
    case goldenHour = "GoldenHour"
    case daylight = "Daylight"

    public var minAltitude: Double {
        switch self {
        case .night: return -.infinity
        case .astronomicalTwilight: return -18.0
        case .nauticalTwilight: return -12.0
        case .blueHour: return -6.0
        case .goldenHour: return -4.0
        case .daylight: return 6.0
        }
    }

    public static func of(altitude: Double) -> SunPhase {
        for phase in allCases.reversed() {
            if altitude >= phase.minAltitude {
                return phase
            }
        }
        return .night
    }
}

/// A contiguous stretch of one SunPhase inside a day.
public struct PhaseSpan: Sendable, Equatable {
    public let phase: SunPhase
    public let startMillis: Int64
    public let endMillis: Int64

    public init(phase: SunPhase, startMillis: Int64, endMillis: Int64) {
        self.phase = phase
        self.startMillis = startMillis
        self.endMillis = endMillis
    }
}

public enum PhaseTimeline {
    public static func spans(
        day: SunDay,
        latitude: Double,
        longitude: Double,
        stepMinutes: Int = 2
    ) -> [PhaseSpan] {
        let step = Int64(stepMinutes) * 60_000
        var result: [PhaseSpan] = []
        var spanStart = day.dayStartMillis
        var current = SunPhase.of(
            altitude: SolarCalculator.position(epochMillis: spanStart, latitude: latitude, longitude: longitude).geometricAltitude
        )
        var t = spanStart + step
        while t < day.dayEndMillis {
            let phase = SunPhase.of(
                altitude: SolarCalculator.position(epochMillis: t, latitude: latitude, longitude: longitude).geometricAltitude
            )
            if phase != current {
                let boundary = boundaryTime(start: t - step, end: t, from: current, latitude: latitude, longitude: longitude)
                result.append(PhaseSpan(phase: current, startMillis: spanStart, endMillis: boundary))
                spanStart = boundary
                current = phase
            }
            t += step
        }
        result.append(PhaseSpan(phase: current, startMillis: spanStart, endMillis: day.dayEndMillis))
        return result
    }

    private static func boundaryTime(
        start: Int64,
        end: Int64,
        from: SunPhase,
        latitude: Double,
        longitude: Double
    ) -> Int64 {
        var lo = start
        var hi = end
        while hi - lo > 1_000 {
            let mid = (lo + hi) / 2
            let p = SunPhase.of(
                altitude: SolarCalculator.position(epochMillis: mid, latitude: latitude, longitude: longitude).geometricAltitude
            )
            if p == from { lo = mid } else { hi = mid }
        }
        return hi
    }
}
