import Foundation

public enum DistanceUnit: String, CaseIterable, Identifiable, Sendable, Codable {
    case meters = "METERS"
    case centimeters = "CENTIMETERS"
    case millimeters = "MILLIMETERS"
    case inches = "INCHES"
    case feet = "FEET"
    case yards = "YARDS"

    public var id: String { rawValue }

    public var symbol: String {
        switch self {
        case .meters: "m"
        case .centimeters: "cm"
        case .millimeters: "mm"
        case .inches: "in"
        case .feet: "ft"
        case .yards: "yd"
        }
    }

    public var metersPerUnit: Double {
        switch self {
        case .meters: 1.0
        case .centimeters: 0.01
        case .millimeters: 0.001
        case .inches: 0.0254
        case .feet: 0.3048
        case .yards: 0.9144
        }
    }
}

public enum AngleUnit: String, CaseIterable, Identifiable, Sendable, Codable {
    case degrees = "DEGREES"
    case radians = "RADIANS"

    public var id: String { rawValue }

    public var symbol: String {
        switch self {
        case .degrees: "°"
        case .radians: "rad"
        }
    }
}

public func convertDistance(_ value: Double, from fromUnit: DistanceUnit, to toUnit: DistanceUnit) -> Double {
    value * fromUnit.metersPerUnit / toUnit.metersPerUnit
}

public func convertAreaFromMeters(_ squareMeters: Double, to toUnit: DistanceUnit) -> Double {
    squareMeters / (toUnit.metersPerUnit * toUnit.metersPerUnit)
}

public func convertArea(_ value: Double, from fromUnit: DistanceUnit, to toUnit: DistanceUnit) -> Double {
    convertAreaFromMeters(value * fromUnit.metersPerUnit * fromUnit.metersPerUnit, to: toUnit)
}

public func convertAngle(_ value: Double, from fromUnit: AngleUnit, to toUnit: AngleUnit) -> Double {
    if fromUnit == toUnit { return value }
    return toUnit == .radians ? value * .pi / 180.0 : value * 180.0 / .pi
}

public func formatDistance(_ meters: Double, unit: DistanceUnit, decimals: Int = 2) -> String {
    "\(decimalString(meters / unit.metersPerUnit, decimals: decimals)) \(unit.symbol)"
}

public func formatArea(_ squareMeters: Double, unit: DistanceUnit, decimals: Int = 2) -> String {
    "\(decimalString(convertAreaFromMeters(squareMeters, to: unit), decimals: decimals)) \(unit.symbol)²"
}

/// Input is always degrees, including when the requested display is radians.
public func formatAngle(_ degrees: Double, unit: AngleUnit = .degrees, decimals: Int = 1) -> String {
    if unit == .radians {
        return "\(decimalString(convertAngle(degrees, from: .degrees, to: unit), decimals: decimals + 1)) rad"
    }
    return "\(decimalString(degrees, decimals: decimals))°"
}

/// Locale-independent decimal formatting matching Kotlin Core; suppresses trailing zeroes.
private func decimalString(_ value: Double, decimals: Int) -> String {
    precondition((0...9).contains(decimals), "Decimal places must be between 0 and 9")
    if !value.isFinite { return "—" }
    let factor = pow(10.0, Double(decimals))
    let scaled = floor(abs(value) * factor + 0.5)
    if scaled == 0.0 { return "0" }
    if scaled >= Double(Int64.max) { return String(value) }
    var digits = String(Int64(scaled))
    if digits.count < decimals + 1 {
        digits = String(repeating: "0", count: decimals + 1 - digits.count) + digits
    }
    let unsigned: String
    if decimals == 0 {
        unsigned = digits
    } else {
        let idx = digits.index(digits.endIndex, offsetBy: -decimals)
        var raw = "\(digits[..<idx]).\(digits[idx...])"
        while raw.last == "0" { raw.removeLast() }
        if raw.last == "." { raw.removeLast() }
        unsigned = raw
    }
    return value < 0.0 ? "-\(unsigned)" : unsigned
}
