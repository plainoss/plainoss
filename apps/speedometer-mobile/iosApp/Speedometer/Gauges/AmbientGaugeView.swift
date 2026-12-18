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

    var body: some View {
        ZStack {
            RadialGradient(
                gradient: Gradient(colors: [
                    glowColor.opacity(state.dimmed ? 0.14 : 0.42),
                    glowColor.opacity(0.08),
                    .clear,
                ]),
                center: .center,
                startRadius: 20,
                endRadius: 260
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
                    .frame(width: 248, height: 248)
                    .overlay {
                        VStack(spacing: 6) {
                            Text(speedText)
                                .font(.system(size: 92, weight: .medium).monospacedDigit())
                                .minimumScaleFactor(0.45)
                                .lineLimit(1)
                                .foregroundStyle(state.dimmed ? palette.dim : palette.ink)
                            Button(action: onTapUnit) {
                                Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                                    .font(.system(.headline, weight: .semibold))
                                    .tracking(1.1)
                                    .foregroundStyle(glowColor)
                            }
                            .buttonStyle(.plain)
                            .frame(minHeight: 36)
                        }
                        .padding(20)
                    }
                    .onLongPressGesture(perform: onLongPressSpeed)

                if let limit = state.settings.limitInUnit {
                    Text("\(L10n.string("tape_limit", default: "LIMIT").uppercased()) \(limit) \(SpeedFormatting.unitSymbol(state.settings.unit))")
                        .font(.system(.footnote, weight: .semibold).monospacedDigit())
                        .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.muted)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
