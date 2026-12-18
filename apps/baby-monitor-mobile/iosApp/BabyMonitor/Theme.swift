import SwiftUI

/// Moonlight (nursery) and Horizon (parent) palettes matching Android `Theme.kt`.
enum BabyPalette {
    static let bg = Color(red: 0x10 / 255.0, green: 0x11 / 255.0, blue: 0x24 / 255.0)
    static let surface = Color(red: 0x19 / 255.0, green: 0x1B / 255.0, blue: 0x35 / 255.0)
    static let surfaceElevated = Color(red: 0x23 / 255.0, green: 0x25 / 255.0, blue: 0x46 / 255.0)
    static let fg = Color(red: 0xF2 / 255.0, green: 0xED / 255.0, blue: 0xE4 / 255.0)
    static let muted = Color(red: 0xA9 / 255.0, green: 0xA5 / 255.0, blue: 0xC2 / 255.0)
    static let accent = Color(red: 0xF4 / 255.0, green: 0xB9 / 255.0, blue: 0x68 / 255.0)
    static let ok = Color(red: 0x6B / 255.0, green: 0xCF / 255.0, blue: 0x9B / 255.0)
    static let warn = Color(red: 0xF5 / 255.0, green: 0xA6 / 255.0, blue: 0x5B / 255.0)
    static let alert = Color(red: 0xF0 / 255.0, green: 0x6D / 255.0, blue: 0x6D / 255.0)
    static let divider = Color.white.opacity(0.10)
    static let nightLight = Color(red: 1.0, green: 0.78, blue: 0.45)
}
