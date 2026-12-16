import SpeedometerShared
import SwiftUI

typealias SharedGaugeStyle = SpeedometerShared.GaugeStyle

struct SpeedColors: Sendable {
    let background: Color
    let surface1: Color
    let surface2: Color
    let surface3: Color
    let line: Color
    let ink: Color
    let muted: Color
    let dim: Color
    let amber: Color
    let onAmber: Color
    let green: Color
    let red: Color
    let onRed: Color
    let sheet: Color

    static let dark = SpeedColors(
        background: Color(red: 0x0A / 255, green: 0x0C / 255, blue: 0x0E / 255),
        surface1: Color(red: 0x13 / 255, green: 0x16 / 255, blue: 0x18 / 255),
        surface2: Color(red: 0x1B / 255, green: 0x1F / 255, blue: 0x22 / 255),
        surface3: Color(red: 0x22 / 255, green: 0x26 / 255, blue: 0x2A / 255),
        line: Color(red: 0x2A / 255, green: 0x30 / 255, blue: 0x35 / 255),
        ink: Color(red: 0xEE / 255, green: 0xF1 / 255, blue: 0xEE / 255),
        muted: Color(red: 0x8A / 255, green: 0x94 / 255, blue: 0x9E / 255),
        dim: Color(red: 0x45 / 255, green: 0x4C / 255, blue: 0x52 / 255),
        amber: Color(red: 0xFF / 255, green: 0xB5 / 255, blue: 0x47 / 255),
        onAmber: Color(red: 0x14 / 255, green: 0x0D / 255, blue: 0x03 / 255),
        green: Color(red: 0x34 / 255, green: 0xD3 / 255, blue: 0x99 / 255),
        red: Color(red: 0xF8 / 255, green: 0x71 / 255, blue: 0x71 / 255),
        onRed: Color(red: 0x1F / 255, green: 0x07 / 255, blue: 0x07 / 255),
        sheet: Color(red: 0x11 / 255, green: 0x14 / 255, blue: 0x17 / 255)
    )

    static let trueBlack = SpeedColors(
        background: .black,
        surface1: dark.surface1,
        surface2: dark.surface2,
        surface3: dark.surface3,
        line: dark.line,
        ink: dark.ink,
        muted: dark.muted,
        dim: dark.dim,
        amber: dark.amber,
        onAmber: dark.onAmber,
        green: dark.green,
        red: dark.red,
        onRed: dark.onRed,
        sheet: dark.sheet
    )

    static func resolve(trueBlack: Bool) -> SpeedColors {
        trueBlack ? .trueBlack : .dark
    }
}

private struct SpeedColorsKey: EnvironmentKey {
    static let defaultValue: SpeedColors = .trueBlack
}

extension EnvironmentValues {
    var speedColors: SpeedColors {
        get { self[SpeedColorsKey.self] }
        set { self[SpeedColorsKey.self] = newValue }
    }
}

enum SpeedTypography {
    static func numeral(size: CGFloat, weight: Font.Weight = .bold) -> Font {
        .system(size: size, weight: weight, design: .rounded).monospacedDigit()
    }

    static func label(size: CGFloat, weight: Font.Weight = .semibold) -> Font {
        .system(size: size, weight: weight, design: .default)
    }
}
