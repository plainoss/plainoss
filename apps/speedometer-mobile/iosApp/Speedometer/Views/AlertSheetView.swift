import SwiftUI
import SpeedometerCore

struct AlertSheetView: View {
    let store: SpeedStore
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss

    private var unit: SpeedUnit { store.state.settings.unit }
    private var currentLimit: Int? { store.state.settings.limitInUnit }

    var body: some View {
        NavigationStack {
            VStack(spacing: 22) {
                VStack(spacing: 6) {
                    Text(currentLimit.map { "\($0)" } ?? L10n.string("settings_alert_off", default: "Off"))
                        .font(.system(size: 64, weight: .semibold).monospacedDigit())
                        .foregroundStyle(currentLimit != nil ? palette.amber : palette.muted)
                    Text(SpeedFormatting.unitSymbol(unit).uppercased())
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(palette.muted)
                }
                .padding(.top, 12)

                Slider(
                    value: Binding(
                        get: { Double(currentLimit ?? unit.defaultLimit) },
                        set: { store.setLimitInUnit(Int($0.rounded())) }
                    ),
                    in: Double(unit.limitRange.lowerBound)...Double(unit.limitRange.upperBound),
                    step: 1
                )
                .tint(palette.amber)
                .padding(.horizontal, 8)

                HStack(spacing: 12) {
                    stepButton(label: "−5") { store.stepLimit(-5) }
                    stepButton(label: "−1") { store.stepLimit(-1) }
                    stepButton(label: "+1") { store.stepLimit(1) }
                    stepButton(label: "+5") { store.stepLimit(5) }
                }

                if currentLimit != nil {
                    Button(role: .destructive) {
                        store.setLimitInUnit(nil)
                    } label: {
                        Text(L10n.string("alert_turn_off", default: "Turn off alert"))
                            .font(.body.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .foregroundStyle(palette.red)
                }

                VStack(spacing: 0) {
                    Toggle(
                        L10n.string("settings_alert_vibrate", default: "Vibrate"),
                        isOn: Binding(
                            get: { store.state.settings.alertVibrate },
                            set: { store.setAlertVibrate($0) }
                        )
                    )
                    .padding(14)

                    Divider().overlay(palette.line)

                    Toggle(
                        L10n.string("settings_alert_chime", default: "Chime"),
                        isOn: Binding(
                            get: { store.state.settings.alertChime },
                            set: { store.setAlertChime($0) }
                        )
                    )
                    .padding(14)
                }
                .tint(palette.amber)
                .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                Spacer()
            }
            .padding(16)
            .background(palette.sheet)
            .navigationTitle(L10n.string("settings_alert", default: "Speed alert"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("common_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private func stepButton(label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.headline.monospacedDigit())
                .foregroundStyle(palette.ink)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
