import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct ParentView: View {
    @Bindable var model: AppModel

    private var statusColor: Color {
        switch model.sessionState {
        case .quiet: return BabyPalette.ok
        case .stirring: return BabyPalette.warn
        case .alert: return BabyPalette.alert
        }
    }

    var body: some View {
        ZStack {
            BabyPalette.bg.ignoresSafeArea()
            ScrollView {
                VStack(spacing: 20) {
                    header
                    monitorHero
                    if model.howlCutDb > 0 {
                        howlBanner
                    }
                    hearsCard
                    controlsGrid
                    tonightRow
                    babyPhonesSection
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 16)
                .frame(maxWidth: 640)
                .frame(maxWidth: .infinity)
            }
        }
        .sheet(isPresented: $model.showHearsSheet) {
            HearsDetailSheet(model: model)
        }
        .sheet(isPresented: $model.showTonight) {
            TonightSheet(model: model)
        }
        .sheet(isPresented: $model.showBabyPhonePicker) {
            BabyPhoneSheet(model: model)
        }
    }

    private var header: some View {
        HStack {
            Button {
                model.returnToRoleChoice()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.headline)
                    .foregroundStyle(BabyPalette.fg)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
            }
            .accessibilityLabel(L10n.tr("back"))

            Spacer()
            Text(L10n.tr("mode_parent"))
                .font(.headline)
                .foregroundStyle(BabyPalette.fg)
            Spacer()

            HStack(spacing: 8) {
                Button {
                    model.showPairing = true
                } label: {
                    Image(systemName: "plus")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
                }
                .accessibilityLabel(L10n.tr("picker_add"))

                Button {
                    model.showSettings = true
                } label: {
                    Image(systemName: "gearshape.fill")
                        .font(.headline)
                        .foregroundStyle(BabyPalette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: BabyPalette.surface)
                }
                .accessibilityLabel(L10n.tr("settings"))
            }
        }
    }

    private var monitorHero: some View {
        VStack(spacing: 14) {
            ZStack {
                Circle()
                    .fill(statusColor.opacity(0.14))
                    .frame(width: 148, height: 148)
                    .overlay(Circle().strokeBorder(statusColor, lineWidth: 2.5))
                Image(systemName: model.sessionState == .alert ? "bell.and.waves.left.and.right.fill" : "ear.fill")
                    .font(.system(size: 48, weight: .semibold))
                    .foregroundStyle(statusColor)
            }
            Text(
                model.sessionState == .alert
                    ? L10n.tr("alert_crying", model.activeBabyName)
                    : L10n.tr("hears_now", model.heardLabel(model.heard))
            )
            .font(.title3.weight(.semibold))
            .foregroundStyle(BabyPalette.fg)
            .multilineTextAlignment(.center)

            Text(L10n.tr("mode_alerts", model.alertModeTitle(model.settings.alertMode)))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.muted)

            if model.sessionState == .alert {
                HStack(spacing: 12) {
                    Button(L10n.tr("alert_going")) {
                        model.acknowledgeAlert()
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .background(BabyPalette.accent, in: Capsule())
                    .foregroundStyle(Color.black)
                    .fontWeight(.semibold)

                    Button(L10n.tr("alert_snooze")) {
                        model.snoozeAlerts(minutes: 5)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(BabyPalette.surfaceElevated, in: Capsule())
                    .foregroundStyle(BabyPalette.fg)
                }
            } else if !model.isMonitoring && model.activeRoomId != nil {
                Button {
                    model.startMonitoring()
                } label: {
                    Text(L10n.tr("home_start"))
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 28)
                        .padding(.vertical, 12)
                        .background(BabyPalette.accent, in: Capsule())
                        .foregroundStyle(Color.black)
                }
                .accessibilityIdentifier("parent_start_monitoring")
            } else if let untilMs = model.snoozedUntilMs, model.isSnoozed {
                HStack(spacing: 8) {
                    Image(systemName: "bell.slash.fill")
                        .foregroundStyle(BabyPalette.warn)
                    Text(Date(timeIntervalSince1970: Double(untilMs) / 1_000), style: .time)
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(BabyPalette.warn)
                    Button(L10n.tr("cancel")) {
                        model.cancelSnooze()
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(BabyPalette.accent)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .strokeBorder(statusColor.opacity(0.22), lineWidth: 1)
        )
    }

    private var howlBanner: some View {
        HStack {
            Image(systemName: "speaker.wave.1.fill")
                .foregroundStyle(BabyPalette.warn)
            Text(L10n.tr("sound_lowered_howl"))
                .font(.subheadline)
                .foregroundStyle(BabyPalette.fg)
            Spacer()
            Button(L10n.tr("sound_restore")) {
                model.restoreHowlVolume()
            }
            .foregroundStyle(BabyPalette.accent)
            .fontWeight(.semibold)
        }
        .padding(14)
        .background(BabyPalette.warn.opacity(0.14), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var hearsCard: some View {
        Button {
            model.showHearsSheet = true
        } label: {
            HStack {
                Label(L10n.tr("hears_detail_title"), systemImage: "waveform.path.ecg")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.fg)
                Spacer()
                Text(model.heardLabel(model.heard))
                    .font(.subheadline)
                    .foregroundStyle(BabyPalette.accent)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(BabyPalette.muted)
            }
            .padding(16)
            .plainGlassSurface(cornerRadius: 18, fallbackFill: BabyPalette.surface)
        }
        .buttonStyle(.plain)
    }

    private var tonightRow: some View {
        Button {
            model.showTonight = true
        } label: {
            HStack {
                Label(L10n.tr("tonight"), systemImage: "list.bullet.rectangle")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(BabyPalette.fg)
                Spacer()
                Text("\(model.nightLog.events.count)")
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(BabyPalette.muted)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(BabyPalette.muted)
            }
            .padding(16)
            .plainGlassSurface(cornerRadius: 18, fallbackFill: BabyPalette.surface)
        }
        .buttonStyle(.plain)
    }

    private var controlsGrid: some View {
        HStack(spacing: 12) {
            Button {
                model.isTalking.toggle()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.isTalking ? "mic.fill" : "mic")
                        .font(.title3)
                    Text(L10n.tr("act_talk"))
                        .font(.caption.weight(.medium))
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(model.isTalking ? Color.black : BabyPalette.fg)
                .background(
                    model.isTalking ? BabyPalette.accent : BabyPalette.surface,
                    in: RoundedRectangle(cornerRadius: 18, style: .continuous)
                )
            }

            Button {
                model.isVideoActive.toggle()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.isVideoActive ? "video.fill" : "video")
                        .font(.title3)
                    Text(L10n.tr("act_watch"))
                        .font(.caption.weight(.medium))
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(model.isVideoActive ? BabyPalette.ok : BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            Button {
                model.settings.nightLightOn.toggle()
            } label: {
                VStack(spacing: 6) {
                    Image(systemName: model.settings.nightLightOn ? "lightbulb.fill" : "lightbulb")
                        .font(.title3)
                    Text(L10n.tr("act_glow"))
                        .font(.caption.weight(.medium))
                }
                .frame(maxWidth: .infinity, minHeight: 72)
                .foregroundStyle(model.settings.nightLightOn ? BabyPalette.accent : BabyPalette.fg)
                .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
        }
    }

    private var babyPhonesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(L10n.tr("mode_baby"))
                .font(.footnote.weight(.semibold))
                .foregroundStyle(BabyPalette.muted)
                .padding(.horizontal, 4)

            if model.babyPhones.isEmpty {
                Button {
                    model.showPairing = true
                } label: {
                    HStack {
                        Image(systemName: "qrcode.viewfinder")
                            .foregroundStyle(BabyPalette.accent)
                        Text(L10n.tr("picker_add"))
                            .foregroundStyle(BabyPalette.fg)
                        Spacer()
                        Image(systemName: "chevron.right")
                            .foregroundStyle(BabyPalette.muted)
                    }
                    .padding(16)
                    .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
            } else {
                ForEach(model.babyPhones) { phone in
                    Button {
                        model.showBabyPhonePicker = true
                    } label: {
                        HStack {
                            Circle()
                                .fill(phone.status == .listening ? BabyPalette.ok : BabyPalette.muted)
                                .frame(width: 10, height: 10)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(phone.name)
                                    .font(.body.weight(.medium))
                                    .foregroundStyle(BabyPalette.fg)
                                Text(model.babyPhoneStatusLabel(phone.status))
                                    .font(.caption)
                                    .foregroundStyle(BabyPalette.muted)
                            }
                            Spacer()
                            if model.activeRoomId == phone.roomId {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundStyle(BabyPalette.ok)
                            }
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(BabyPalette.muted)
                        }
                        .padding(16)
                        .background(BabyPalette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

private struct BabyPhoneSheet: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                List {
                    ForEach(model.babyPhones) { phone in
                        Button {
                            model.selectBabyPhone(roomId: phone.roomId)
                            dismiss()
                        } label: {
                            HStack {
                                Circle()
                                    .fill(phone.status == .listening ? BabyPalette.ok : BabyPalette.muted)
                                    .frame(width: 10, height: 10)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(phone.name)
                                        .foregroundStyle(BabyPalette.fg)
                                    Text(model.babyPhoneStatusLabel(phone.status))
                                        .font(.caption)
                                        .foregroundStyle(BabyPalette.muted)
                                }
                                Spacer()
                                if model.activeRoomId == phone.roomId {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(BabyPalette.ok)
                                }
                            }
                        }
                        .listRowBackground(BabyPalette.surface)
                    }

                    Button {
                        dismiss()
                        model.showPairing = true
                    } label: {
                        Label(L10n.tr("picker_add"), systemImage: "plus.circle")
                            .foregroundStyle(BabyPalette.accent)
                    }
                    .listRowBackground(BabyPalette.surface)
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle(L10n.tr("picker_title"))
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

private struct HearsDetailSheet: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                VStack(alignment: .leading, spacing: 16) {
                    Text(model.heardLabel(model.heard))
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(BabyPalette.accent)
                    Text(L10n.tr("hears_detail_waiting"))
                        .font(.subheadline)
                        .foregroundStyle(BabyPalette.muted)
                    Text(L10n.tr("hears_detail_note"))
                        .font(.footnote)
                        .foregroundStyle(BabyPalette.muted)
                    Spacer()
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(24)
            }
            .navigationTitle(L10n.tr("hears_detail_title"))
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

private struct TonightSheet: View {
    @Bindable var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                BabyPalette.bg.ignoresSafeArea()
                if model.nightLog.events.isEmpty {
                    Text(L10n.tr("hears_quiet"))
                        .foregroundStyle(BabyPalette.muted)
                } else {
                    List(model.nightLog.events.reversed()) { event in
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(model.nightEventLabel(event.kind))
                                    .foregroundStyle(BabyPalette.fg)
                                if let note = event.note, !note.isEmpty {
                                    Text(note)
                                        .font(.caption)
                                        .foregroundStyle(BabyPalette.muted)
                                }
                            }
                            Spacer()
                            Text(Date(timeIntervalSince1970: Double(event.atMs) / 1_000), style: .time)
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(BabyPalette.muted)
                        }
                        .listRowBackground(BabyPalette.surface)
                    }
                    .scrollContentBackground(.hidden)
                }
            }
            .navigationTitle(L10n.tr("tonight"))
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
