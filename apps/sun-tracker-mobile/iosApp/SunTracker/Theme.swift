import SunTrackerCore
import SwiftUI

extension Color {
    init(argb: UInt32) {
        let a = Double((argb >> 24) & 0xFF) / 255.0
        let r = Double((argb >> 16) & 0xFF) / 255.0
        let g = Double((argb >> 8) & 0xFF) / 255.0
        let b = Double(argb & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: a)
    }

    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

enum SunPaletteColors {
    static let ink = Color(hex: 0x0B0F1E)
    static let inkSurface = Color(hex: 0x141A2C)
    static let inkContainer = Color(hex: 0x1C2338)
    static let inkHigh = Color(hex: 0x252D46)
    static let panelContent = Color(hex: 0xF1F3FA)
    static let mist = Color(hex: 0xF4F5FA)
    static let amber = Color(hex: 0xFFB547)
    static let amberDeep = Color(hex: 0xB45F00)
    static let darkInkOnAmber = Color(hex: 0x2A1A00)
    static let nightInk = Color(hex: 0xF4F5FA)
    static let dayInk = Color(hex: 0x0F1426)

    static let hudBackground = Color.black.opacity(0.55)

    static func primary(for scheme: ColorScheme) -> Color {
        scheme == .dark ? amber : amberDeep
    }

    static func cardSurface(for scheme: ColorScheme) -> Color {
        scheme == .dark ? inkSurface : Color(hex: 0xEEEFF6)
    }

    static func highContainer(for scheme: ColorScheme) -> Color {
        scheme == .dark ? inkContainer : Color(hex: 0xE8E9F2)
    }
}

enum PhaseColors {
    static let night = Color(hex: 0x0E1430)
    static let astronomical = Color(hex: 0x1F2858)
    static let nautical = Color(hex: 0x34418A)
    static let blue = Color(hex: 0x5468C4)
    static let golden = Color(hex: 0xF2A341)
    static let day = Color(hex: 0xFFD98C)
    static let sun = Color(hex: 0xFFC34D)
    static let sunCore = Color(hex: 0xFFF6DA)
    static let sunLow = Color(hex: 0xFF8A3D)
    static let horizonEvent = Color(hex: 0xF07F4F)
    static let blueHourEvent = Color(hex: 0x7F86D6)
    static let sunrise = Color(hex: 0xF08A3C)
    static let sunset = Color(hex: 0xE0607E)

    static let yearLevelColors: [Color] = [astronomical, nautical, blue, day]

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

    static func ofEvent(_ event: SunEvent) -> Color {
        switch event {
        case .astronomicalDawn, .astronomicalDusk: return astronomical
        case .nauticalDawn, .nauticalDusk: return nautical
        case .civilDawn, .civilDusk: return blue
        case .blueHourMorningEnd, .blueHourEveningStart: return blueHourEvent
        case .sunrise, .sunset: return horizonEvent
        case .goldenHourMorningEnd, .goldenHourEveningStart: return golden
        }
    }
}
