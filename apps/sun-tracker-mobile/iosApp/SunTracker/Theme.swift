import SunTrackerShared
import SwiftUI
import UIKit

typealias LocalDate = Kotlinx_datetimeLocalDate

enum SunThemeColors {
    static let ink = Color(red: 0x0B / 255, green: 0x0F / 255, blue: 0x1E / 255)
    static let inkSurface = Color(red: 0x14 / 255, green: 0x1A / 255, blue: 0x2C / 255)
    static let inkContainer = Color(red: 0x1C / 255, green: 0x23 / 255, blue: 0x38 / 255)
    static let inkHigh = Color(red: 0x25 / 255, green: 0x2D / 255, blue: 0x46 / 255)
    static let mist = Color(red: 0xF4 / 255, green: 0xF5 / 255, blue: 0xFA / 255)
    static let panelContent = Color(red: 0xF1 / 255, green: 0xF3 / 255, blue: 0xFA / 255)
    static let amber = Color(red: 0xFF / 255, green: 0xB5 / 255, blue: 0x47 / 255)
    static let amberDeep = Color(red: 0x9E / 255, green: 0x52 / 255, blue: 0x00 / 255)
    static let amberTextOnSun = Color(red: 0x2A / 255, green: 0x1A / 255, blue: 0x00 / 255)

    static let nightInk = Color(red: 0xF4 / 255, green: 0xF5 / 255, blue: 0xFA / 255)
    static let dayInk = Color(red: 0x0F / 255, green: 0x14 / 255, blue: 0x26 / 255)
}

enum PhasePalette {
    static let night = Color(red: 0x0E / 255, green: 0x14 / 255, blue: 0x30 / 255)
    static let astronomical = Color(red: 0x1F / 255, green: 0x28 / 255, blue: 0x58 / 255)
    static let nautical = Color(red: 0x34 / 255, green: 0x41 / 255, blue: 0x8A / 255)
    static let blue = Color(red: 0x54 / 255, green: 0x68 / 255, blue: 0xC4 / 255)
    static let golden = Color(red: 0xF2 / 255, green: 0xA3 / 255, blue: 0x41 / 255)
    static let day = Color(red: 0xFF / 255, green: 0xD9 / 255, blue: 0x8C / 255)
    static let sun = Color(red: 0xFF / 255, green: 0xC3 / 255, blue: 0x4D / 255)

    static func of(_ phase: SunPhase) -> Color {
        switch phase {
        case .night: return night
        case .astronomicalTwilight: return astronomical
        case .nauticalTwilight: return nautical
        case .blueHour: return blue
        case .goldenHour: return golden
        case .daylight: return day
        }
    }

    static func uiColor(of phase: SunPhase) -> UIColor {
        switch phase {
        case .night: return UIColor(red: 0x0E / 255, green: 0x14 / 255, blue: 0x30 / 255, alpha: 1)
        case .astronomicalTwilight: return UIColor(red: 0x1F / 255, green: 0x28 / 255, blue: 0x58 / 255, alpha: 1)
        case .nauticalTwilight: return UIColor(red: 0x34 / 255, green: 0x41 / 255, blue: 0x8A / 255, alpha: 1)
        case .blueHour: return UIColor(red: 0x54 / 255, green: 0x68 / 255, blue: 0xC4 / 255, alpha: 1)
        case .goldenHour: return UIColor(red: 0xF2 / 255, green: 0xA3 / 255, blue: 0x41 / 255, alpha: 1)
        case .daylight: return UIColor(red: 0xFF / 255, green: 0xD9 / 255, blue: 0x8C / 255, alpha: 1)
        }
    }

    static func ofEvent(_ event: SunEvent) -> Color {
        switch event {
        case .astronomicalDawn, .astronomicalDusk: return astronomical
        case .nauticalDawn, .nauticalDusk: return nautical
        case .civilDawn, .civilDusk: return blue
        case .blueHourMorningEnd, .blueHourEveningStart: return Color(red: 0x7F / 255, green: 0x86 / 255, blue: 0xD6 / 255)
        case .sunrise, .sunset: return Color(red: 0xF0 / 255, green: 0x7F / 255, blue: 0x4F / 255)
        case .goldenHourMorningEnd, .goldenHourEveningStart: return golden
        }
    }
}

extension Color {
    /// Converts a Kotlin `0xAARRGGBB` ARGB `Int64` color from `SkyPalette` into a SwiftUI `Color`.
    init(argb: Int64) {
        let a = Double((argb >> 24) & 0xFF) / 255.0
        let r = Double((argb >> 16) & 0xFF) / 255.0
        let g = Double((argb >> 8) & 0xFF) / 255.0
        let b = Double(argb & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: a)
    }

    static func lerp(_ a: Color, _ b: Color, t: Double) -> Color {
        let clamped = min(max(t, 0.0), 1.0)
        let ua = UIColor(a)
        let ub = UIColor(b)
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        ua.getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        ub.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return Color(
            red: Double(r1 + (r2 - r1) * clamped),
            green: Double(g1 + (g2 - g1) * clamped),
            blue: Double(b1 + (b2 - b1) * clamped),
            opacity: Double(a1 + (a2 - a1) * clamped)
        )
    }
}
