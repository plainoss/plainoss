import SwiftUI
import TunerCore

struct TunerColors: Equatable, Sendable {
    let background: Color
    let surface: Color
    let surface2: Color
    let onSurface: Color
    let muted: Color
    let track: Color
    let flat: Color
    let sharp: Color
    let tuned: Color
    let onTuned: Color
    let isDark: Bool

    func of(_ state: PitchState) -> Color {
        switch state {
        case .idle: return muted
        case .flat: return flat
        case .sharp: return sharp
        case .inTune: return tuned
        }
    }

    static let dark = TunerColors(
        background: Color(red: 0x0E / 255, green: 0x11 / 255, blue: 0x14 / 255),
        surface: Color(red: 0x18 / 255, green: 0x1C / 255, blue: 0x21 / 255),
        surface2: Color(red: 0x23 / 255, green: 0x28 / 255, blue: 0x30 / 255),
        onSurface: Color(red: 0xEE / 255, green: 0xF1 / 255, blue: 0xF3 / 255),
        muted: Color(red: 0x98 / 255, green: 0xA1 / 255, blue: 0xAA / 255),
        track: Color(red: 0x5E / 255, green: 0x68 / 255, blue: 0x73 / 255),
        flat: Color(red: 0xF2 / 255, green: 0xA5 / 255, blue: 0x41 / 255),
        sharp: Color(red: 0x7D / 255, green: 0xA8 / 255, blue: 0xFF / 255),
        tuned: Color(red: 0x43 / 255, green: 0xDE / 255, blue: 0x9B / 255),
        onTuned: Color(red: 0x06 / 255, green: 0x14 / 255, blue: 0x0E / 255),
        isDark: true
    )

    static let black = TunerColors(
        background: .black,
        surface: Color(red: 0x11 / 255, green: 0x13 / 255, blue: 0x16 / 255),
        surface2: Color(red: 0x1B / 255, green: 0x1F / 255, blue: 0x24 / 255),
        onSurface: dark.onSurface,
        muted: dark.muted,
        track: dark.track,
        flat: dark.flat,
        sharp: dark.sharp,
        tuned: dark.tuned,
        onTuned: dark.onTuned,
        isDark: true
    )

    static let light = TunerColors(
        background: Color(red: 0xF4 / 255, green: 0xF6 / 255, blue: 0xF5 / 255),
        surface: .white,
        surface2: Color(red: 0xDC / 255, green: 0xE3 / 255, blue: 0xDF / 255),
        onSurface: Color(red: 0x13 / 255, green: 0x17 / 255, blue: 0x1A / 255),
        muted: Color(red: 0x4F / 255, green: 0x58 / 255, blue: 0x60 / 255),
        track: Color(red: 0x73 / 255, green: 0x7D / 255, blue: 0x85 / 255),
        flat: Color(red: 0x9E / 255, green: 0x4D / 255, blue: 0x00 / 255),
        sharp: Color(red: 0x25 / 255, green: 0x57 / 255, blue: 0xC7 / 255),
        tuned: Color(red: 0x0A / 255, green: 0x73 / 255, blue: 0x49 / 255),
        onTuned: .white,
        isDark: false
    )

    static func resolve(_ choice: ThemeChoice, systemScheme: ColorScheme) -> TunerColors {
        switch choice {
        case .light: return .light
        case .dark: return .dark
        case .black: return .black
        case .system: return systemScheme == .dark ? .dark : .light
        }
    }
}

private struct TunerColorsKey: EnvironmentKey {
    static let defaultValue: TunerColors = .dark
}

extension EnvironmentValues {
    var tunerColors: TunerColors {
        get { self[TunerColorsKey.self] }
        set { self[TunerColorsKey.self] = newValue }
    }
}
