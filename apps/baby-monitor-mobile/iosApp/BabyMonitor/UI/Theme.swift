import SwiftUI

/**
 * Two palettes matching Android Material 3 & Compose M3.
 * Moonlight is the app's identity: deep indigo with warm amber.
 * Horizon is the 3 a.m. night mode for the parent phone: true black with red-shifted ink.
 */
struct BmColors: Equatable {
    let bg: Color
    let surface: Color
    let surface2: Color
    let fg: Color
    let muted: Color
    let accent: Color
    let accentInk: Color
    let alert: Color
    let ok: Color
    let warn: Color
    let night: Bool

    static let moonlight = BmColors(
        bg: Color(hex: 0x14152E),
        surface: Color(hex: 0x1F2142),
        surface2: Color(hex: 0x2B2D58),
        fg: Color(hex: 0xF2EDE4),
        muted: Color(hex: 0xA6A3C2),
        accent: Color(hex: 0xF4B968),
        accentInk: Color(hex: 0x2A1C05),
        alert: Color(hex: 0xFF8F7A),
        ok: Color(hex: 0x8FD9B4),
        warn: Color(hex: 0xF0C674),
        night: false
    )

    static let horizon = BmColors(
        bg: Color(hex: 0x000000),
        surface: Color(hex: 0x110B09),
        surface2: Color(hex: 0x1E130F),
        fg: Color(hex: 0xFFB59A),
        muted: Color(hex: 0xC4826C),
        accent: Color(hex: 0xFF7A52),
        accentInk: Color(hex: 0x1A0800),
        alert: Color(hex: 0xFF4B3E),
        ok: Color(hex: 0x6B9E68),
        warn: Color(hex: 0xE0904C),
        night: true
    )
}

private struct BmColorsKey: EnvironmentKey {
    static let defaultValue = BmColors.moonlight
}

extension EnvironmentValues {
    var bmColors: BmColors {
        get { self[BmColorsKey.self] }
        set { self[BmColorsKey.self] = newValue }
    }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255.0,
            green: Double((hex >> 8) & 0xFF) / 255.0,
            blue: Double(hex & 0xFF) / 255.0,
            opacity: alpha
        )
    }
}
