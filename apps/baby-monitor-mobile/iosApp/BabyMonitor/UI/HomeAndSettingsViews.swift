import BabyMonitorShared
import PlainOssUI
import SwiftUI

struct NurseryHomeView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let app: AppState
    let onStart: () -> Void
    let onAddParent: () -> Void
    let onSettings: () -> Void
    let onChangeMode: () -> Void

    @State private var showDeleteConfirm = false

    var body: some View {
        let nursery = app.pairings.nursery
        let parents = nursery?.parents ?? []

        BmScreen {
            HStack {
                Button(L10n.string("mode_back"), action: onChangeMode)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                Spacer()
                BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings"), action: onSettings)
            }

            Spacer().frame(height: 4)

            HStack(spacing: 12) {
                Image(systemName: "bed.double.fill")
                    .font(.title)
                    .foregroundStyle(c.accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.string("home_nursery_title"))
                        .font(.largeTitle.weight(.bold))
                    Text(controller.platform.device.deviceName)
                        .font(.subheadline)
                        .foregroundStyle(c.muted)
                }
            }

            Text(L10n.string("home_nursery_body"))
                .font(.body)
                .foregroundStyle(c.muted)

            VStack(alignment: .leading, spacing: 8) {
                Text(L10n.string("set_parent_phones"))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(c.muted)
                ForEach(parents, id: \.id) { p in
                    HStack(spacing: 10) {
                        Image(systemName: "iphone")
                            .foregroundStyle(c.accent)
                        Text(BmFormat.friendlyName(p.name) ?? p.name)
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        Button(L10n.string("set_unpair_short")) {
                            controller.unpairParentPhone(deviceId: p.id)
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(c.alert)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .padding(.vertical, 2)
                }
                Button(action: onAddParent) {
                    Label(L10n.string("add_parent_phone"), systemImage: "plus.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(c.accent)
                        .frame(minHeight: 44)
                }
                .padding(.top, 2)
            }
            .padding(16)
            .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)

            Spacer()

            BmPrimaryButton(title: L10n.string("start_listening"), action: onStart)

            Button(L10n.string("set_unpair_nursery")) { showDeleteConfirm = true }
                .font(.subheadline)
                .foregroundStyle(c.alert)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .confirmationDialog(L10n.string("set_unpair_nursery"), isPresented: $showDeleteConfirm, titleVisibility: .visible) {
            Button(L10n.string("set_unpair_nursery"), role: .destructive) {
                controller.deleteNurseryRoom()
            }
            Button(L10n.string("cancel"), role: .cancel) {}
        } message: {
            Text(L10n.string("set_unpair_confirm"))
        }
    }
}

struct ParentHomeView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let app: AppState
    let nowMs: Int64
    let onStart: (String) -> Void
    let onAddBaby: () -> Void
    let onSettings: () -> Void
    let onChangeMode: () -> Void

    var body: some View {
        let babies = app.pairings.parents
        let picked = babies.first(where: { $0.roomId == app.homePick }) ?? babies.first

        BmScreen {
            HStack {
                Button(L10n.string("mode_back"), action: onChangeMode)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                Spacer()
                BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings"), action: onSettings)
            }

            if let stopped = app.parentStopped, nowMs < stopped.offerUntil {
                StopOfferBanner(
                    controller: controller,
                    stopped: stopped,
                    babyName: L10n.babyDisplayName(babies.first(where: { $0.roomId == stopped.roomId })?.babyName)
                )
            }

            if babies.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(babies, id: \.roomId) { baby in
                            let selected = baby.roomId == picked?.roomId
                            Button(L10n.babyDisplayName(baby.babyName)) {
                                controller.pickBabyPhone(roomId: baby.roomId)
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(selected ? c.accentInk : c.fg)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 44)
                            .plainGlassPill(
                                interactive: true,
                                tint: selected ? c.accent : nil,
                                fallbackFill: selected ? c.accent : c.surface
                            )
                        }
                    }
                }
            }

            Spacer()

            if let baby = picked {
                let status = app.babyPhones[baby.roomId]
                VStack(spacing: 14) {
                    BabyIllustration(state: .quiet, level: 0, animate: false)
                        .frame(width: 190, height: 190)

                    Text(L10n.babyDisplayName(baby.babyName))
                        .font(.largeTitle.weight(.bold))

                    statusLabel(status: status, phoneName: baby.babyPhoneName)
                }
                .frame(maxWidth: .infinity)

                Spacer()

                BmPrimaryButton(title: L10n.format("home_listen_to", L10n.babyDisplayName(baby.babyName))) {
                    onStart(baby.roomId)
                }
            }

            Button(action: onAddBaby) {
                Label(L10n.string("picker_add"), systemImage: "plus.circle")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.accent)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .contentShape(Rectangle())
            }
        }
        .onAppear {
            controller.watchBabyPhones(watch: true)
            if let picked { controller.awaitBabyPhone(roomId: picked.roomId) }
        }
        .onDisappear {
            controller.watchBabyPhones(watch: false)
            controller.awaitBabyPhone(roomId: nil)
        }
    }

    @ViewBuilder
    private func statusLabel(status: BabyPhoneStatus?, phoneName: String) -> some View {
        if let status {
            switch onEnum(of: status) {
            case .listening:
                HStack(spacing: 8) {
                    BreathingDot(color: c.ok)
                    Text(L10n.string("home_nursery_ready"))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(c.ok)
                }
            case .notListening(let s):
                VStack(spacing: 4) {
                    let text = s.since.map { L10n.format("bp_not_listening_since", BmFormat.since($0.int64Value, now: nowMs)) } ?? L10n.string("bp_not_listening")
                    Text(text).font(.subheadline).monospacedDigit().foregroundStyle(c.muted)
                    Text(L10n.format("bp_start_listening_hint", phoneName))
                        .font(.caption).foregroundStyle(c.muted).multilineTextAlignment(.center)
                }
            case .unreachable(let s):
                VStack(spacing: 4) {
                    Text(L10n.format("bp_unreachable_since", BmFormat.since(s.since, now: nowMs)))
                        .font(.subheadline).monospacedDigit().foregroundStyle(c.warn)
                    Text(L10n.format("bp_unreachable_hint", phoneName))
                        .font(.caption).foregroundStyle(c.muted).multilineTextAlignment(.center)
                }
            case .checking:
                Text(L10n.string("bp_checking")).font(.subheadline).foregroundStyle(c.muted)
            case .unknown:
                Text(L10n.string("bp_unknown")).font(.subheadline).foregroundStyle(c.muted)
            }
        } else {
            Text(L10n.string("bp_checking")).font(.subheadline).foregroundStyle(c.muted)
        }
    }
}

struct StopOfferBanner: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let stopped: ParentStopped
    let babyName: String

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            switch stopped.nursery {
            case .listening:
                Text(L10n.format("stopped_here", babyName)).font(.subheadline.weight(.semibold))
                BmSecondaryButton(title: L10n.string("stop_it_too")) {
                    controller.stopNurseryToo()
                }
            case .stopping:
                Text(L10n.string("stopping_nursery")).font(.subheadline)
            case .stopped:
                Text(L10n.string("stopped_both")).font(.subheadline.weight(.semibold)).foregroundStyle(c.ok)
            case .unreachable:
                Text(L10n.format("stop_nursery_unreachable", babyName)).font(.subheadline).foregroundStyle(c.warn)
            }
        }
        .padding(14)
        .plainGlassSurface(cornerRadius: 18, fallbackFill: c.surface2)
    }
}

struct SettingsView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let app: AppState
    let onAddBabyPhone: () -> Void
    let onBack: () -> Void

    @State private var babyPhoneToForget: ParentPairing?

    var body: some View {
        let s = app.settings

        BmScreen(scroll: false) {
            HStack {
                BmRoundIconButton(systemName: "chevron.backward", label: L10n.string("back"), action: onBack)
                Text(L10n.string("settings"))
                    .font(.title2.weight(.bold))
                Spacer()
            }

            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 18) {
                    SectionCard(title: L10n.string("set_alerts")) {
                        PickerRow(
                            title: L10n.string("alert_me_for"),
                            options: [
                                (AlertMode.crying.name, L10n.string("am_crying")),
                                (AlertMode.babySounds.name, L10n.string("am_baby")),
                                (AlertMode.anySound.name, L10n.string("am_sound")),
                            ],
                            selection: s.alertMode
                        ) { newVal in
                            controller.updateSettings { $0.doCopy(alertMode: newVal, listenMode: $0.listenMode, alertStyle: $0.alertStyle, videoAutoStopMinutes: $0.videoAutoStopMinutes, nightMode: $0.nightMode, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: $0.nightOverride, nightOverrideUntil: $0.nightOverrideUntil, showHears: $0.showHears) }
                        }

                        Divider().overlay(c.surface2)

                        PickerRow(
                            title: L10n.string("set_alert_style"),
                            options: [
                                (AlertStyle.loud.name, L10n.string("set_alert_loud")),
                                (AlertStyle.gentle.name, L10n.string("set_alert_gentle")),
                            ],
                            selection: s.alertStyle
                        ) { newVal in
                            controller.updateSettings { $0.doCopy(alertMode: $0.alertMode, listenMode: $0.listenMode, alertStyle: newVal, videoAutoStopMinutes: $0.videoAutoStopMinutes, nightMode: $0.nightMode, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: $0.nightOverride, nightOverrideUntil: $0.nightOverrideUntil, showHears: $0.showHears) }
                        }

                        BmSecondaryButton(title: L10n.string(s.style == .gentle ? "set_test_gentle" : "set_test_alarm")) {
                            controller.testAlarm()
                        }
                    }

                    SectionCard(title: L10n.string("set_video")) {
                        let videoOptions: [(String, String)] = Settings.companion.VIDEO_AUTO_STOP_OPTIONS.map { mins in
                            let value = mins.intValue
                            return (String(value), L10n.format("set_minutes", value))
                        }
                        PickerRow(
                            title: L10n.string("set_video_auto_off"),
                            options: videoOptions,
                            selection: String(s.videoAutoStopMinutes)
                        ) { newVal in
                            let mins = Int32(newVal) ?? 10
                            controller.updateSettings { $0.doCopy(alertMode: $0.alertMode, listenMode: $0.listenMode, alertStyle: $0.alertStyle, videoAutoStopMinutes: mins, nightMode: $0.nightMode, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: $0.nightOverride, nightOverrideUntil: $0.nightOverrideUntil, showHears: $0.showHears) }
                        }
                    }

                    SectionCard(title: L10n.string("set_display")) {
                        PickerRow(
                            title: L10n.string("set_night_mode"),
                            options: [
                                ("auto", L10n.string("set_night_auto")),
                                ("on", L10n.string("set_night_on")),
                                ("off", L10n.string("set_night_off")),
                            ],
                            selection: s.nightMode
                        ) { newVal in
                            controller.updateSettings { $0.doCopy(alertMode: $0.alertMode, listenMode: $0.listenMode, alertStyle: $0.alertStyle, videoAutoStopMinutes: $0.videoAutoStopMinutes, nightMode: newVal, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: false, nightOverrideUntil: 0, showHears: $0.showHears) }
                        }

                        Toggle(isOn: Binding(
                            get: { s.showHears },
                            set: { v in
                                controller.updateSettings { $0.doCopy(alertMode: $0.alertMode, listenMode: $0.listenMode, alertStyle: $0.alertStyle, videoAutoStopMinutes: $0.videoAutoStopMinutes, nightMode: $0.nightMode, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: $0.nightOverride, nightOverrideUntil: $0.nightOverrideUntil, showHears: v) }
                            }
                        )) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.string("set_show_hears")).font(.subheadline.weight(.medium))
                                Text(L10n.string("set_show_hears_body")).font(.caption).foregroundStyle(c.muted)
                            }
                        }
                        .tint(c.accent)
                    }

                    if !app.pairings.parents.isEmpty {
                        SectionCard(title: L10n.string("set_baby_phones")) {
                            ForEach(app.pairings.parents, id: \.roomId) { p in
                                HStack(spacing: 10) {
                                    VStack(alignment: .leading) {
                                        Text(L10n.babyDisplayName(p.babyName)).font(.subheadline.weight(.semibold))
                                        Text(p.babyPhoneName).font(.caption).foregroundStyle(c.muted)
                                    }
                                    Spacer()
                                    Button(L10n.string("set_unpair_short")) {
                                        babyPhoneToForget = p
                                    }
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(c.alert)
                                    .frame(minWidth: 44, minHeight: 44)
                                    .contentShape(Rectangle())
                                }
                            }
                            Button(action: onAddBabyPhone) {
                                Label(L10n.string("picker_add"), systemImage: "plus.circle.fill")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(c.accent)
                                    .frame(minHeight: 44)
                            }
                        }
                    }

                    SectionCard(title: L10n.string("set_about")) {
                        Text(L10n.string("set_privacy")).font(.footnote).foregroundStyle(c.muted)
                        Text(L10n.string("set_safety")).font(.footnote).foregroundStyle(c.muted)
                    }
                }
            }
        }
        .confirmationDialog(L10n.string("set_unpair_short"), isPresented: Binding(
            get: { babyPhoneToForget != nil },
            set: { if !$0 { babyPhoneToForget = nil } }
        ), titleVisibility: .visible) {
            Button(L10n.string("set_unpair_short"), role: .destructive) {
                if let target = babyPhoneToForget {
                    controller.forgetBabyPhone(roomId: target.roomId)
                }
            }
            Button(L10n.string("cancel"), role: .cancel) {}
        } message: {
            Text(L10n.string("set_unpair_confirm"))
        }
    }
}

private struct SectionCard<Content: View>: View {
    @Environment(\.bmColors) private var c
    let title: String
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(c.accent)
            content()
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(c.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

private struct PickerRow: View {
    @Environment(\.bmColors) private var c
    let title: String
    let options: [(String, String)]
    let selection: String
    let onSelect: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.subheadline.weight(.medium))
            HStack(spacing: 8) {
                ForEach(options, id: \.0) { value, label in
                    let active = value == selection
                    Button(label) { onSelect(value) }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(active ? c.accentInk : c.fg)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .padding(.horizontal, 6)
                        .background(active ? c.accent : c.surface2, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
        }
    }
}
