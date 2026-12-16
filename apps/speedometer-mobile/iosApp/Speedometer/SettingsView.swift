import PlainOssUI
import SpeedometerShared
import SwiftUI

struct SettingsView: View {
    let ui: SpeedUiState
    let onAction: (SpeedUiAction) -> Void

    @Environment(\.speedColors) private var colors
    @Environment(\.locale) private var locale
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.windowWidthClass) private var widthClass
    @State private var alertOpen = false
    @State private var aboutOpen = false

    var body: some View {
        let formatter = SpeedFormatHelper(locale: locale, isRtl: layoutDirection == .rightToLeft)
        let speed = ui.speed.settings
        let app = ui.app

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                sectionHeader(SpeedStrings.localized("settings_display"))

                VStack(alignment: .leading, spacing: 6) {
                    Text(SpeedStrings.localized("settings_units"))
                        .font(.footnote)
                        .foregroundStyle(colors.muted)

                    HStack(spacing: 4) {
                        ForEach(SpeedUnit.allCases, id: \.self) { unit in
                            let selected = speed.unit == unit
                            let label = unit == .knots ? SpeedStrings.localized("settings_unit_knots") : formatter.speedSymbol(unit)
                            Button {
                                onAction(SpeedUiActionSetUnit(unit: unit))
                            } label: {
                                Text(label)
                                    .font(SpeedTypography.label(size: 14, weight: .semibold))
                                    .foregroundStyle(selected ? colors.ink : colors.muted)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .background(selected ? colors.surface3 : .clear, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(3)
                    .background(colors.surface1, in: Capsule())

                    Text(SpeedStrings.localized("settings_gps_note"))
                        .font(.caption)
                        .foregroundStyle(colors.muted)
                        .padding(.horizontal, 4)
                }

                VStack(alignment: .leading, spacing: 8) {
                    Text(SpeedStrings.localized("settings_gauge_style"))
                        .font(.footnote)
                        .foregroundStyle(colors.muted)

                    let sample = sampleModel(settings: speed)
                    HStack(spacing: 8) {
                        ForEach(SharedGaugeStyle.allCases, id: \.self) { style in
                            let selected = app.gaugeStyle == style
                            let name = SpeedStrings.gaugeLabel(style)
                            Button {
                                onAction(SpeedUiActionSetGaugeStyle(style: style))
                            } label: {
                                VStack(spacing: 6) {
                                    GaugeContainerView(style: style, model: sample)
                                        .padding(4)
                                        .frame(maxWidth: .infinity)
                                        .aspectRatio(0.78, contentMode: .fit)
                                        .background(colors.background, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                                .strokeBorder(selected ? colors.amber : colors.line, lineWidth: selected ? 1.5 : 1)
                                        )
                                    Text(name)
                                        .font(SpeedTypography.label(size: 12, weight: .medium))
                                        .foregroundStyle(selected ? colors.ink : colors.muted)
                                        .lineLimit(1)
                                }
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(SpeedStrings.formatted("settings_gauge_style_description", name))
                        }
                    }
                }

                settingsToggle(
                    title: SpeedStrings.localized("settings_keep_screen_on"),
                    summary: SpeedStrings.localized("settings_keep_screen_on_summary"),
                    isOn: Binding(get: { app.keepScreenOn }, set: { onAction(SpeedUiActionSetKeepScreenOn(on: $0)) })
                )
                settingsToggle(
                    title: SpeedStrings.localized("settings_true_black"),
                    summary: SpeedStrings.localized("settings_true_black_summary"),
                    isOn: Binding(get: { app.trueBlack }, set: { onAction(SpeedUiActionSetTrueBlack(on: $0)) })
                )
                settingsToggle(
                    title: SpeedStrings.localized("settings_hud_boost"),
                    summary: SpeedStrings.localized("settings_hud_boost_summary"),
                    isOn: Binding(get: { app.hudBoost }, set: { onAction(SpeedUiActionSetHudBoost(on: $0)) })
                )

                sectionHeader(SpeedStrings.localized("settings_driving"))

                Button {
                    alertOpen = true
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(SpeedStrings.localized("settings_alert"))
                                .font(.body.weight(.medium))
                                .foregroundStyle(colors.ink)
                            Text(alertSummary(settings: speed, formatter: formatter))
                                .font(.caption)
                                .foregroundStyle(colors.muted)
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(colors.muted)
                    }
                    .padding(14)
                    .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)

                settingsToggle(
                    title: SpeedStrings.localized("settings_auto_trip"),
                    summary: SpeedStrings.localized("settings_auto_trip_summary"),
                    isOn: Binding(get: { speed.autoTrip }, set: { onAction(SpeedUiActionSetAutoTrip(on: $0)) })
                )
                settingsToggle(
                    title: SpeedStrings.localized("settings_auto_pause"),
                    summary: SpeedStrings.localized("settings_auto_pause_summary"),
                    isOn: Binding(get: { speed.autoPause }, set: { onAction(SpeedUiActionSetAutoPause(on: $0)) })
                )
                settingsToggle(
                    title: SpeedStrings.localized("settings_save_history"),
                    summary: SpeedStrings.localized("settings_save_history_summary"),
                    isOn: Binding(get: { app.saveHistory }, set: { onAction(SpeedUiActionSetSaveHistory(on: $0)) })
                )

                sectionHeader(SpeedStrings.localized("settings_about"))

                DisclosureGroup(isExpanded: $aboutOpen) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(SpeedStrings.localized("settings_privacy"))
                            .font(.subheadline)
                            .foregroundStyle(colors.ink.opacity(0.9))
                        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.0"
                        Text(SpeedStrings.formatted("settings_version", version))
                            .font(.footnote)
                            .foregroundStyle(colors.muted)
                        aboutRow(label: SpeedStrings.localized("settings_license"), value: SpeedStrings.localized("settings_license_name"))
                        aboutRow(label: SpeedStrings.localized("settings_source"), value: SpeedStrings.localized("settings_source_url"))
                    }
                    .padding(.top, 10)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(SpeedStrings.localized("settings_about_privacy"))
                            .font(.body.weight(.medium))
                            .foregroundStyle(colors.ink)
                        Text(SpeedStrings.localized("settings_about_summary"))
                            .font(.caption)
                            .foregroundStyle(colors.muted)
                    }
                }
                .tint(colors.muted)
                .padding(14)
                .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .padding(18)
            .readableWidth(maxWidth: widthClass == .compact ? .infinity : 680)
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle(SpeedStrings.localized("settings_title"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $alertOpen) {
            AlertSheetView(
                settings: speed,
                onSetLimit: { onAction(SpeedUiActionSetLimitInUnit(value: $0.map { KotlinInt(int: Int32($0)) })) },
                onStepLimit: { onAction(SpeedUiActionStepLimit(steps: Int32($0))) },
                onSetVibrate: { onAction(SpeedUiActionSetAlertVibrate(on: $0)) },
                onSetChime: { onAction(SpeedUiActionSetAlertChime(on: $0)) },
                onDismiss: { alertOpen = false }
            )
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
            .preferredColorScheme(.dark)
        }
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title.uppercased(with: locale))
            .font(SpeedTypography.label(size: 12, weight: .bold))
            .tracking(1.4)
            .foregroundStyle(colors.amber)
            .padding(.top, 10)
    }

    private func settingsToggle(title: String, summary: String, isOn: Binding<Bool>) -> some View {
        Toggle(isOn: isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.body.weight(.medium))
                    .foregroundStyle(colors.ink)
                Text(summary)
                    .font(.caption)
                    .foregroundStyle(colors.muted)
            }
        }
        .toggleStyle(CrispSwitchToggleStyle())
        .padding(14)
        .background(colors.surface1, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func aboutRow(label: String, value: String) -> some View {
        HStack(alignment: .top) {
            Text(label)
                .font(.footnote)
                .foregroundStyle(colors.muted)
                .frame(width: 90, alignment: .leading)
            Text(value)
                .font(.footnote)
                .foregroundStyle(colors.ink)
                .textSelection(.enabled)
        }
    }

    private func alertSummary(settings: SpeedSettings, formatter: SpeedFormatHelper) -> String {
        guard let limit = settings.limitInUnit?.intValue else {
            return SpeedStrings.localized("settings_alert_off")
        }
        let val = formatter.speed(limit, unit: settings.unit)
        if settings.alertVibrate && settings.alertChime {
            return SpeedStrings.formatted("settings_alert_vibrate_chime", val)
        } else if settings.alertVibrate {
            return SpeedStrings.formatted("settings_alert_vibrate", val)
        } else if settings.alertChime {
            return SpeedStrings.formatted("settings_alert_chime", val)
        }
        return SpeedStrings.formatted("settings_alert_silent", val)
    }

    private func sampleModel(settings: SpeedSettings) -> GaugeModel {
        let unit = settings.unit
        let mps = 20.0
        return GaugeModel(
            speed: KotlinInt(int: unit.display(mps: mps)),
            speedMps: KotlinDouble(double: mps),
            unit: unit,
            limit: settings.limitInUnit,
            limitMps: settings.limitMps,
            over: false,
            overBy: 0,
            dimmed: false,
            scale: GaugeScale.companion.forSpeeds(unit: unit, recentMaxMps: mps, limitMps: settings.limitMps),
            acquiring: false,
            headingDeg: KotlinDouble(double: 252.0),
            headingStale: false,
            altitudeM: KotlinDouble(double: 312.0),
            accelMps2: KotlinDouble(double: 0.3)
        )
    }
}
