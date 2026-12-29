import SwiftUI
import SpeedometerCore

/// Instrument palette matching `specs/speedometer/SPEC.md`.
/// Dark-only for night driving readability.
public struct SpeedPalette: Sendable {
    public let background: Color
    public let surface1: Color
    public let surface2: Color
    public let surface3: Color
    public let sheet: Color
    public let line: Color
    public let ink: Color
    public let muted: Color
    public let dim: Color
    public let track: Color
    public let amber: Color
    public let onAmber: Color
    public let red: Color
    public let onRed: Color
    public let green: Color
    public let teal: Color

    public static let trueBlack = SpeedPalette(
        background: .black,
        surface1: Color(hex: 0x13171A),
        surface2: Color(hex: 0x1B2024),
        surface3: Color(hex: 0x242A2F),
        sheet: Color(hex: 0x14181B),
        line: Color(hex: 0x262C31),
        ink: Color(hex: 0xEEF1EE),
        muted: Color(hex: 0x8A938F),
        dim: Color(hex: 0x4A524E),
        track: Color(hex: 0x22282C),
        amber: Color(hex: 0xFFB547),
        onAmber: Color(hex: 0x1A1206),
        red: Color(hex: 0xFF5A4E),
        onRed: Color(hex: 0x1A0605),
        green: Color(hex: 0x5FD39A),
        teal: Color(hex: 0x3CC8B4)
    )

    public static let darkGrey = SpeedPalette(
        background: Color(hex: 0x0A0C0E),
        surface1: Color(hex: 0x15191C),
        surface2: Color(hex: 0x1C2125),
        surface3: Color(hex: 0x232A2F),
        sheet: Color(hex: 0x171B1E),
        line: Color(hex: 0x262C31),
        ink: Color(hex: 0xEEF1EE),
        muted: Color(hex: 0x8A938F),
        dim: Color(hex: 0x4A524E),
        track: Color(hex: 0x22282C),
        amber: Color(hex: 0xFFB547),
        onAmber: Color(hex: 0x1A1206),
        red: Color(hex: 0xFF5A4E),
        onRed: Color(hex: 0x1A0605),
        green: Color(hex: 0x5FD39A),
        teal: Color(hex: 0x3CC8B4)
    )
}

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }

    init(argb: UInt32) {
        self.init(
            .sRGB,
            red: Double((argb >> 16) & 0xFF) / 255.0,
            green: Double((argb >> 8) & 0xFF) / 255.0,
            blue: Double(argb & 0xFF) / 255.0,
            opacity: Double((argb >> 24) & 0xFF) / 255.0
        )
    }
}

private struct SpeedPaletteKey: EnvironmentKey {
    static let defaultValue: SpeedPalette = .trueBlack
}

public extension EnvironmentValues {
    var speedPalette: SpeedPalette {
        get { self[SpeedPaletteKey.self] }
        set { self[SpeedPaletteKey.self] = newValue }
    }
}

public enum GaugeStyle: String, CaseIterable, Identifiable, Sendable, Codable {
    case numeral = "Numeral"
    case dial = "Dial"
    case tape = "Tape"
    case ambient = "Ambient"

    public var id: String { rawValue }

    public var localizedName: String {
        switch self {
        case .numeral: L10n.string("gauge_numeral", default: "Numeral")
        case .dial: L10n.string("gauge_dial", default: "Dial")
        case .tape: L10n.string("gauge_tape", default: "Tape")
        case .ambient: L10n.string("gauge_ambient", default: "Ambient")
        }
    }
}

public enum SpeedFormatting {
    public static let blank = "–"

    public static func unitSymbol(_ unit: SpeedUnit) -> String {
        switch unit {
        case .kmh: L10n.string("unit_kmh", default: "km/h")
        case .mph: L10n.string("unit_mph", default: "mph")
        case .knots: L10n.string("unit_knots", default: "kn")
        }
    }

    public static func distanceSymbol(_ unit: DistanceUnit) -> String {
        switch unit {
        case .kilometers: L10n.string("unit_km", default: "km")
        case .miles: L10n.string("unit_mi", default: "mi")
        case .nauticalMiles: L10n.string("unit_nmi", default: "nmi")
        }
    }

    public static func lengthSymbol(_ unit: LengthUnit) -> String {
        switch unit {
        case .meters: L10n.string("unit_m", default: "m")
        case .feet: L10n.string("unit_ft", default: "ft")
        }
    }

    public static func distance(_ meters: Double, unit: DistanceUnit) -> String {
        let d = Units.distance(meters, unit: unit)
        return "\(d.text) \(distanceSymbol(unit))"
    }

    public static func altitude(_ meters: Double, unit: LengthUnit) -> String {
        "\(Units.altitude(meters, unit: unit)) \(lengthSymbol(unit))"
    }

    public static func heading(_ deg: Double) -> String {
        let points = GeneratedStringArrays.compassPoints8
        let idx = Geo.compassIndex(deg, points: 8)
        let dir = points.indices.contains(idx) ? points[idx] : "N"
        let rounded = Int(Units.roundHalfUp(deg)) % 360
        let norm = rounded < 0 ? rounded + 360 : rounded
        return "\(norm)° \(dir)"
    }

    public static func duration(_ millis: Int64) -> String {
        let h = Units.hms(millis)
        if h.hours > 0 {
            return String(format: "%d:%02d:%02d", h.hours, h.minutes, h.seconds)
        }
        return String(format: "%02d:%02d", h.minutes, h.seconds)
    }

    public static func shortDateTime(_ epochMs: Int64) -> String {
        let date = Date(timeIntervalSince1970: Double(epochMs) / 1000.0)
        return date.formatted(date: .abbreviated, time: .shortened)
    }

    public static func spokenSpeed(_ value: Int, unit: SpeedUnit) -> String {
        let text = "\(value)"
        switch unit {
        case .kmh:
            return L10n.pluralWithText("speak_speed_kmh", text: text, count: value, default: "\(text) kilometres per hour")
        case .mph:
            return L10n.pluralWithText("speak_speed_mph", text: text, count: value, default: "\(text) miles per hour")
        case .knots:
            return L10n.pluralWithText("speak_speed_knots", text: text, count: value, default: "\(text) knots")
        }
    }
}
