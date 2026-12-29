import Foundation

public enum LengthUnit: String, CaseIterable, Sendable, Equatable {
    case meters = "Meters"
    case feet = "Feet"

    public var metersPerUnit: Double {
        switch self {
        case .meters: 1.0
        case .feet: 0.3048
        }
    }

    public var symbol: String {
        switch self {
        case .meters: "m"
        case .feet: "ft"
        }
    }

    public func fromMeters(_ meters: Double) -> Double { meters / metersPerUnit }
    public func toMeters(_ value: Double) -> Double { value * metersPerUnit }
}

public enum DistanceUnit: String, CaseIterable, Sendable, Equatable {
    case kilometers = "Kilometers"
    case miles = "Miles"
    case nauticalMiles = "NauticalMiles"

    public var metersPerUnit: Double {
        switch self {
        case .kilometers: 1000.0
        case .miles: 1609.344
        case .nauticalMiles: 1852.0
        }
    }

    public var symbol: String {
        switch self {
        case .kilometers: "km"
        case .miles: "mi"
        case .nauticalMiles: "nmi"
        }
    }

    public func fromMeters(_ meters: Double) -> Double { meters / metersPerUnit }
    public func toMeters(_ value: Double) -> Double { value * metersPerUnit }
}

public enum SpeedUnit: String, CaseIterable, Sendable, Equatable, Codable {
    case kmh = "KMH"
    case mph = "MPH"
    case knots = "KNOTS"

    public var mpsPerUnit: Double {
        switch self {
        case .kmh: 1.0 / 3.6
        case .mph: 0.44704
        case .knots: 1852.0 / 3600.0
        }
    }

    public var symbol: String {
        switch self {
        case .kmh: "km/h"
        case .mph: "mph"
        case .knots: "kn"
        }
    }

    public var distanceUnit: DistanceUnit {
        switch self {
        case .kmh: .kilometers
        case .mph: .miles
        case .knots: .nauticalMiles
        }
    }

    public var altitudeUnit: LengthUnit {
        switch self {
        case .kmh, .knots: .meters
        case .mph: .feet
        }
    }

    public var alertHysteresis: Int {
        switch self {
        case .kmh: 3
        case .mph, .knots: 2
        }
    }

    public var limitRange: ClosedRange<Int> {
        switch self {
        case .kmh: 5...300
        case .mph: 5...200
        case .knots: 5...160
        }
    }

    public var defaultLimit: Int {
        switch self {
        case .kmh: 50
        case .mph: 30
        case .knots: 20
        }
    }

    public var alertHysteresisMps: Double {
        toMps(Double(alertHysteresis))
    }

    public func fromMps(_ mps: Double) -> Double { mps / mpsPerUnit }
    public func toMps(_ value: Double) -> Double { value * mpsPerUnit }

    /// Whole-number speed rounded half up, never negative.
    public func display(_ mps: Double) -> Int {
        Int(floor(fromMps(max(0.0, mps)) + 0.5 + 1e-9))
    }

    /// Cycle order: km/h → mph → kn → km/h.
    public func next() -> SpeedUnit {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }
}

private let mphCountries: Set<String> = [
    "US", "GB", "LR", "MM",
    "PR", "GU", "VI", "AS", "MP", "IM", "JE", "GG",
]

public func defaultSpeedUnit(countryCode: String?) -> SpeedUnit {
    guard let code = countryCode?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
          !code.isEmpty else {
        return .kmh
    }
    return mphCountries.contains(code) ? .mph : .kmh
}

public struct DisplayValue: Sendable, Equatable {
    public let value: Double
    public let decimals: Int

    public init(value: Double, decimals: Int) {
        self.value = value
        self.decimals = decimals
    }

    public var text: String { Units.fixed(value, decimals: decimals) }
}

public struct Hms: Sendable, Equatable {
    public let hours: Int64
    public let minutes: Int
    public let seconds: Int

    public init(hours: Int64, minutes: Int, seconds: Int) {
        self.hours = hours
        self.minutes = minutes
        self.seconds = seconds
    }
}

public enum Units {
    /// Matches Kotlin's `Double.roundToLong()` (IEEE half toward +∞: `floor(x + 0.5)`).
    public static func roundHalfUp(_ value: Double) -> Int64 {
        Int64(floor(value + 0.5))
    }

    /// Trip/odometer distance truncated like a mechanical odometer.
    public static func distance(_ meters: Double, unit: DistanceUnit) -> DisplayValue {
        let v = unit.fromMeters(max(0.0, meters))
        let decimals: Int
        if v < 10.0 {
            decimals = 2
        } else if v < 1000.0 {
            decimals = 1
        } else {
            decimals = 0
        }
        let factor = pow(10.0, Double(decimals))
        return DisplayValue(value: floor(v * factor + 1e-6) / factor, decimals: decimals)
    }

    public static func altitude(_ meters: Double, unit: LengthUnit) -> Int {
        Int(roundHalfUp(unit.fromMeters(meters)))
    }

    public static func limitInUnit(_ limitMps: Double, unit: SpeedUnit) -> Int {
        unit.display(limitMps)
    }

    public static func snapLimit(_ valueInUnit: Double, unit: SpeedUnit) -> Double {
        let raw = Int(floor(valueInUnit + 0.5))
        let clamped = min(max(raw, unit.limitRange.lowerBound), unit.limitRange.upperBound)
        return unit.toMps(Double(clamped))
    }

    public static func stepLimit(_ limitMps: Double?, unit: SpeedUnit, steps: Int) -> Double {
        guard let limitMps else {
            return snapLimit(Double(unit.defaultLimit), unit: unit)
        }
        let current = limitInUnit(limitMps, unit: unit)
        return snapLimit(Double(current + steps), unit: unit)
    }

    public static func hms(_ millis: Int64) -> Hms {
        let total = abs(millis) / 1000
        return Hms(
            hours: total / 3600,
            minutes: Int((total / 60) % 60),
            seconds: Int(total % 60)
        )
    }

    public static func fixed(_ value: Double, decimals: Int) -> String {
        precondition((0...6).contains(decimals), "Unsupported precision: \(decimals)")
        let factor = pow(10.0, Double(decimals))
        let scaled = roundHalfUp(abs(value) * factor)
        let sign = (value < 0 && scaled != 0) ? "-" : ""
        if decimals == 0 {
            return "\(sign)\(scaled)"
        }
        let intFactor = Int64(factor)
        let whole = scaled / intFactor
        let frac = String(scaled % intFactor)
        let paddedFrac = String(repeating: "0", count: max(0, decimals - frac.count)) + frac
        return "\(sign)\(whole).\(paddedFrac)"
    }
}
