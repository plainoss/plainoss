import BabyMonitorCore
import SwiftUI

struct SettingsView: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var showUnpairAllConfirm = false
    @State private var pendingUnpairBabyPhone: BabyPhoneEntry?
    @State private var pendingUnpairParentIndex: Int?
    @State private var renamingPhone: BabyPhoneEntry?
    @State private var renameDraft = ""

    private var isParent: Bool { model.role != .baby }
    private let videoAutoOffOptions = [5, 10, 20]

    var body: some View {
        NavigationStack {
            Form {
                if isParent {
                    parentSections
                } else {
                    babySections
                }

                Section(L10n.tr("set_about")) {
                    Text(L10n.tr("set_privacy"))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                    Text(L10n.tr("not_medical"))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle(L10n.tr("settings"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L10n.tr("done")) { dismiss() }
                }
            }
            .alert(
                L10n.tr("set_unpair_nursery"),
                isPresented: $showUnpairAllConfirm
            ) {
                Button(L10n.tr("set_unpair_nursery"), role: .destructive) {
                    if isParent {
                        model.unpairAllBabyPhones()
                    } else {
                        model.unpairAllParentPhones()
                    }
                    dismiss()
                }
                Button(L10n.tr("cancel"), role: .cancel) {}
            } message: {
                Text(L10n.tr("set_unpair_confirm"))
            }
            .alert(
                L10n.tr("set_unpair_short"),
                isPresented: Binding(
                    get: { pendingUnpairBabyPhone != nil || pendingUnpairParentIndex != nil },
                    set: {
                        if !$0 {
                            pendingUnpairBabyPhone = nil
                            pendingUnpairParentIndex = nil
                        }
                    }
                )
            ) {
                Button(L10n.tr("set_unpair_short"), role: .destructive) {
                    if let target = pendingUnpairBabyPhone {
                        model.removeBabyPhone(roomId: target.roomId)
                        if model.babyPhones.isEmpty {
                            dismiss()
                        }
                    } else if let index = pendingUnpairParentIndex {
                        model.unpairParentPhone(at: index)
                        if model.pairedParentNames.isEmpty {
                            dismiss()
                        }
                    }
                    pendingUnpairBabyPhone = nil
                    pendingUnpairParentIndex = nil
                }
                Button(L10n.tr("cancel"), role: .cancel) {
                    pendingUnpairBabyPhone = nil
                    pendingUnpairParentIndex = nil
                }
            } message: {
                Text(L10n.tr("set_unpair_confirm"))
            }
            .alert(
                L10n.tr("set_rename"),
                isPresented: Binding(
                    get: { renamingPhone != nil },
                    set: { if !$0 { renamingPhone = nil } }
                )
            ) {
                TextField(L10n.tr("baby_name_label"), text: $renameDraft)
                    .textInputAutocapitalization(.words)
                Button(L10n.tr("save")) {
                    if let target = renamingPhone {
                        model.renameBabyPhone(roomId: target.roomId, name: renameDraft)
                    }
                    renamingPhone = nil
                }
                Button(L10n.tr("cancel"), role: .cancel) {
                    renamingPhone = nil
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    @ViewBuilder
    private var parentSections: some View {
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
            Picker(
                L10n.tr("set_alert_style"),
                selection: $model.settings.gentleChime
            ) {
                Text(L10n.tr("set_alert_loud")).tag(false)
                Text(L10n.tr("set_alert_gentle")).tag(true)
            }
            .pickerStyle(.segmented)

            Button(L10n.tr(model.settings.gentleChime ? "set_test_gentle" : "set_test_alarm")) {
                model.testAlertSound()
            }

            Toggle(L10n.tr("low_battery_title"), isOn: $model.settings.lowBatteryAlert)
            Toggle(L10n.tr("lost_title"), isOn: $model.settings.linkAlarmEnabled)
        }

        Section(L10n.tr("set_video")) {
            VStack(alignment: .leading, spacing: 8) {
                Text(L10n.tr("set_video_auto_off"))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Picker(L10n.tr("set_video_auto_off"), selection: $model.settings.videoAutoStopMinutes) {
                    ForEach(videoAutoOffOptions, id: \.self) { minutes in
                        Text(L10n.tr("set_minutes", minutes)).tag(minutes)
                    }
                }
                .pickerStyle(.segmented)
            }
        }

        Section(L10n.tr("set_display")) {
            Picker(L10n.tr("set_night_mode"), selection: $model.settings.nightMode) {
                ForEach(NightMode.allCases) { mode in
                    Text(model.nightModeTitle(mode)).tag(mode)
                }
            }
            Text(L10n.tr("set_night_mode_body"))
                .font(.caption)
                .foregroundStyle(.secondary)
            Toggle(L10n.tr("set_show_hears"), isOn: $model.settings.showHears)
            Text(L10n.tr("set_show_hears_body"))
                .font(.caption)
                .foregroundStyle(.secondary)
        }

        Section(L10n.tr("set_baby_phones")) {
            ForEach(model.babyPhones) { phone in
                HStack(spacing: 12) {
                    Text(phone.name)
                    Spacer()
                    Button(L10n.tr("set_rename")) {
                        renameDraft = phone.name
                        renamingPhone = phone
                    }
                    .font(.subheadline)
                    .foregroundStyle(BabyPalette.muted)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
                    .buttonStyle(.borderless)

                    Button(L10n.tr("set_unpair_short"), role: .destructive) {
                        pendingUnpairBabyPhone = phone
                    }
                    .font(.subheadline)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
                    .buttonStyle(.borderless)
                }
            }

            Button {
                dismiss()
                model.showPairing = true
            } label: {
                Label(L10n.tr("picker_add"), systemImage: "plus.circle")
                    .foregroundStyle(BabyPalette.accent)
            }

            if !model.babyPhones.isEmpty {
                Button(L10n.tr("set_unpair_nursery"), role: .destructive) {
                    showUnpairAllConfirm = true
                }
            }
        }
    }

    @ViewBuilder
    private var babySections: some View {
        Section(L10n.tr("set_parent_phones")) {
            ForEach(Array(model.pairedParentNames.enumerated()), id: \.offset) { index, name in
                HStack {
                    Text(name)
                    Spacer()
                    Button(L10n.tr("set_unpair_short"), role: .destructive) {
                        pendingUnpairParentIndex = index
                    }
                    .font(.subheadline)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
                    .buttonStyle(.borderless)
                }
            }

            Button {
                dismiss()
                model.showPairing = true
            } label: {
                Label(L10n.tr("add_parent_phone"), systemImage: "plus.circle")
                    .foregroundStyle(BabyPalette.accent)
            }

            if !model.pairedParentNames.isEmpty {
                Button(L10n.tr("set_unpair_nursery"), role: .destructive) {
                    showUnpairAllConfirm = true
                }
            }
        }
    }
}
