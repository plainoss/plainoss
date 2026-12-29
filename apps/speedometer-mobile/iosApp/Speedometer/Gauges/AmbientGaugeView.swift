import SwiftUI
import SpeedometerCore

struct AmbientGaugeView: View {
    let state: SpeedState
    let onTapUnit: () -> Void
    let onLongPressSpeed: () -> Void

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var scale: GaugeScale {
        GaugeScale.forSpeeds(
            unit: state.settings.unit,
            recentMaxMps: max(state.recent.peakMps, state.tripStats.maxMps),
            limitMps: state.settings.limitMps
        )
    }

    private var glowColor: Color {
        let argb = AmbientPalette.color(
            speedMps: state.displaySpeedMps,
            limitMps: state.settings.limitMps,
            scale: scale
        )
        return Color(argb: argb)
    }

    private var speedText: String {
        state.displaySpeed.map(String.init) ?? SpeedFormatting.blank
    }

    private var spokenText: String {
        state.displaySpeed.map { SpeedFormatting.spokenSpeed($0, unit: state.settings.unit) }
            ?? L10n.string("speak_no_speed", default: "No GPS speed")
    }

    private var deltaText: String? {
        guard let limit = state.settings.limitInUnit, let speed = state.displaySpeed, !state.dimmed else {
            return nil
        }
        if speed == limit {
            return L10n.string("ambient_at_limit", default: "At the limit")
        } else if speed > limit {
            let diff = speed - limit
            return L10n.pluralWithText("ambient_over_limit", text: "\(diff)", count: diff, default: "\(diff) over limit")
        } else {
            let diff = limit - speed
            return L10n.pluralWithText("ambient_under_limit", text: "\(diff)", count: diff, default: "\(diff) under limit")
        }
    }

    var body: some View {
        GeometryReader { geo in
            let ringSize = min(max(180, min(geo.size.width, geo.size.height) * 0.62), 400)
            let digitFontSize = min(max(62, ringSize * 0.37), 148)

            ZStack {
                RadialGradient(
                    gradient: Gradient(colors: [
                        glowColor.opacity(state.dimmed ? 0.14 : 0.42),
                        glowColor.opacity(0.08),
                        .clear,
                    ]),
                    center: .center,
                    startRadius: 20,
                    endRadius: max(220, ringSize * 1.05)
                )
                .animation(reduceMotion ? nil : .easeInOut(duration: 0.45), value: glowColor)

                VStack(spacing: 14) {
                    Circle()
                        .strokeBorder(glowColor.opacity(0.35), lineWidth: 2)
                        .background(
                            Circle()
                                .strokeBorder(glowColor, lineWidth: 6)
                                .opacity(state.dimmed ? 0.35 : 0.9)
                        )
                        .frame(width: ringSize, height: ringSize)
                        .overlay {
                            VStack(spacing: 6) {
                                Text(speedText)
                                    .font(.system(size: digitFontSize, weight: .medium).monospacedDigit())
                                    .minimumScaleFactor(0.45)
                                    .lineLimit(1)
                                    .foregroundStyle(state.dimmed ? palette.dim : palette.ink)
                                    .accessibilityLabel(spokenText)
                                    .accessibilityHint(L10n.string("gauge_set_alert", default: "Set speed alert"))
                                    .accessibilityAction(named: L10n.string("gauge_set_alert", default: "Set speed alert"), onLongPressSpeed)
                                    .accessibilityIdentifier("gauge_digits")
                                Button(action: onTapUnit) {
                                    Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                                        .font(.system(.headline, weight: .semibold))
                                        .tracking(1.1)
                                        .foregroundStyle(glowColor)
                                        .frame(minWidth: 44, minHeight: 44)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel(SpeedFormatting.unitSymbol(state.settings.unit))
                                .accessibilityHint(L10n.format("unit_chip_description", default: "Unit %@. Change unit.", SpeedFormatting.unitSymbol(state.settings.unit)))
                                .accessibilityIdentifier("live_unit_button")
                            }
                            .padding(20)
                        }
                        .onLongPressGesture(perform: onLongPressSpeed)

                    if let deltaText {
                        Text(deltaText)
                            .font(.system(.subheadline, weight: .semibold).monospacedDigit())
                            .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.ink.opacity(0.86))
                            .accessibilityIdentifier("ambient_delta")
                    } else if let limit = state.settings.limitInUnit {
                        Text("\(L10n.string("tape_limit", default: "LIMIT").uppercased()) \(limit) \(SpeedFormatting.unitSymbol(state.settings.unit))")
                            .font(.system(.footnote, weight: .semibold).monospacedDigit())
                            .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.muted)
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}
