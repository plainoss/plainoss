import SwiftUI
import SpeedometerCore

struct NumeralGaugeView: View {
    let state: SpeedState
    let onTapUnit: () -> Void
    let onLongPressSpeed: () -> Void
    var onTapLimit: (() -> Void)? = nil

    @Environment(\.speedPalette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var speedText: String {
        state.displaySpeed.map(String.init) ?? SpeedFormatting.blank
    }

    private var digitColor: Color {
        if state.alert.over && !state.dimmed { return palette.red }
        if state.dimmed { return palette.dim }
        return palette.ink
    }

    private var spokenText: String {
        state.displaySpeed.map { SpeedFormatting.spokenSpeed($0, unit: state.settings.unit) }
            ?? L10n.string("speak_no_speed", default: "No GPS speed")
    }

    var body: some View {
        let scale = GaugeScale.forSpeeds(
            unit: state.settings.unit,
            recentMaxMps: max(state.recent.peakMps, state.tripStats.maxMps),
            limitMps: state.settings.limitMps
        )
        GeometryReader { geo in
            let maxSize = min(geo.size.width * 0.62, geo.size.height * 0.56)
            VStack(spacing: 16) {
                Spacer(minLength: 8)

                if state.alert.over && !state.dimmed && state.overBy > 0 {
                    Text(L10n.format("over_by", default: "+%@ over", "\(state.overBy)").uppercased())
                        .font(.system(.caption, design: .rounded, weight: .bold).monospacedDigit())
                        .foregroundStyle(palette.onRed)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 6)
                        .background(palette.red, in: Capsule())
                        .transition(.scale.combined(with: .opacity))
                        .accessibilityIdentifier("gauge_over_banner")
                }

                Text(speedText)
                    .font(.system(size: max(64, maxSize), weight: .medium, design: .default).monospacedDigit())
                    .minimumScaleFactor(0.45)
                    .lineLimit(1)
                    .foregroundStyle(digitColor)
                    .contentTransition(reduceMotion ? .identity : .numericText())
                    .animation(reduceMotion ? nil : .snappy(duration: 0.25), value: speedText)
                    .accessibilityLabel(spokenText)
                    .accessibilityHint(L10n.string("gauge_set_alert", default: "Set speed alert"))
                    .accessibilityAction(named: L10n.string("gauge_set_alert", default: "Set speed alert"), onLongPressSpeed)
                    .accessibilityIdentifier("gauge_digits")
                    .onLongPressGesture(perform: onLongPressSpeed)

                Button(action: onTapUnit) {
                    Text(SpeedFormatting.unitSymbol(state.settings.unit).uppercased())
                        .font(.system(.title3, design: .default, weight: .semibold))
                        .tracking(1.2)
                        .foregroundStyle(state.dimmed ? palette.dim : palette.amber)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .background(palette.surface1, in: Capsule())
                        .overlay(Capsule().strokeBorder(palette.line, lineWidth: 1))
                }
                .buttonStyle(.plain)
                .frame(minWidth: 44, minHeight: 44)
                .accessibilityLabel(SpeedFormatting.unitSymbol(state.settings.unit))
                .accessibilityHint(L10n.format("unit_chip_description", default: "Unit %@. Change unit.", SpeedFormatting.unitSymbol(state.settings.unit)))
                .accessibilityIdentifier("live_unit_button")

                Button {
                    (onTapLimit ?? onLongPressSpeed)()
                } label: {
                    limitBar(scale: scale)
                        .contentShape(Rectangle())
                        .frame(maxWidth: 560)
                        .frame(minHeight: 44)
                }
                .buttonStyle(.plain)
                .padding(.horizontal, 36)
                .padding(.top, 8)
                .accessibilityLabel(
                    state.settings.limitInUnit.map {
                        L10n.format("limit_bar_description", default: "Speed alert at %@. Change speed alert.", "\($0) \(SpeedFormatting.unitSymbol(state.settings.unit))")
                    } ?? L10n.string("limit_bar_off_description", default: "Speed alert off. Set speed alert.")
                )
                .accessibilityIdentifier("live_limit_bar")

                Spacer(minLength: 8)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func limitBar(scale: GaugeScale) -> some View {
        let fraction = state.displaySpeedMps.map { scale.fraction($0) } ?? 0.0
        let limitFrac = state.settings.limitMps.map { scale.fraction($0) }
        let barColor: Color = (state.alert.over && !state.dimmed)
            ? palette.red
            : (state.dimmed ? palette.dim : palette.amber)

        return VStack(spacing: 6) {
            GeometryReader { barGeo in
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(palette.track)
                        .frame(height: 8)
                    Capsule()
                        .fill(barColor)
                        .frame(width: max(0, barGeo.size.width * fraction), height: 8)
                        .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: fraction)
                    if let limitFrac {
                        RoundedRectangle(cornerRadius: 2)
                            .fill(palette.ink)
                            .frame(width: 3, height: 18)
                            .offset(x: max(0, min(barGeo.size.width - 3, barGeo.size.width * limitFrac - 1.5)))
                    }
                }
                .frame(height: 18)
            }
            .frame(height: 18)

            HStack {
                Text("0")
                Spacer()
                if let limit = state.settings.limitInUnit {
                    Text("\(L10n.string("tape_limit", default: "LIMIT").uppercased()) \(limit)")
                        .foregroundStyle(state.alert.over && !state.dimmed ? palette.red : palette.muted)
                    Spacer()
                }
                Text("\(scale.fullScale)")
            }
            .font(.system(.caption2, design: .default, weight: .semibold).monospacedDigit())
            .foregroundStyle(palette.muted)
        }
    }
}
