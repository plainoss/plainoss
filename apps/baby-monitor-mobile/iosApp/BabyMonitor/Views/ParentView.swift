import BabyMonitorCore
import PlainOssUI
import SwiftUI

struct ParentView: View {
    @Bindable var model: AppModel
    @State private var renamingBannerRoomId: String?
    @State private var renameDraft = ""

    private var palette: BabyThemeColors {
        BabyThemeColors.palette(night: model.isNightPaletteActive())
    }

    private var statusColor: Color {
        switch model.sessionState {
        case .quiet: return palette.ok
        case .stirring: return palette.warn
        case .alert: return palette.alert
        }
    }

    private var activePhone: BabyPhoneEntry? {
        model.babyPhones.first(where: { $0.roomId == model.activeRoomId })
    }

    private var shouldShowAlertOverlay: Bool {
        model.sessionState == .alert && model.isMonitoring
    }

    var body: some View {
        ZStack {
            palette.bg.ignoresSafeArea()
            ScrollView {
                VStack(spacing: 20) {
                    header
                    if let roomId = model.renameBannerRoomId {
                        renameBabyBanner(roomId: roomId)
                    }
                    if let offer = model.stopOffer, !model.isMonitoring {
                        StopOfferBanner(
                            offer: offer,
                            name: model.activeBabyName,
                            palette: palette,
                            onStopToo: { model.stopNurseryFromOffer() }
                        )
                    }
                    if let stateCard = stateBannerKind {
                        ParentStateCard(
                            kind: stateCard,
                            name: model.activeBabyName,
                            palette: palette,
                            showPauseAlarm: (model.linkLostAlarmActive || model.linkDropSinceMs != nil) && !model.isSnoozed,
                            onPair: { model.showPairing = true },
                            onPauseAlarm: { model.snoozeAlerts(minutes: 5) }
                        )
                    }
                    if let problem = model.nurseryProblem {
                        warningBanner(
                            icon: "exclamationmark.triangle.fill",
                            text: L10n.tr(problem == .microphone ? "problem_mic" : "problem_detection")
                                + " · "
                                + L10n.tr(problem == .microphone ? "problem_mic_body" : "problem_detection_body"),
                            tint: palette.alert
                        )
                    }
                    if model.isNurseryLowBattery, let battery = model.nurseryBattery {
                        warningBanner(
                            icon: "battery.25",
                            text: L10n.tr("nursery_battery_low", battery),
                            tint: palette.warn
                        )
                    }
                    if model.isVideoActive && model.remoteVideoTrack != nil {
                        VideoTrackRepresentable(handle: model.remoteVideoTrack)
                            .frame(maxWidth: .infinity)
                            .frame(height: 240)
                            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                    }
                    monitorHero
                    if model.howlCutDb > 0 {
                        howlBanner
                    }
                    if model.settings.showHears {
                        hearsCard
                    }
                    if model.isMonitoring {
                        controlsGrid
                            .disabled(!model.isConnected)
                            .opacity(model.isConnected ? 1 : 0.45)
                        stopMonitoringLink {
                            model.stopMonitoring()
                        }
                    }
                    tonightRow
                    babyPhonesSection
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 16)
                .frame(maxWidth: 640)
                .frame(maxWidth: .infinity)
            }

            if shouldShowAlertOverlay {
                AlertOverlayView(model: model, palette: palette)
                    .transition(.opacity)
                    .zIndex(10)
            }
        }
        .animation(.easeInOut(duration: 0.22), value: shouldShowAlertOverlay)
        .sheet(isPresented: $model.showHearsSheet) {
            HearsDetailSheet(model: model, palette: palette)
        }
        .sheet(isPresented: $model.showTonight) {
            TonightSheet(model: model, palette: palette)
        }
        .sheet(isPresented: $model.showBabyPhonePicker) {
            BabyPhoneSheet(model: model, palette: palette)
        }
        .sheet(isPresented: $model.showLightSheet) {
            LightSheet(model: model, palette: palette)
        }
        .onAppear {
            model.requestNotificationPermissionIfNeeded()
        }
        .alert(
            L10n.tr("set_rename"),
            isPresented: Binding(
                get: { renamingBannerRoomId != nil },
                set: { if !$0 { renamingBannerRoomId = nil } }
            )
        ) {
            TextField(L10n.tr("baby_name_label"), text: $renameDraft)
                .textInputAutocapitalization(.words)
            Button(L10n.tr("save")) {
                if let target = renamingBannerRoomId {
                    model.renameBabyPhone(roomId: target, name: renameDraft)
                    if model.renameBannerRoomId == target {
                        model.renameBannerRoomId = nil
                    }
                }
                renamingBannerRoomId = nil
            }
            Button(L10n.tr("cancel"), role: .cancel) {
                renamingBannerRoomId = nil
            }
        }
        .alert(
            L10n.tr("mic_needed_to_talk"),
            isPresented: $model.showMicPermissionDeniedAlert
        ) {
            Button(L10n.tr("perm_open_settings")) {
                IosPermissions.shared.openAppSettings()
            }
            Button(L10n.tr("cancel"), role: .cancel) {}
        } message: {
            Text(L10n.tr("perm_denied"))
        }
    }

    private func renameBabyBanner(roomId: String) -> some View {
        HStack(alignment: .center, spacing: 10) {
            Image(systemName: "pencil")
                .font(.subheadline)
                .foregroundStyle(palette.accent)
            VStack(alignment: .leading, spacing: 6) {
                Text(L10n.tr("banner_rename_baby"))
                    .font(.footnote)
                    .foregroundStyle(palette.fg)
                    .fixedSize(horizontal: false, vertical: true)
                Button {
                    let existing = model.babyPhones.first(where: { $0.roomId == roomId })?.name ?? ""
                    renameDraft = (existing == L10n.tr("mode_baby")) ? "" : existing
                    renamingBannerRoomId = roomId
                } label: {
                    Text(L10n.tr("set_rename"))
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(palette.accent)
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
            Button {
                model.renameBannerRoomId = nil
            } label: {
                Image(systemName: "xmark")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(palette.muted)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L10n.tr("cancel"))
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
        .padding(.vertical, 8)
        .background(palette.surfaceElevated, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(palette.accent.opacity(0.32), lineWidth: 1)
        )
    }

    private var stateBannerKind: ParentStateKind? {
        if model.babyPhones.isEmpty || model.activeRoomId == nil {
            return .unpaired
        }
        guard let phone = activePhone else { return .unpaired }
        if !model.isMonitoring {
            switch phone.status {
            case .offline: return .offline
            case .checking: return .checking
            case .notListening: return .notListening
            case .unreachable: return .unreachable
            default: return .ready
            }
        }
        if !model.isConnected {
            switch phone.status {
            case .offline: return .offline
            case .unreachable: return .unreachable
            default: return nil
            }
        }
        return nil
    }

    private var header: some View {
        HStack {
            Button {
                model.returnToRoleChoice()
            } label: {
                Image(systemName: "chevron.backward")
                    .font(.headline)
                    .foregroundStyle(palette.fg)
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true, fallbackFill: palette.surface)
            }
            .accessibilityLabel(L10n.tr("back"))

            Spacer()
            Text(L10n.tr("mode_parent"))
                .font(.headline)
                .foregroundStyle(palette.fg)
            Spacer()

            HStack(spacing: 8) {
                Button {
                    model.toggleNightOverride()
                } label: {
                    Image(systemName: model.isNightPaletteActive() ? "moon.fill" : "moon")
                        .font(.headline)
                        .foregroundStyle(model.isNightPaletteActive() ? palette.accent : palette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: palette.surface)
                }
                .accessibilityLabel(L10n.tr("night_colours"))

                Button {
                    model.showPairing = true
                } label: {
                    Image(systemName: "plus")
                        .font(.headline)
                        .foregroundStyle(palette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: palette.surface)
                }
                .accessibilityLabel(L10n.tr("picker_add"))

                Button {
                    model.showSettings = true
                } label: {
                    Image(systemName: "gearshape.fill")
                        .font(.headline)
                        .foregroundStyle(palette.fg)
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true, fallbackFill: palette.surface)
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
                    ? (model.isTestAlert ? L10n.tr("alert_test") : L10n.sentence("alert_crying", model.activeBabyName))
                    : L10n.tr("hears_now", model.heardLabel(model.heard))
            )
            .font(.title3.weight(.semibold))
            .foregroundStyle(palette.fg)
            .multilineTextAlignment(.center)

            Text(L10n.tr("mode_alerts", model.alertModeTitle(model.settings.alertMode)))
                .font(.subheadline)
                .foregroundStyle(palette.muted)

            if model.sessionState == .alert {
                HStack(spacing: 12) {
                    Button(L10n.tr("alert_going")) {
                        model.acknowledgeAlert()
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .background(palette.accent, in: Capsule())
                    .foregroundStyle(palette.accentInk)
                    .fontWeight(.semibold)

                    Button(L10n.tr("alert_snooze")) {
                        model.snoozeAlerts(minutes: 5)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(palette.surfaceElevated, in: Capsule())
                    .foregroundStyle(palette.fg)
                }
            } else if !model.isMonitoring && model.activeRoomId != nil {
                Button {
                    model.startMonitoring()
                } label: {
                    Text(L10n.tr("home_start"))
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 28)
                        .padding(.vertical, 12)
                        .background(palette.accent, in: Capsule())
                        .foregroundStyle(palette.accentInk)
                }
                .accessibilityIdentifier("parent_start_monitoring")
            } else if let untilMs = model.snoozedUntilMs, model.isSnoozed {
                HStack(spacing: 8) {
                    Image(systemName: "bell.slash.fill")
                        .foregroundStyle(palette.warn)
                    Text(
                        L10n.tr(
                            "ntf_paused_until",
                            Date(timeIntervalSince1970: Double(untilMs) / 1_000).formatted(date: .omitted, time: .shortened)
                        )
                    )
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(palette.warn)
                    Button(L10n.tr("cancel")) {
                        model.cancelSnooze()
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.accent)
                    .plainMinTouchTarget(44)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .background(palette.surface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .strokeBorder(statusColor.opacity(0.22), lineWidth: 1)
        )
    }

    private func warningBanner(icon: String, text: String, tint: Color) -> some View {
        HStack(alignment: .center, spacing: 10) {
            Image(systemName: icon)
                .font(.subheadline)
                .foregroundStyle(tint)
            Text(text)
                .font(.footnote)
                .foregroundStyle(palette.fg)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(14)
        .background(tint.opacity(0.14), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var howlBanner: some View {
        HStack {
            Image(systemName: "speaker.wave.1.fill")
                .foregroundStyle(palette.warn)
            Text(L10n.tr("sound_lowered_howl"))
                .font(.subheadline)
                .foregroundStyle(palette.fg)
            Spacer()
            Button(L10n.tr("sound_restore")) {
                model.restoreHowlVolume()
            }
            .foregroundStyle(palette.accent)
            .fontWeight(.semibold)
        }
        .padding(14)
        .background(palette.warn.opacity(0.14), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var hearsCard: some View {
        Button {
            model.showHearsSheet = true
        } label: {
            HStack {
                Label(L10n.tr("hears_detail_title"), systemImage: "waveform.path.ecg")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(palette.fg)
                Spacer()
                Text(model.heardLabel(model.heard))
                    .font(.subheadline)
                    .foregroundStyle(palette.accent)
                Image(systemName: "chevron.forward")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.muted)
            }
            .padding(16)
            .frame(maxWidth: .infinity)
            .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: palette.surface)
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("hears_card")
    }

    private var tonightRow: some View {
        Button {
            model.showTonight = true
        } label: {
            HStack {
                Label(L10n.tr("tonight"), systemImage: "list.bullet.rectangle")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(palette.fg)
                Spacer()
                Text("\(model.nightLog.events.count)")
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(palette.muted)
                Image(systemName: "chevron.forward")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.muted)
            }
            .padding(16)
            .frame(maxWidth: .infinity)
            .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: palette.surface)
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("tonight_row")
    }

    private var controlsGrid: some View {
        HStack(spacing: 12) {
            HoldToTalkTile(model: model, palette: palette, minHeight: 72)

            Button {
                model.toggleVideo()
            } label: {
                VStack(spacing: 4) {
                    Image(systemName: model.isVideoActive ? "video.fill" : "video")
                        .font(.title3)
                    Text(L10n.tr("act_watch"))
                        .font(.caption.weight(.medium))
                        .lineLimit(2)
                        .minimumScaleFactor(0.78)
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 6)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 72, maxHeight: .infinity)
                .foregroundStyle(model.isVideoActive ? palette.ok : palette.fg)
                .background(palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            .buttonStyle(.plain)

            Button {
                model.showLightSheet = true
            } label: {
                VStack(spacing: 4) {
                    Image(systemName: model.settings.nightLightOn ? "lightbulb.fill" : "lightbulb")
                        .font(.title3)
                    Text(L10n.tr("act_glow"))
                        .font(.caption.weight(.medium))
                        .lineLimit(2)
                        .minimumScaleFactor(0.78)
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 6)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 72, maxHeight: .infinity)
                .foregroundStyle(model.settings.nightLightOn ? palette.accent : palette.fg)
                .background(palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            .buttonStyle(.plain)
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private var babyPhonesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(L10n.tr("mode_baby"))
                .font(.footnote.weight(.semibold))
                .foregroundStyle(palette.muted)
                .padding(.horizontal, 4)

            if model.babyPhones.isEmpty {
                Button {
                    model.showPairing = true
                } label: {
                    HStack {
                        Image(systemName: "qrcode.viewfinder")
                            .foregroundStyle(palette.accent)
                        Text(L10n.tr("picker_add"))
                            .foregroundStyle(palette.fg)
                        Spacer()
                        Image(systemName: "chevron.forward")
                            .foregroundStyle(palette.muted)
                    }
                    .padding(16)
                    .background(palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
            } else {
                ForEach(model.babyPhones) { phone in
                    Button {
                        model.showBabyPhonePicker = true
                    } label: {
                        HStack {
                            Circle()
                                .fill(phone.status == .listening ? palette.ok : palette.muted)
                                .frame(width: 10, height: 10)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(phone.name)
                                    .font(.body.weight(.medium))
                                    .foregroundStyle(palette.fg)
                                Text(model.babyPhoneStatusLabel(phone.status))
                                    .font(.caption)
                                    .foregroundStyle(palette.muted)
                            }
                            Spacer()
                            if model.activeRoomId == phone.roomId {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundStyle(palette.ok)
                            }
                            Image(systemName: "chevron.forward")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.muted)
                        }
                        .padding(16)
                        .background(palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func stopMonitoringLink(action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: "stop.circle.fill")
                    .font(.subheadline)
                Text(L10n.tr("stop_monitoring"))
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundStyle(palette.muted)
            .frame(minHeight: 44)
            .padding(.horizontal, 12)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Full-Screen Alert Overlay

private struct AlertOverlayView: View {
    @Bindable var model: AppModel
    let palette: BabyThemeColors

    private var titleText: String {
        if model.isTestAlert {
            return L10n.tr("alert_test")
        }
        switch model.settings.alertMode {
        case .crying: return L10n.sentence("alert_crying", model.activeBabyName)
        case .babySounds: return L10n.sentence("alert_baby", model.activeBabyName)
        case .anySound: return L10n.tr("alert_sound")
        }
    }

    private func formatClock(_ elapsedSeconds: Int) -> String {
        let s = max(0, elapsedSeconds)
        let m = s / 60
        let r = s % 60
        return String(format: "%d:%02d", m, r)
    }

    var body: some View {
        ZStack {
            palette.bg.ignoresSafeArea()
            LinearGradient(
                colors: [palette.alert.opacity(0.55), palette.bg, palette.bg],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 16) {
                Spacer(minLength: 12)

                if model.isVideoActive && model.remoteVideoTrack != nil {
                    VideoTrackRepresentable(handle: model.remoteVideoTrack)
                        .frame(maxWidth: .infinity)
                        .frame(height: 220)
                        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                } else {
                    ZStack {
                        Circle()
                            .fill(palette.alert.opacity(0.20))
                            .frame(width: 190, height: 190)
                            .overlay(Circle().strokeBorder(palette.alert, lineWidth: 3))
                        Image(systemName: "bell.and.waves.left.and.right.fill")
                            .font(.system(size: 64, weight: .semibold))
                            .foregroundStyle(palette.alert)
                    }
                }

                Text(titleText)
                    .font(.largeTitle.weight(.bold))
                    .foregroundStyle(palette.fg)
                    .multilineTextAlignment(.center)

                TimelineView(.periodic(from: .now, by: 1)) { context in
                    let startedMs = model.alertStartedAtMs ?? Int64(context.date.timeIntervalSince1970 * 1_000)
                    let elapsed = Int((Int64(context.date.timeIntervalSince1970 * 1_000) - startedMs) / 1_000)
                    Text(L10n.tr("alert_for", formatClock(elapsed)))
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(palette.muted)
                        .multilineTextAlignment(.center)
                }

                Spacer()

                HStack(spacing: 10) {
                    alertActionTile(
                        icon: model.isVideoActive ? "video.fill" : "video",
                        title: L10n.tr("act_watch"),
                        active: model.isVideoActive
                    ) {
                        model.toggleVideo()
                    }
                    HoldToTalkTile(model: model, palette: palette, minHeight: 74)
                    alertActionTile(
                        icon: model.settings.nightLightOn ? "lightbulb.fill" : "lightbulb",
                        title: L10n.tr("act_glow"),
                        active: model.settings.nightLightOn,
                        hint: L10n.tr(model.settings.nightLightOn ? "light_off" : "light_soft")
                    ) {
                        model.showLightSheet = true
                    }
                }
                .fixedSize(horizontal: false, vertical: true)

                HStack(spacing: 12) {
                    Button {
                        model.snoozeAlerts(minutes: 5)
                    } label: {
                        VStack(spacing: 2) {
                            Text(L10n.tr("alert_snooze"))
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                            Text(L10n.tr("alert_snooze_sub"))
                                .font(.caption2)
                                .foregroundStyle(palette.muted)
                        }
                        .frame(maxWidth: .infinity, minHeight: 56)
                        .padding(.horizontal, 8)
                        .background(palette.surfaceElevated, in: Capsule())
                        .foregroundStyle(palette.fg)
                    }

                    Button {
                        model.acknowledgeAlert()
                    } label: {
                        VStack(spacing: 2) {
                            Text(L10n.tr("alert_going"))
                                .font(.subheadline.weight(.bold))
                            Text(L10n.tr("alert_going_sub"))
                                .font(.caption2)
                                .opacity(0.8)
                        }
                        .frame(maxWidth: .infinity, minHeight: 56)
                        .padding(.horizontal, 8)
                        .background(palette.accent, in: Capsule())
                        .foregroundStyle(palette.accentInk)
                    }
                }

                Button {
                    model.stopMonitoring()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "stop.circle.fill")
                            .font(.subheadline)
                        Text(L10n.tr("stop_monitoring"))
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundStyle(palette.muted)
                    .frame(minHeight: 44)
                }
                .buttonStyle(.plain)
            }
            .padding(22)
            .frame(maxWidth: 560)
        }
    }

    private func alertActionTile(
        icon: String,
        title: String,
        active: Bool,
        hint: String? = nil,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.title3)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)
                if let hint {
                    Text(hint)
                        .font(.caption2)
                        .opacity(0.72)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 74, maxHeight: .infinity)
            .foregroundStyle(active ? palette.accentInk : palette.fg)
            .background(active ? palette.accent : palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

private enum TalkGestureState: Equatable {
    case inactive
    case active
    case cancelled
}

private struct HoldToTalkTile: View {
    @Bindable var model: AppModel
    let palette: BabyThemeColors
    var minHeight: CGFloat = 72
    @GestureState private var gestureState: TalkGestureState = .inactive
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private static let holdDurationSeconds: Double = 0.15
    private static let longPressMaxDistance: CGFloat = 10
    private static let scrollCancelVerticalThreshold: CGFloat = 24

    private var holdToTalkGesture: some Gesture {
        LongPressGesture(
            minimumDuration: Self.holdDurationSeconds,
            maximumDistance: Self.longPressMaxDistance
        )
        .sequenced(before: DragGesture(minimumDistance: 0))
        .updating($gestureState) { value, state, _ in
            switch value {
            case .first:
                state = .inactive
            case .second(true, let drag):
                if state == .cancelled {
                    return
                }
                if let drag, abs(drag.translation.height) > Self.scrollCancelVerticalThreshold {
                    state = .cancelled
                } else {
                    state = .active
                }
            case .second(false, _):
                state = .inactive
            }
        }
    }

    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: model.isTalking ? "mic.fill" : "mic")
                .font(.title3)
            Text(L10n.tr("act_talk"))
                .font(.caption.weight(.semibold))
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                .minimumScaleFactor(0.78)
                .multilineTextAlignment(.center)
            Text(L10n.tr("light_hold"))
                .font(.caption2)
                .opacity(0.72)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, minHeight: minHeight, maxHeight: .infinity)
        .foregroundStyle(model.isTalking ? palette.accentInk : palette.fg)
        .background(
            model.isTalking ? palette.accent : palette.surface,
            in: RoundedRectangle(cornerRadius: 18, style: .continuous)
        )
        .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .simultaneousGesture(holdToTalkGesture)
        .onChange(of: gestureState == .active) { _, pressing in
            model.setTalking(enabled: pressing)
        }
        .onDisappear {
            if model.isTalking {
                model.setTalking(enabled: false)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(L10n.tr("act_talk"))
        .accessibilityHint(L10n.tr("light_hold"))
        .accessibilityValue(model.isTalking ? L10n.tr("nursery_listening") : "")
        .accessibilityAction {
            model.toggleTalk()
        }
        .accessibilityIdentifier("talk_hold_tile")
    }
}

// MARK: - StopOffer Post-Stop Banner

private struct StopOfferBanner: View {
    let offer: ParentStoppedState
    let name: String
    let palette: BabyThemeColors
    let onStopToo: () -> Void

    private var message: String {
        switch offer.nursery {
        case .listening: return L10n.tr("stopped_here", name)
        case .stopping: return L10n.tr("stopping_nursery")
        case .stopped: return L10n.tr("stopped_both")
        case .unreachable: return L10n.tr("stop_nursery_unreachable", name)
        }
    }

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                switch offer.nursery {
                case .listening:
                    Circle().fill(palette.ok).frame(width: 10, height: 10)
                case .stopping:
                    ProgressView().tint(palette.accent).scaleEffect(0.8)
                case .stopped:
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(palette.ok)
                case .unreachable:
                    Image(systemName: "wifi.slash").foregroundStyle(palette.warn)
                }
                Text(message)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(palette.fg)
                    .multilineTextAlignment(.center)
            }

            if offer.nursery == .listening {
                Button(action: onStopToo) {
                    HStack(spacing: 8) {
                        Image(systemName: "stop.circle.fill")
                        Text(L10n.tr("stop_it_too"))
                            .fontWeight(.bold)
                    }
                    .font(.subheadline)
                    .foregroundStyle(palette.alert)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 10)
                    .background(palette.surfaceElevated, in: Capsule())
                }
                .buttonStyle(.plain)

                let endDate = Date(timeIntervalSince1970: Double(offer.offerUntilMs) / 1_000)
                let startDate = Date(timeIntervalSince1970: Double(offer.offerUntilMs - AppModel.stopOfferDurationMs) / 1_000)
                ProgressView(timerInterval: startDate...endDate, countsDown: true) {
                    EmptyView()
                } currentValueLabel: {
                    EmptyView()
                }
                .progressViewStyle(.linear)
                .tint(palette.accent)
                .frame(maxWidth: 240, maxHeight: 3)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(16)
        .background(palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(palette.divider, lineWidth: 1)
        )
    }
}

// MARK: - Parent Empty / Disconnected State Cards

private enum ParentStateKind {
    case unpaired
    case ready
    case offline
    case checking
    case notListening
    case unreachable
}

private struct ParentStateCard: View {
    let kind: ParentStateKind
    let name: String
    let palette: BabyThemeColors
    var showPauseAlarm: Bool = false
    let onPair: () -> Void
    var onPauseAlarm: (() -> Void)? = nil

    private var icon: String {
        switch kind {
        case .unpaired: return "qrcode.viewfinder"
        case .ready: return "moon.stars.fill"
        case .offline: return "wifi.slash"
        case .checking: return "antenna.radiowaves.left.and.right"
        case .notListening: return "pause.circle.fill"
        case .unreachable: return "exclamationmark.triangle.fill"
        }
    }

    private var tint: Color {
        switch kind {
        case .unpaired, .ready: return palette.accent
        case .checking, .notListening: return palette.muted
        case .offline, .unreachable: return palette.warn
        }
    }

    private var title: String {
        switch kind {
        case .unpaired: return L10n.tr("unpaired_body")
        case .ready: return L10n.tr("home_listen_to", name)
        case .offline: return L10n.tr("conn_offline_title")
        case .checking: return L10n.tr("bp_checking")
        case .notListening: return L10n.tr("bp_not_listening")
        case .unreachable: return L10n.tr("lost_title")
        }
    }

    private var subtitle: String? {
        switch kind {
        case .unpaired: return nil
        case .ready: return L10n.tr("home_waiting_for", name)
        case .offline: return L10n.tr("bp_offline_hint", name)
        case .checking: return nil
        case .notListening: return L10n.tr("bp_start_listening_hint", name)
        case .unreachable: return L10n.tr("bp_unreachable_hint", name)
        }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon)
                .font(.title3)
                .foregroundStyle(tint)
                .frame(width: 28, height: 28)

            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.fg)
                if let subtitle {
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(palette.muted)
                }
                if kind == .unpaired {
                    Button(L10n.tr("picker_add"), action: onPair)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.accent)
                        .frame(minWidth: 44, minHeight: 44, alignment: .leading)
                        .contentShape(Rectangle())
                }
                if showPauseAlarm, let onPauseAlarm {
                    Button(L10n.tr("st_pause_alarm"), action: onPauseAlarm)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.accent)
                        .frame(minWidth: 44, minHeight: 44, alignment: .leading)
                        .contentShape(Rectangle())
                }
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .background(palette.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(tint.opacity(0.28), lineWidth: 1)
        )
    }
}

// MARK: - Supporting Sheets

private struct BabyPhoneSheet: View {
    @Bindable var model: AppModel
    let palette: BabyThemeColors
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                palette.bg.ignoresSafeArea()
                List {
                    ForEach(model.babyPhones) { phone in
                        Button {
                            model.selectBabyPhone(roomId: phone.roomId)
                            dismiss()
                        } label: {
                            HStack {
                                Circle()
                                    .fill(phone.status == .listening ? palette.ok : palette.muted)
                                    .frame(width: 10, height: 10)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(phone.name)
                                        .foregroundStyle(palette.fg)
                                    Text(model.babyPhoneStatusLabel(phone.status))
                                        .font(.caption)
                                        .foregroundStyle(palette.muted)
                                }
                                Spacer()
                                if model.activeRoomId == phone.roomId {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(palette.ok)
                                }
                            }
                        }
                        .listRowBackground(palette.surface)
                    }

                    Button {
                        dismiss()
                        model.showPairing = true
                    } label: {
                        Label(L10n.tr("picker_add"), systemImage: "plus.circle")
                            .foregroundStyle(palette.accent)
                    }
                    .listRowBackground(palette.surface)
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
    let palette: BabyThemeColors
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                palette.bg.ignoresSafeArea()
                VStack(alignment: .leading, spacing: 16) {
                    Text(model.heardLabel(model.heard))
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(palette.accent)
                    if model.topSounds.isEmpty {
                        Text(L10n.tr("hears_detail_waiting"))
                            .font(.subheadline)
                            .foregroundStyle(palette.muted)
                    } else {
                        VStack(spacing: 12) {
                            ForEach(model.topSounds, id: \.i) { sound in
                                let isCry = sound.i == SoundCategories.cryingSobbing || sound.i == SoundCategories.babyCry
                                let barColor = isCry ? palette.alert : palette.accent
                                VStack(alignment: .leading, spacing: 6) {
                                    HStack {
                                        Text(YamnetLabels.name(for: sound.i) ?? "#\(sound.i)")
                                            .font(.subheadline)
                                            .foregroundStyle(palette.fg)
                                            .lineLimit(1)
                                        Spacer()
                                        Text("\(Int((min(1, max(0, sound.s)) * 100).rounded()))%")
                                            .font(.subheadline.weight(.semibold).monospacedDigit())
                                            .foregroundStyle(palette.fg)
                                    }
                                    GeometryReader { geo in
                                        ZStack(alignment: .leading) {
                                            Capsule()
                                                .fill(palette.surfaceElevated)
                                            Capsule()
                                                .fill(barColor.opacity(0.75))
                                                .frame(width: geo.size.width * CGFloat(min(1, max(0, sound.s))))
                                        }
                                    }
                                    .frame(height: 6)
                                }
                            }
                        }
                    }
                    Text(L10n.tr("hears_detail_note"))
                        .font(.footnote)
                        .foregroundStyle(palette.muted)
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
    let palette: BabyThemeColors
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                palette.bg.ignoresSafeArea()
                if model.nightLog.events.isEmpty {
                    Text(L10n.tr("hears_quiet"))
                        .foregroundStyle(palette.muted)
                } else {
                    List(model.nightLog.events.reversed()) { event in
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(model.nightEventLabel(event.kind))
                                    .foregroundStyle(palette.fg)
                                if let note = event.note, !note.isEmpty {
                                    Text(note)
                                        .font(.caption)
                                        .foregroundStyle(palette.muted)
                                }
                            }
                            Spacer()
                            Text(Date(timeIntervalSince1970: Double(event.atMs) / 1_000), style: .time)
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(palette.muted)
                        }
                        .listRowBackground(palette.surface)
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
