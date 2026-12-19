import BabyMonitorCore
import SwiftUI

struct SettingsView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var showUnpairConfirm = false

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

                Section(L10n.tr("set_alerts")) {
                    Toggle(L10n.tr("mode_live"), isOn: $model.settings.hearEverything)
                    Toggle(L10n.tr("low_battery_title"), isOn: $model.settings.lowBatteryAlert)
                    Toggle(L10n.tr("lost_title"), isOn: $model.settings.linkAlarmEnabled)
                    Button(L10n.tr("alert_test")) {
                        model.triggerTestAlert()
                    }
                }

                Section(L10n.tr("set_display")) {
                    Picker(L10n.tr("set_night_mode"), selection: $model.settings.nightMode) {
                        ForEach(NightMode.allCases) { mode in
                            Text(model.nightModeTitle(mode)).tag(mode)
                        }
                    }
                    Toggle(L10n.tr("light_title"), isOn: $model.settings.nightLightOn)
                }

                if !model.babyPhones.isEmpty || model.activeInvite != nil {
                    Section(L10n.tr("set_baby_phones")) {
                        ForEach(model.babyPhones) { phone in
                            HStack {
                                Text(phone.name)
                                Spacer()
                                Button(L10n.tr("set_unpair_short"), role: .destructive) {
                                    model.removeBabyPhone(roomId: phone.roomId)
                                }
                            }
                        }
                        Button(L10n.tr("set_unpair_nursery"), role: .destructive) {
                            showUnpairConfirm = true
                        }
                    }
                }
            }
            .navigationTitle(L10n.tr("settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) { dismiss() }
                }
            }
            .confirmationDialog(
                L10n.tr("set_unpair_confirm"),
                isPresented: $showUnpairConfirm,
                titleVisibility: .visible
            ) {
                Button(L10n.tr("set_unpair_nursery"), role: .destructive) {
                    model.unpairAllBabyPhones()
                }
                Button(L10n.tr("cancel"), role: .cancel) {}
            }
        }
        .preferredColorScheme(.dark)
    }
}
