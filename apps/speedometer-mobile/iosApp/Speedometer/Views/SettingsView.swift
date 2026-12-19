import SwiftUI
import SpeedometerCore

struct SettingsView: View {
    let store: SpeedStore
    @Environment(\.speedPalette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var showAlertSheet = false
    @State private var aboutExpanded = false

    private var versionText: String {
        let short = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "\(short) (\(build))"
    }

    private var alertSummaryText: String {
        guard let lim = store.state.settings.limitInUnit else {
            return L10n.string("settings_alert_off", default: "Off")
        }
        let formatted = "\(lim) \(SpeedFormatting.unitSymbol(store.state.settings.unit))"
        let vib = store.state.settings.alertVibrate
        let chm = store.state.settings.alertChime
        if vib && chm {
            return L10n.format("settings_alert_vibrate_chime", default: "%@ · vibrate and chime", formatted)
        } else if vib {
            return L10n.format("settings_alert_vibrate", default: "%@ · vibrate", formatted)
        } else if chm {
            return L10n.format("settings_alert_chime", default: "%@ · chime", formatted)
        } else {
            return L10n.format("settings_alert_silent", default: "%@ · on screen only", formatted)
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker(L10n.string("settings_units", default: "Units"), selection: Binding(
                        get: { store.state.settings.unit },
                        set: { store.setUnit($0) }
                    )) {
                        ForEach(SpeedUnit.allCases, id: \.self) { unit in
                            Text(SpeedFormatting.unitSymbol(unit)).tag(unit)
                        }
                    }

                    Picker(L10n.string("settings_gauge_style", default: "Gauge style"), selection: Binding(
                        get: { store.prefs.gaugeStyle },
                        set: { store.prefs.gaugeStyle = $0 }
                    )) {
                        ForEach(GaugeStyle.allCases) { style in
                            Text(style.localizedName).tag(style)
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

                    Toggle(isOn: Binding(
                        get: { store.prefs.keepScreenOn },
                        set: { store.prefs.keepScreenOn = $0 }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_keep_screen_on", default: "Keep screen on"))
                            Text(L10n.string("settings_keep_screen_on_summary", default: "While Speedometer is open"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { store.prefs.hudBoost },
                        set: { store.prefs.hudBoost = $0 }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_hud_boost", default: "HUD brightness boost"))
                            Text(L10n.string("settings_hud_boost_summary", default: "Full brightness in windshield mode"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }
                } header: {
                    Text(L10n.string("settings_display", default: "Display"))
                } footer: {
                    Text(L10n.string("settings_gps_note", default: "GPS speed is usually a little lower than your car's speedometer — car speedometers read high by design."))
                        .foregroundStyle(palette.muted)
                }

                Section(L10n.string("settings_alert", default: "Speed alert")) {
                    Button { showAlertSheet = true } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.string("alert_ruler", default: "Speed limit"))
                                    .foregroundStyle(palette.ink)
                                Text(alertSummaryText)
                                    .font(.caption)
                                    .foregroundStyle(store.state.settings.limitMps != nil ? palette.amber : palette.muted)
                                    .monospacedDigit()
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.dim)
                        }
                    }
                    .buttonStyle(.plain)

                    Toggle(isOn: Binding(
                        get: { store.state.settings.alertVibrate },
                        set: { store.setAlertVibrate($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("alert_vibrate", default: "Vibrate"))
                            Text(L10n.string("alert_vibrate_summary", default: "Two short pulses when you go over"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { store.state.settings.alertChime },
                        set: { store.setAlertChime($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("alert_chime", default: "Chime"))
                            Text(L10n.string("alert_chime_summary", default: "A soft tone, plays over music"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }
                }

                Section(L10n.string("settings_driving", default: "Driving")) {
                    Toggle(isOn: Binding(
                        get: { store.state.settings.autoTrip },
                        set: { store.setAutoTrip($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_auto_trip", default: "Record trips automatically"))
                            Text(L10n.string("settings_auto_trip_summary", default: "Starts when you move, ends when you stop"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { store.state.settings.autoPause },
                        set: { store.setAutoPause($0) }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_auto_pause", default: "Auto-pause"))
                            Text(L10n.string("settings_auto_pause_summary", default: "Stop the clock at lights and in traffic"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }

                    Toggle(isOn: Binding(
                        get: { store.prefs.saveHistory },
                        set: { store.prefs.saveHistory = $0 }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_save_history", default: "Save trip history"))
                            Text(L10n.string("settings_save_history_summary", default: "Keep finished trips on this phone"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
                    }
                }

                Section(L10n.string("settings_about", default: "About")) {
                    DisclosureGroup(isExpanded: $aboutExpanded) {
                        Text(L10n.string("settings_privacy", default: "Location is read from GPS and processed on this phone. Nothing is uploaded, ever. No ads, no tracking, no account. Trips stay in on-device storage until you delete them."))
                            .font(.caption)
                            .foregroundStyle(palette.muted)
                            .padding(.vertical, 2)

                        HStack {
                            Text(L10n.string("settings_license", default: "License"))
                            Spacer()
                            Text(L10n.string("settings_license_name", default: "MIT"))
                                .foregroundStyle(palette.muted)
                        }
                        .font(.subheadline)

                        HStack {
                            Text(L10n.string("settings_source", default: "Source code"))
                            Spacer()
                            Text(L10n.string("settings_source_url", default: "github.com/plainoss/plainoss"))
                                .foregroundStyle(palette.muted)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                        .font(.subheadline)
                    } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("settings_about_privacy", default: "About & privacy"))
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(palette.ink)
                            Text(L10n.string("settings_about_summary", default: "No ads, no account, nothing leaves your phone"))
                                .font(.caption)
                                .foregroundStyle(palette.muted)
                        }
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
