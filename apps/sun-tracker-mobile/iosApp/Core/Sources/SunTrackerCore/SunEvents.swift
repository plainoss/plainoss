import Foundation

/// Altitude thresholds that define named moments of the day.
public enum SunEvent: String, CaseIterable, Sendable, Hashable {
    case astronomicalDawn = "AstronomicalDawn"
    case nauticalDawn = "NauticalDawn"
    case civilDawn = "CivilDawn"
    case blueHourMorningEnd = "BlueHourMorningEnd"
    case sunrise = "Sunrise"
    case goldenHourMorningEnd = "GoldenHourMorningEnd"
    case goldenHourEveningStart = "GoldenHourEveningStart"
    case sunset = "Sunset"
    case blueHourEveningStart = "BlueHourEveningStart"
    case civilDusk = "CivilDusk"
    case nauticalDusk = "NauticalDusk"
    case astronomicalDusk = "AstronomicalDusk"

    public var altitude: Double {
        switch self {
        case .astronomicalDawn, .astronomicalDusk: return -18.0
        case .nauticalDawn, .nauticalDusk: return -12.0
        case .civilDawn, .civilDusk: return -6.0
        case .blueHourMorningEnd, .blueHourEveningStart: return -4.0
        case .sunrise, .sunset: return -0.833
        case .goldenHourMorningEnd, .goldenHourEveningStart: return 6.0
        }
    }

    public var rising: Bool {
        switch self {
        case .astronomicalDawn, .nauticalDawn, .civilDawn, .blueHourMorningEnd, .sunrise, .goldenHourMorningEnd:
            return true
        case .goldenHourEveningStart, .sunset, .blueHourEveningStart, .civilDusk, .nauticalDusk, .astronomicalDusk:
            return false
        }
    }
}

public enum PolarCondition: String, Sendable, Equatable {
    case none = "None"
    case midnightSun = "MidnightSun"
    case polarNight = "PolarNight"
}

public struct SunDay: Sendable, Equatable {
    public let dayStartMillis: Int64
    public let dayEndMillis: Int64
    public let events: [SunEvent: Int64]
    public let solarNoonMillis: Int64
    public let noonAltitude: Double
    public let solarMidnightAltitude: Double
    public let dayLengthMillis: Int64
    public let polar: PolarCondition

    public init(
        dayStartMillis: Int64,
        dayEndMillis: Int64,
        events: [SunEvent: Int64],
        solarNoonMillis: Int64,
        noonAltitude: Double,
        solarMidnightAltitude: Double,
        dayLengthMillis: Int64,
        polar: PolarCondition
    ) {
        self.dayStartMillis = dayStartMillis
        self.dayEndMillis = dayEndMillis
        self.events = events
        self.solarNoonMillis = solarNoonMillis
        self.noonAltitude = noonAltitude
        self.solarMidnightAltitude = solarMidnightAltitude
        self.dayLengthMillis = dayLengthMillis
        self.polar = polar
    }

    public subscript(_ event: SunEvent) -> Int64? { events[event] }
    public var sunrise: Int64? { events[.sunrise] }
    public var sunset: Int64? { events[.sunset] }
}

public enum SunEvents {
    private static let stepMillis: Int64 = 5 * 60_000

    public static func forDay(
        dayStartMillis: Int64,
        dayEndMillis: Int64,
        latitude: Double,
        longitude: Double
    ) -> SunDay {
        let altitude: (Int64) -> Double = { t in
            SolarCalculator.position(epochMillis: t, latitude: latitude, longitude: longitude).geometricAltitude
        }
        var times: [Int64] = []
        times.reserveCapacity(305)
        var t = dayStartMillis
        while t < dayEndMillis {
            times.append(t)
            t += stepMillis
        }
        times.append(dayEndMillis)
        let samples = times.map(altitude)

        var events: [SunEvent: Int64] = [:]
        for event in SunEvent.allCases {
            if let crossing = findCrossing(times: times, samples: samples, target: event.altitude, rising: event.rising, altitude: altitude) {
                events[event] = crossing
            }
        }

        var peak = 0
        var trough = 0
        for i in samples.indices {
            if samples[i] > samples[peak] { peak = i }
            if samples[i] < samples[trough] { trough = i }
        }
        let solarNoon = refineExtremum(times: times, index: peak, altitude: altitude, maximum: true)
        let noonAltitude = altitude(solarNoon)
        let midnightAltitude = altitude(refineExtremum(times: times, index: trough, altitude: altitude, maximum: false))

        let horizon = SunEvent.sunrise.altitude
        let polar: PolarCondition
        if samples.allSatisfy({ $0 > horizon }) {
            polar = .midnightSun
        } else if samples.allSatisfy({ $0 <= horizon }) {
            polar = .polarNight
        } else {
            polar = .none
        }

        return SunDay(
            dayStartMillis: dayStartMillis,
            dayEndMillis: dayEndMillis,
            events: events,
            solarNoonMillis: solarNoon,
            noonAltitude: noonAltitude,
            solarMidnightAltitude: midnightAltitude,
            dayLengthMillis: timeAbove(times: times, samples: samples, horizon: horizon, altitude: altitude),
            polar: polar
        )
    }

    private static func findCrossing(
        times: [Int64],
        samples: [Double],
        target: Double,
        rising: Bool,
        altitude: (Int64) -> Double
    ) -> Int64? {
        if samples.count < 2 { return nil }
        if rising {
            for i in 1..<samples.count {
                let a = samples[i - 1] - target
                let b = samples[i] - target
                if a < 0 && b >= 0 {
                    return bisect(start: times[i - 1], end: times[i], target: target, altitude: altitude)
                }
            }
        } else {
            for i in stride(from: samples.count - 1, through: 1, by: -1) {
                let a = samples[i - 1] - target
                let b = samples[i] - target
                if a >= 0 && b < 0 {
                    return bisect(start: times[i - 1], end: times[i], target: target, altitude: altitude)
                }
            }
        }
        return nil
    }

    private static func bisect(start: Int64, end: Int64, target: Double, altitude: (Int64) -> Double) -> Int64 {
        var lo = start
        var hi = end
        let loBelow = altitude(lo) < target
        while hi - lo > 500 {
            let mid = (lo + hi) / 2
            if (altitude(mid) < target) == loBelow {
                lo = mid
            } else {
                hi = mid
            }
        }
        return (lo + hi) / 2
    }

    private static func refineExtremum(times: [Int64], index: Int, altitude: (Int64) -> Double, maximum: Bool) -> Int64 {
        var lo = times[max(0, index - 1)]
        var hi = times[min(times.count - 1, index + 1)]
        while hi - lo > 1_000 {
            let m1 = lo + (hi - lo) / 3
            let m2 = hi - (hi - lo) / 3
            let better = maximum ? (altitude(m1) > altitude(m2)) : (altitude(m1) < altitude(m2))
            if better { hi = m2 } else { lo = m1 }
        }
        return (lo + hi) / 2
    }

    private static func timeAbove(times: [Int64], samples: [Double], horizon: Double, altitude: (Int64) -> Double) -> Int64 {
        var total: Int64 = 0
        guard samples.count >= 2 else { return 0 }
        for i in 1..<samples.count {
            let aUp = samples[i - 1] > horizon
            let bUp = samples[i] > horizon
            if aUp && bUp {
                total += times[i] - times[i - 1]
            } else if aUp {
                total += bisect(start: times[i - 1], end: times[i], target: horizon, altitude: altitude) - times[i - 1]
            } else if bUp {
                total += times[i] - bisect(start: times[i - 1], end: times[i], target: horizon, altitude: altitude)
            }
        }
        return total
    }
}
