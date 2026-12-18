import PlainOssUI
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
        muted: Color(red: 0x96 / 255, green: 0x9F / 255, blue: 0x9B / 255),
        dim: Color(red: 0x82 / 255, green: 0x8B / 255, blue: 0x87 / 255),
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

/// Crisp high-contrast switch style whose white thumb stays distinct against the amber track
/// across both live iOS 26 rendering and snapshot rendering.
struct CrispSwitchToggleStyle: ToggleStyle {
    @Environment(\.speedColors) private var colors
    @Environment(\.plainReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label
            Spacer(minLength: 8)
            Button {
                if reduceMotion {
                    configuration.isOn.toggle()
                } else {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.8)) {
                        configuration.isOn.toggle()
                    }
                }
            } label: {
                ZStack(alignment: configuration.isOn ? .trailing : .leading) {
                    Capsule()
                        .fill(configuration.isOn ? colors.amber : colors.surface3)
                        .overlay(
                            Capsule()
                                .strokeBorder(configuration.isOn ? colors.amber : colors.line, lineWidth: 1)
                        )
                        .frame(width: 51, height: 31)
                    Circle()
                        .fill(Color.white)
                        .shadow(color: Color.black.opacity(0.28), radius: 2, x: 0, y: 1)
                        .frame(width: 27, height: 27)
                        .padding(2)
                }
                .frame(minWidth: 51, minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .ignore)
            .accessibilityAddTraits(.isToggle)
            .accessibilityValue(configuration.isOn ? "On" : "Off")
            .accessibilityAction {
                configuration.isOn.toggle()
            }
        }
    }
}
