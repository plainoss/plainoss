import SwiftUI
import SpeedometerCore

struct SettingsView: View {
    let store: SpeedStore
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var showAlertSheet = false

    private var versionText: String {
        let short = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "\(short) (\(build))"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section(L10n.string("settings_display", default: "Display")) {
                    Picker(L10n.string("settings_units", default: "Units"), selection: Binding(
                        get: { store.state.settings.unit },
                        set: { store.setUnit($0) }
                    )) {
                        ForEach(SpeedUnit.allCases, id: \.self) { unit in
                            Text(SpeedFormatting.unitSymbol(unit)).tag(unit)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { store.prefs.trueBlack },
                        set: { store.prefs.trueBlack = $0 }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_true_black", default: "True black"))
                            Text(L10n.string("settings_true_black_summary", default: "Pure black background, easy on OLED at night"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }

                    Toggle(
                        L10n.string("settings_keep_screen_on", default: "Keep screen on"),
                        isOn: Binding(
                            get: { store.prefs.keepScreenOn },
                            set: { store.prefs.keepScreenOn = $0 }
                        )
                    )

                    Toggle(
                        L10n.string("settings_hud_boost", default: "Full brightness in HUD"),
                        isOn: Binding(
                            get: { store.prefs.hudBoost },
                            set: { store.prefs.hudBoost = $0 }
                        )
                    )
                }

                Section(L10n.string("settings_alert", default: "Speed alert")) {
                    Button { showAlertSheet = true } label: {
                        HStack {
                            Text(L10n.string("alert_ruler", default: "Speed limit"))
                                .foregroundStyle(palette.ink)
                            Spacer()
                            Text(store.state.settings.limitInUnit.map { "\($0) \(SpeedFormatting.unitSymbol(store.state.settings.unit))" }
                                 ?? L10n.string("settings_alert_off", default: "Off"))
                                .foregroundStyle(palette.amber)
                                .monospacedDigit()
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.dim)
                        }
                    }
                    .buttonStyle(.plain)
                    Toggle(
                        L10n.string("alert_vibrate", default: "Vibrate"),
                        isOn: Binding(
                            get: { store.state.settings.alertVibrate },
                            set: { store.setAlertVibrate($0) }
                        )
                    )
                    Toggle(
                        L10n.string("alert_chime", default: "Chime"),
                        isOn: Binding(
                            get: { store.state.settings.alertChime },
                            set: { store.setAlertChime($0) }
                        )
                    )
                }

                Section(L10n.string("settings_driving", default: "Driving")) {
                    Toggle(
                        L10n.string("settings_auto_trip", default: "Auto-start trips"),
                        isOn: Binding(
                            get: { store.state.settings.autoTrip },
                            set: { store.setAutoTrip($0) }
                        )
                    )
                    Toggle(
                        L10n.string("settings_auto_pause", default: "Auto-pause when stopped"),
                        isOn: Binding(
                            get: { store.state.settings.autoPause },
                            set: { store.setAutoPause($0) }
                        )
                    )
                    Toggle(
                        L10n.string("settings_save_history", default: "Save trip history"),
                        isOn: Binding(
                            get: { store.prefs.saveHistory },
                            set: { store.prefs.saveHistory = $0 }
                        )
                    )
                }

                Section(L10n.string("settings_about", default: "About")) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(L10n.string("settings_about_privacy", default: "No network, no accounts, no ads"))
                            .font(.subheadline.weight(.medium))
                        Text(L10n.string("settings_about_summary", default: "Your location and trips never leave this phone. Saved trips contain no GPS coordinates."))
                            .font(.caption)
                            .foregroundStyle(palette.muted)
                    }
                    Text(L10n.format("settings_version", default: "Version %@", versionText))
                        .foregroundStyle(palette.muted)
                        .monospacedDigit()
                }
            }
            .tint(palette.amber)
            .scrollContentBackground(.hidden)
            .background(palette.background)
            .navigationTitle(L10n.string("settings_title", default: "Settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.string("action_done", default: "Done")) { dismiss() }
                        .foregroundStyle(palette.amber)
                }
            }
            .sheet(isPresented: $showAlertSheet) {
                AlertSheetView(store: store)
                    .presentationDetents([.medium])
            }
        }
        .preferredColorScheme(.dark)
    }
}
