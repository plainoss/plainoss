import BabyMonitorCore
import SwiftUI

struct SettingsView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section(L10n.tr("alert_me_for")) {
                    ForEach(AlertMode.allCases) { mode in
                        Button {
                            model.settings.alertMode = mode
                            model.alertDetector.mode = mode
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(model.alertModeTitle(mode))
                                        .foregroundStyle(.primary)
                                    Text(model.alertModeDescription(mode))
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                if model.settings.alertMode == mode {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(BabyPalette.accent)
                                }
                            }
                        }
                    }
                }

                Section(L10n.tr("settings")) {
                    Toggle(L10n.tr("mode_live"), isOn: $model.settings.hearEverything)
                    Toggle(L10n.tr("night_colours"), isOn: $model.settings.nightLightOn)
                    Toggle(L10n.tr("low_battery_title"), isOn: $model.settings.lowBatteryAlert)
                    Toggle(L10n.tr("lost_title"), isOn: $model.settings.linkAlarmEnabled)
                }
            }
            .navigationTitle(L10n.tr("settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}
