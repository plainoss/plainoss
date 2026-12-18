import Foundation

public enum LengthUnit: String, CaseIterable, Sendable, Hashable {
    case meters = "Meters"
    case feet = "Feet"

    public var metersPerUnit: Double {
        switch self {
        case .meters: return 1.0
        case .feet: return 0.3048
        }
    }

    public var symbol: String {
        switch self {
        case .meters: return "m"
        case .feet: return "ft"
        }
    }

    public func fromMeters(_ meters: Double) -> Double { meters / metersPerUnit }
    public func toMeters(_ value: Double) -> Double { value * metersPerUnit }
}

public struct FormatLabels: Sendable, Equatable {
    public let compass16: [String]
    public let hours: String
    public let minutes: String
    public let seconds: String

    public static let english = FormatLabels()

    public init(
        compass16: [String] = [
            "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW",
        ],
        hours: String = "%1$d h",
        minutes: String = "%1$d min",
        seconds: String = "%1$d s"
    ) {
        precondition(compass16.count == 16, "Need 16 compass points")
        self.compass16 = compass16
        self.hours = hours
        self.minutes = minutes
        self.seconds = seconds
    }

    public func formatHours(_ n: Int64) -> String { hours.replacingOccurrences(of: "%1$d", with: "\(n)") }
    public func formatMinutes(_ n: Int64) -> String { minutes.replacingOccurrences(of: "%1$d", with: "\(n)") }
    public func formatSeconds(_ n: Int64) -> String { seconds.replacingOccurrences(of: "%1$d", with: "\(n)") }

    public var north: String { compass16[0] }
    public var east: String { compass16[4] }
    public var south: String { compass16[8] }
    public var west: String { compass16[12] }
}

/// Deterministic formatting matching Kotlin `Format` (thread-safe: accepts `FormatLabels` explicitly).
public enum SunFormat {
    public static func compass(_ azimuth: Double, labels: FormatLabels = .english) -> String {
        let idx = Int((norm360(azimuth) / 22.5).rounded()) % 16
        return labels.compass16[idx]
    }

    public static func duration(_ millis: Int64, labels: FormatLabels = .english) -> String {
        let totalMinutes = Int64((Double(abs(millis)) / 60_000.0).rounded())
        let h = totalMinutes / 60
        let m = totalMinutes % 60
        if h == 0 { return labels.formatMinutes(m) }
        if m == 0 { return labels.formatHours(h) }
        return "\(labels.formatHours(h)) \(labels.formatMinutes(m))"
    }

    public static func signedDelta(_ millis: Int64, labels: FormatLabels = .english) -> String {
        let sign = millis < 0 ? "−" : "+"
        let totalSeconds = Int64((Double(abs(millis)) / 1_000.0).rounded())
        let m = totalSeconds / 60
        let s = totalSeconds % 60
        if m == 0 {
            return "\(sign)\(labels.formatSeconds(s))"
        }
        return "\(sign)\(labels.formatMinutes(m)) \(labels.formatSeconds(s))"
    }

    public static func degrees(_ value: Double, decimals: Int = 1) -> String {
        "\(fixed(value, decimals: decimals))°"
    }

    public static func signedDegrees(_ value: Double, decimals: Int) -> String {
        let text = degrees(abs(value), decimals: decimals)
        let body = text.hasSuffix("°") ? String(text.dropLast()) : text
        let isZero = body.allSatisfy { $0 == "0" || $0 == "." }
        return (value < 0 && !isZero) ? "−\(text)" : text
    }

    public static func fixed(_ value: Double, decimals: Int) -> String {
        precondition((0...6).contains(decimals), "Unsupported precision: \(decimals)")
        let factor = pow(10.0, Double(decimals))
        let scaled = Int64((abs(value) * factor).rounded())
        let sign = (value < 0 && scaled != 0) ? "-" : ""
        if decimals == 0 { return "\(sign)\(scaled)" }
        let factorInt = Int64(factor)
        let whole = scaled / factorInt
        let frac = scaled % factorInt
        let fracStr = String(frac)
        let padded = String(repeating: "0", count: max(0, decimals - fracStr.count)) + fracStr
        return "\(sign)\(whole).\(padded)"
    }

    public static func length(_ meters: Double, unit: LengthUnit) -> String {
        let value = unit.fromMeters(meters)
        let decimals = value < 10 ? 2 : (value < 100 ? 1 : 0)
        return "\(fixed(value, decimals: decimals)) \(unit.symbol)"
    }

    public static func coordinates(latitude: Double, longitude: Double, labels: FormatLabels = .english) -> String {
        func part(_ v: Double, _ pos: String, _ neg: String) -> String {
            "\(degrees(abs(v), decimals: 4)) \(v >= 0 ? pos : neg)"
        }
        return "\(part(latitude, labels.north, labels.south)), \(part(longitude, labels.east, labels.west))"
    }
}
