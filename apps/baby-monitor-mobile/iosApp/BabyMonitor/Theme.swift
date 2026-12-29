import SwiftUI

/// Color tokens matching Android `Theme.kt` (`Moonlight` and `Horizon`).
struct BabyThemeColors: Equatable, Sendable {
    let bg: Color
    let surface: Color
    let surfaceElevated: Color
    let fg: Color
    let muted: Color
    let accent: Color
    let accentInk: Color
    let ok: Color
    let warn: Color
    let alert: Color
    let divider: Color
    let nightLight: Color
    let isNight: Bool

    /// Deep indigo with warm amber (default identity / nursery / daytime parent).
    static let moonlight = BabyThemeColors(
        bg: Color(red: 0x14 / 255.0, green: 0x15 / 255.0, blue: 0x2E / 255.0),
        surface: Color(red: 0x1F / 255.0, green: 0x21 / 255.0, blue: 0x42 / 255.0),
        surfaceElevated: Color(red: 0x2B / 255.0, green: 0x2D / 255.0, blue: 0x58 / 255.0),
        fg: Color(red: 0xF2 / 255.0, green: 0xED / 255.0, blue: 0xE4 / 255.0),
        muted: Color(red: 0xA6 / 255.0, green: 0xA3 / 255.0, blue: 0xC2 / 255.0),
        accent: Color(red: 0xF4 / 255.0, green: 0xB9 / 255.0, blue: 0x68 / 255.0),
        accentInk: Color(red: 0x2A / 255.0, green: 0x1C / 255.0, blue: 0x05 / 255.0),
        ok: Color(red: 0x8F / 255.0, green: 0xD9 / 255.0, blue: 0xB4 / 255.0),
        warn: Color(red: 0xF0 / 255.0, green: 0xC6 / 255.0, blue: 0x74 / 255.0),
        alert: Color(red: 0xFF / 255.0, green: 0x8F / 255.0, blue: 0x7A / 255.0),
        divider: Color.white.opacity(0.10),
        nightLight: Color(red: 1.0, green: 0.78, blue: 0.45),
        isNight: false
    )

    /// True black with red-shifted text for 3 a.m. parent monitoring.
    static let horizon = BabyThemeColors(
        bg: .black,
        surface: Color(red: 0x11 / 255.0, green: 0x0B / 255.0, blue: 0x09 / 255.0),
        surfaceElevated: Color(red: 0x1E / 255.0, green: 0x13 / 255.0, blue: 0x0F / 255.0),
        fg: Color(red: 0xFF / 255.0, green: 0xB5 / 255.0, blue: 0x9A / 255.0),
        muted: Color(red: 0xA0 / 255.0, green: 0x62 / 255.0, blue: 0x4F / 255.0),
        accent: Color(red: 0xFF / 255.0, green: 0x7A / 255.0, blue: 0x52 / 255.0),
        accentInk: Color(red: 0x1A / 255.0, green: 0x08 / 255.0, blue: 0x00 / 255.0),
        ok: Color(red: 0x6B / 255.0, green: 0x9E / 255.0, blue: 0x68 / 255.0),
        warn: Color(red: 0xE0 / 255.0, green: 0x90 / 255.0, blue: 0x4C / 255.0),
        alert: Color(red: 0xFF / 255.0, green: 0x4B / 255.0, blue: 0x3E / 255.0),
        divider: Color(red: 0xFF / 255.0, green: 0xB5 / 255.0, blue: 0x9A / 255.0).opacity(0.14),
        nightLight: Color(red: 1.0, green: 0.78, blue: 0.45),
        isNight: true
    )

    static func palette(night: Bool) -> BabyThemeColors {
        night ? .horizon : .moonlight
    }

    static func isNightHour(date: Date = Date(), calendar: Calendar = .current) -> Bool {
        let hour = calendar.component(.hour, from: date)
        return hour >= 21 || hour < 7
    }
}

/// Default static Moonlight tokens kept for views that don't switch into Horizon night mode.
enum BabyPalette {
    static let bg = BabyThemeColors.moonlight.bg
    static let surface = BabyThemeColors.moonlight.surface
    static let surfaceElevated = BabyThemeColors.moonlight.surfaceElevated
    static let fg = BabyThemeColors.moonlight.fg
    static let muted = BabyThemeColors.moonlight.muted
    static let accent = BabyThemeColors.moonlight.accent
    static let accentInk = BabyThemeColors.moonlight.accentInk
    static let ok = BabyThemeColors.moonlight.ok
    static let warn = BabyThemeColors.moonlight.warn
    static let alert = BabyThemeColors.moonlight.alert
    static let divider = BabyThemeColors.moonlight.divider
    static let nightLight = BabyThemeColors.moonlight.nightLight
}
