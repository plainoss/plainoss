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
            ScrollView {
                VStack(spacing: 18) {
                    Toggle(isOn: Binding(
                        get: { currentLimit != nil },
                        set: { enabled in
                            store.setLimitInUnit(enabled ? unit.defaultLimit : nil)
                        }
                    )) {
                        Text(L10n.string("alert_ruler", default: "Speed limit"))
                            .font(.body.weight(.semibold))
                            .foregroundStyle(palette.ink)
                    }
                    .tint(palette.amber)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .accessibilityIdentifier("alert_limit_toggle")

                    VStack(spacing: 4) {
                        Text(currentLimit.map { "\($0)" } ?? L10n.string("alert_off", default: "Off"))
                            .font(.system(size: 62, weight: .semibold).monospacedDigit())
                            .foregroundStyle(currentLimit != nil ? palette.amber : palette.muted)
                            .accessibilityIdentifier("alert_limit_value")
                        Text(SpeedFormatting.unitSymbol(unit).uppercased())
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(palette.muted)
                    }
                    .padding(.top, 4)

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
                    .disabled(currentLimit == nil)
                    .opacity(currentLimit == nil ? 0.45 : 1.0)
                    .accessibilityIdentifier("alert_limit_slider")

                    HStack(spacing: 12) {
                        stepButton(label: "−5", id: "alert_step_minus5") { store.stepLimit(-5) }
                        stepButton(label: "−1", id: "alert_step_minus1") { store.stepLimit(-1) }
                        stepButton(label: "+1", id: "alert_step_plus1") { store.stepLimit(1) }
                        stepButton(label: "+5", id: "alert_step_plus5") { store.stepLimit(5) }
                    }

                    VStack(spacing: 0) {
                        Toggle(isOn: Binding(
                            get: { store.state.settings.alertVibrate },
                            set: { store.setAlertVibrate($0) }
                        )) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.string("alert_vibrate", default: "Vibrate"))
                                    .font(.body.weight(.medium))
                                    .foregroundStyle(palette.ink)
                                Text(L10n.string("alert_vibrate_summary", default: "Two short pulses when you go over"))
                                    .font(.caption)
                                    .foregroundStyle(palette.muted)
                            }
                        }
                        .padding(14)

                        Divider().overlay(palette.line)

                        Toggle(isOn: Binding(
                            get: { store.state.settings.alertChime },
                            set: { store.setAlertChime($0) }
                        )) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.string("alert_chime", default: "Chime"))
                                    .font(.body.weight(.medium))
                                    .foregroundStyle(palette.ink)
                                Text(L10n.string("alert_chime_summary", default: "A soft tone, plays over music"))
                                    .font(.caption)
                                    .foregroundStyle(palette.muted)
                            }
                        }
                        .padding(14)
                    }
                    .tint(palette.amber)
                    .background(palette.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .padding(16)
            }
            .background(palette.sheet)
            .navigationTitle(L10n.string("alert_title", default: "Speed alert"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("action_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                        .accessibilityIdentifier("alert_done_button")
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private func stepButton(label: String, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.headline.monospacedDigit())
                .foregroundStyle(palette.ink)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(palette.surface2, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}
