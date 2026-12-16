import BabyMonitorShared
import PlainOssUI
import SwiftUI

struct ParentSessionView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let engine: ParentEngine
    let app: AppState
    let nowMs: Int64
    let onSettings: () -> Void
    let onPairAgain: () -> Void

    @StateObject private var uiObs = FlowObserver<ParentUi?>(initial: nil)
    @State private var showTonight = false
    @State private var showHears = false
    @State private var showLight = false
    @State private var fullVideo = false
    @State private var showStopConfirm = false

    var body: some View {
        let ui = uiObs.value
        let babyName = L10n.babyDisplayName(engine.pairing.babyName)

        ZStack {
            if let ui {
                if ui.watching && fullVideo {
                    fullScreenVideoView(ui: ui, babyName: babyName)
                } else {
                    ParentSessionBody(
                        ui: ui,
                        babyName: babyName,
                        phoneName: engine.pairing.babyPhoneName,
                        nowMs: nowMs,
                        showHears: app.settings.showHears,
                        animateHero: true,
                        onToggleNight: toggleNight,
                        onSettings: onSettings,
                        onStop: { showStopConfirm = true },
                        onStopImmediate: { controller.stopSession() },
                        onPairAgain: onPairAgain,
                        onSnooze: { engine.snooze(minutes: $0) },
                        onAcknowledgeAlert: { engine.acknowledgeAlert() },
                        onSetMode: { engine.setMode(mode: $0) },
                        onSetListenVolume: { engine.setListenVolume(volume: $0) },
                        onSetSoundMuted: { engine.setSoundMuted(muted: $0) },
                        onSetWatching: { on, pinned in engine.setWatching(on: on, pinned: pinned) },
                        onSetVideoSound: { engine.setVideoSound(on: $0) },
                        onFlipCamera: { engine.flipCamera() },
                        onSetTalking: { engine.setTalking(on: $0) },
                        onOpenLight: { showLight = true },
                        onOpenTonight: { showTonight = true },
                        onOpenHears: { showHears = true },
                        onOpenFullscreen: { fullVideo = true }
                    ) { onZoomChange, resetToken, targetZoom in
                        if ui.videoHandle != nil {
                            TrackVideoView(
                                handle: ui.videoHandle,
                                allowsZoom: true,
                                fillMode: .scaleAspectFit,
                                onZoomChange: onZoomChange,
                                resetZoomToken: resetToken,
                                targetZoom: targetZoom
                            )
                        } else {
                            Color.black
                        }
                    }
                }
            } else {
                BmScreen(alignment: .center) {
                    Spacer()
                    ProgressView().tint(c.accent)
                    Spacer()
                }
            }
        }
        .alert(L10n.string("stop_confirm_title"), isPresented: $showStopConfirm) {
            Button(L10n.string("stop_confirm_yes"), role: .destructive) {
                controller.stopSession()
            }
            Button(L10n.string("stop_confirm_no"), role: .cancel) {}
        } message: {
            Text(L10n.string("stop_confirm_text_parent"))
        }
        .sheet(isPresented: $showTonight) {
            TonightSheet(events: uiObs.value?.events ?? [], onClose: { showTonight = false })
                .presentationDragIndicator(.visible)
        }
        .sheet(isPresented: $showHears) {
            HearsSheet(
                top: uiObs.value?.top ?? [],
                onClose: { showHears = false }
            )
            .onAppear { engine.setHearsDetailShown(shown: true) }
            .onDisappear { engine.setHearsDetailShown(shown: false) }
            .presentationDetents([.medium])
            .presentationDragIndicator(.visible)
        }
        .sheet(isPresented: $showLight) {
            if let ui = uiObs.value {
                LightSheet(
                    level: ui.light.level,
                    torchOn: ui.light.torch,
                    hasTorch: ui.hasTorch,
                    onSetLight: { l, t in engine.setLight(light: NightLight(level: l, torch: t)) },
                    onClose: { showLight = false }
                )
                .presentationDetents([.medium])
                .presentationDragIndicator(.visible)
            }
        }
        .onAppear {
            engine.setScreenShown(shown: true)
            engine.setHearsShown(shown: app.settings.showHears)
            uiObs.bind {
                for await val in engine.ui {
                    await MainActor.run { uiObs.value = val }
                }
            }
        }
        .onDisappear {
            engine.setScreenShown(shown: false)
            engine.setHearsShown(shown: false)
        }
        .onChange(of: app.settings.showHears) { _, shown in
            engine.setHearsShown(shown: shown)
        }
    }

    private func toggleNight() {
        let nextNight = !c.night
        let morning = FormatKt.nextNightSwitch(epochMs: nowMs)
        controller.updateSettings {
            $0.doCopy(
                alertMode: $0.alertMode,
                listenMode: $0.listenMode,
                alertStyle: $0.alertStyle,
                videoAutoStopMinutes: $0.videoAutoStopMinutes,
                nightMode: $0.nightMode,
                glowLevel: $0.glowLevel,
                frontCamera: $0.frontCamera,
                listenVolume: $0.listenVolume,
                nightOverride: nextNight,
                nightOverrideUntil: morning,
                showHears: $0.showHears
            )
        }
    }

    @ViewBuilder
    private func fullScreenVideoView(ui: ParentUi, babyName: String) -> some View {
        ParentFullScreenVideoView(
            ui: ui,
            babyName: babyName,
            nowMs: nowMs,
            onExitFull: { fullVideo = false },
            onCloseVideo: {
                fullVideo = false
                engine.setWatching(on: false, pinned: false)
            },
            onRetryVideo: {
                engine.setWatching(on: false, pinned: false)
                engine.setWatching(on: true, pinned: ui.videoPinned)
            },
            onSetVideoSound: { engine.setVideoSound(on: $0) },
            onFlipCamera: { engine.flipCamera() },
            onPinVideo: { engine.setWatching(on: true, pinned: true) },
            onOpenLight: { showLight = true },
            onOpenHears: { showHears = true }
        ) { onZoomChange, resetToken, targetZoom in
            if ui.videoHandle != nil {
                TrackVideoView(
                    handle: ui.videoHandle,
                    allowsZoom: true,
                    fillMode: .scaleAspectFit,
                    onZoomChange: onZoomChange,
                    resetZoomToken: resetToken,
                    targetZoom: targetZoom
                )
            } else {
                Color.black
            }
        }
    }
}

struct ParentSessionBody<VideoContent: View>: View {
    @Environment(\.bmColors) private var c
    @Environment(\.windowWidthClass) private var widthClass

    let ui: ParentUi
    let babyName: String
    let phoneName: String
    let nowMs: Int64
    let showHears: Bool
    var animateHero: Bool = true
    let onToggleNight: () -> Void
    let onSettings: () -> Void
    let onStop: () -> Void
    let onStopImmediate: () -> Void
    let onPairAgain: () -> Void
    let onSnooze: (Int32) -> Void
    let onAcknowledgeAlert: () -> Void
    let onSetMode: (ListenMode) -> Void
    let onSetListenVolume: (Float) -> Void
    let onSetSoundMuted: (Bool) -> Void
    let onSetWatching: (Bool, Bool) -> Void
    let onSetVideoSound: (Bool) -> Void
    let onFlipCamera: () -> Void
    let onSetTalking: (Bool) -> Void
    let onOpenLight: () -> Void
    let onOpenTonight: () -> Void
    let onOpenHears: () -> Void
    let onOpenFullscreen: () -> Void
    @ViewBuilder let videoContent: (@escaping (CGFloat) -> Void, Int, CGFloat) -> VideoContent

    @State private var videoZoom: CGFloat = 1
    @State private var resetZoomToken = 0
    @State private var targetZoom: CGFloat = 1

    var body: some View {
        let alerting = ui.alert != nil
        BmScreen(topGlow: alerting ? c.alert : nil) {
            topBar(ui: ui, babyName: babyName)

            if ui.watching {
                embeddedVideoCard(ui: ui)
            } else {
                Spacer(minLength: 4)
                heroArea(ui: ui, babyName: babyName)
                Spacer(minLength: 4)
            }

            if alerting {
                alertActionsRow(ui: ui)
            } else {
                modeToggle(ui: ui)
                volumeRow(ui: ui)
            }

            controlsRow(ui: ui)

            if alerting {
                Button(L10n.string("stop_monitoring"), action: onStop)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .contentShape(Rectangle())
            } else {
                tonightBar(ui: ui)
            }
        }
    }

    @ViewBuilder
    private func topBar(ui: ParentUi, babyName: String) -> some View {
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(babyName).font(.headline.weight(.bold)).lineLimit(1)
                Text(phoneName).font(.caption).foregroundStyle(c.muted).lineLimit(1)
            }
            Spacer()
            BmRoundIconButton(
                systemName: c.night ? "moon.fill" : "moon",
                label: L10n.string("night_colours"),
                active: c.night,
                action: onToggleNight
            )
            BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings"), action: onSettings)
            Button(action: onStop) {
                HStack(spacing: 6) {
                    Image(systemName: "stop.fill").font(.caption)
                    Text(L10n.string("stop")).font(.subheadline.weight(.semibold))
                }
                .foregroundStyle(c.alert)
                .padding(.horizontal, 14)
                .frame(height: 44)
                .plainGlassPill(interactive: true, fallbackFill: c.surface)
            }
            .buttonStyle(.plain)
        }
    }

    @ViewBuilder
    private func heroArea(ui: ParentUi, babyName: String) -> some View {
        let conn = onEnum(of: ui.conn)
        VStack(spacing: 10) {
            if case .monitoring = conn {
                BabyIllustration(state: ui.state, level: ui.level, animate: animateHero)
                    .frame(width: 210, height: 210)
                Text(heroHeadline(ui: ui, babyName: babyName))
                    .font(.largeTitle.weight(.bold))
                    .multilineTextAlignment(.center)
                HStack(spacing: 6) {
                    BreathingDot(color: c.ok, size: 8)
                    Text(L10n.string("conn_live"))
                        .font(.subheadline.weight(.semibold))
                    if ui.state == .quiet {
                        Text("· " + L10n.format("for_duration", BmFormat.duration(max(0, nowMs - ui.stateSince))))
                            .font(.subheadline)
                            .monospacedDigit()
                            .foregroundStyle(c.muted)
                    } else if ui.hearing && ui.soundMuted(now: nowMs) {
                        Text("· " + L10n.string("hero_sound_off"))
                            .font(.subheadline)
                            .foregroundStyle(c.muted)
                    } else if ui.hearing {
                        Text("· " + L10n.string("hearing_now"))
                            .font(.subheadline)
                            .foregroundStyle(c.muted)
                    }
                }
                if ui.battery >= 0 {
                    HStack(spacing: 6) {
                        Text(L10n.format("nursery_battery_short", ui.battery))
                            .monospacedDigit()
                        if ui.charging {
                            Image(systemName: "bolt.fill")
                                .font(.caption2)
                                .foregroundStyle(ui.lowBattery ? c.alert : c.accent)
                        }
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(ui.lowBattery ? c.alert : c.muted)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .plainGlassPill(fallbackFill: c.surface)
                }
                if let heard = ui.hears, showHears {
                    Button(action: onOpenHears) {
                        HStack(spacing: 6) {
                            Image(systemName: "waveform")
                                .font(.caption)
                            Text(L10n.format("hears_now", L10n.hearsCategory(heard)))
                            Image(systemName: "chevron.forward")
                                .font(.caption2.weight(.semibold))
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(c.accent)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 44)
                        .plainGlassPill(interactive: true, fallbackFill: c.surface)
                    }
                    .buttonStyle(.plain)
                }
            } else {
                connectionStateHero(ui: ui)
            }
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func connectionStateHero(ui: ParentUi) -> some View {
        switch onEnum(of: ui.conn) {
        case .checking:
            ConnIllustration(look: .checking, tint: c.accent).frame(height: 150)
            Text(L10n.string("st_checking_title")).font(.title2.weight(.bold))
            Text(L10n.string("st_checking_body")).font(.subheadline).foregroundStyle(c.muted)
        case .gap:
            ConnIllustration(look: .checking, tint: c.warn).frame(height: 150)
            Text(L10n.string("strip_checking")).font(.title2.weight(.bold))
        case .dropped(let d):
            ConnIllustration(look: .dropped, tint: c.warn).frame(height: 150)
            Text(L10n.string("st_dropped_title")).font(.title2.weight(.bold))
            let remSec = Int(max(0, (d.alarmAt - nowMs) / 1000))
            Text(L10n.format("st_dropped_body", remSec))
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(c.warn)
        case .lost(let l):
            ConnIllustration(look: .lost, tint: c.alert).frame(height: 150)
            Text(L10n.string("lost_title")).font(.title2.weight(.bold)).foregroundStyle(c.alert)
            Text(L10n.format("st_lost_body", BmFormat.since(l.since, now: nowMs)))
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(c.muted)
            BmSecondaryButton(title: L10n.string("st_pause_alarm")) { onSnooze(5) }
        case .stopped(let s):
            ConnIllustration(look: .asleep, tint: c.muted).frame(height: 150)
            Text(L10n.string("st_stopped_title")).font(.title2.weight(.bold))
            let sameDay = BmFormat.isSameDay(s.at, now: nowMs)
            let whenText = sameDay ? BmFormat.timeOfDay(s.at) : BmFormat.since(s.at, now: nowMs)
            Text(L10n.format(sameDay ? "st_stopped_body" : "st_stopped_body_on", whenText))
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(c.muted)
            BmPrimaryButton(title: L10n.string("st_stop_here"), action: onStopImmediate)
        case .thisPhoneOffline:
            ConnIllustration(look: .offline, tint: c.warn).frame(height: 150)
            Text(L10n.string("conn_offline_title")).font(.title2.weight(.bold))
            Text(L10n.string("conn_offline_body")).font(.subheadline).foregroundStyle(c.muted)
        case .unpaired:
            ConnIllustration(look: .lost, tint: c.alert).frame(height: 150)
            Text(L10n.string("st_not_monitoring")).font(.title2.weight(.bold))
            Text(L10n.string(ui.securityProblem ? "security_problem" : "unpaired_body"))
                .font(.subheadline).foregroundStyle(c.muted).multilineTextAlignment(.center)
            BmPrimaryButton(title: L10n.string("pair_again"), action: onPairAgain)
        case .monitoring:
            EmptyView()
        }
    }

    @ViewBuilder
    private func embeddedVideoCard(ui: ParentUi) -> some View {
        let cardHeight: CGFloat = widthClass == .compact ? 330 : 440
        let scrim = Color.black.opacity(0.76)
        let audible = ui.hearing && !ui.soundMuted(now: nowMs)
        let state: SessionState = ui.alert != nil ? .alert : ui.state

        ZStack {
            if ui.videoActive {
                videoContent({ videoZoom = $0 }, resetZoomToken, targetZoom)
                if c.night {
                    Color(hex: 0xFF3A00, alpha: 0.4).allowsHitTesting(false)
                }
            } else {
                Color.black
                videoLoadingOrTimeout(ui: ui)
            }

            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        HStack(spacing: 6) {
                            Circle().fill(Color(hex: 0xFF4D4D)).frame(width: 8, height: 8)
                            Text(L10n.string("video_live")).font(.caption.weight(.semibold))
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(scrim, in: Capsule())

                        Spacer()

                        videoHudIcon(
                            systemName: audible ? "speaker.wave.2.fill" : "speaker.slash.fill",
                            label: L10n.string(audible ? "sound_mute" : "sound_unmute"),
                            tint: audible ? .white : .white.opacity(0.75)
                        ) {
                            onSetVideoSound(!audible)
                        }
                        if ui.canFlip {
                            videoHudIcon(
                                systemName: "arrow.triangle.2.circlepath.camera",
                                label: L10n.string("video_flip"),
                                action: onFlipCamera
                            )
                        }
                        videoHudIcon(
                            systemName: "arrow.up.left.and.arrow.down.right",
                            label: L10n.string("video_full"),
                            action: onOpenFullscreen
                        )
                        videoHudIcon(
                            systemName: "xmark",
                            label: L10n.string("video_close")
                        ) {
                            onSetWatching(false, false)
                        }
                    }

                    if !ui.videoPinned && ui.videoEndsAt > 0 {
                        let left = max(1, Int((ui.videoEndsAt - nowMs + 59_999) / 60_000))
                        Button {
                            onSetWatching(true, true)
                        } label: {
                            Text(L10n.format("video_auto_off", left) + " · " + L10n.string("video_pin"))
                                .font(.caption.weight(.semibold))
                                .monospacedDigit()
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(scrim, in: Capsule())
                                .frame(minHeight: 44, alignment: .topLeading)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(10)

                Spacer()

                ZStack(alignment: .bottom) {
                    LinearGradient(
                        colors: [.clear, Color.black.opacity(0.82)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: 92)
                    .allowsHitTesting(false)

                    HStack(alignment: .bottom) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(stateTitle(state: state, mode: ui.alert?.mode ?? ui.alertMode))
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(.white)
                            if let heard = ui.hears {
                                Button(action: onOpenHears) {
                                    Text(L10n.format("hears_now", L10n.hearsCategory(heard)) + " ›")
                                        .font(.caption)
                                        .foregroundStyle(Color(hex: 0xE6E8F2))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        Spacer()
                        if ui.videoActive {
                            let zoomed = videoZoom > 1.05
                            Button {
                                targetZoom = zoomed ? 1 : 2
                                resetZoomToken += 1
                            } label: {
                                Text(L10n.string(zoomed ? "video_zoom_reset" : "video_zoom_1x"))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.white)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(Color.black.opacity(0.80), in: Capsule())
                                    .frame(minWidth: 44, minHeight: 44)
                            }
                            .buttonStyle(.plain)
                        }
                        Spacer()
                        videoHudIcon(
                            systemName: ui.light.on ? "lightbulb.fill" : "lightbulb",
                            label: L10n.string("light_title"),
                            tint: ui.light.on ? c.accentInk : .white,
                            fill: ui.light.on ? c.accent : scrim,
                            action: onOpenLight
                        )
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 8)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: cardHeight)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    @ViewBuilder
    private func videoLoadingOrTimeout(ui: ParentUi) -> some View {
        let waitMs = ui.videoRequestedAt > 0 ? max(0, nowMs - ui.videoRequestedAt) : 0
        let noCamera = waitMs > 8_000 && ui.call == .live
        let timedOut = waitMs > 12_000 && ui.call != .live
        VStack(spacing: 10) {
            if noCamera || timedOut {
                Image(systemName: "video.slash.fill")
                    .font(.title2)
                    .foregroundStyle(Color(hex: 0xB9BCD0))
                Text(L10n.string(noCamera ? "video_no_camera" : "video_timeout"))
                    .font(.subheadline)
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                Button(L10n.string("pair_retry")) {
                    onSetWatching(false, false)
                    onSetWatching(true, ui.videoPinned)
                }
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(c.accent)
                .frame(minHeight: 44)
            } else {
                ProgressView().tint(c.accent)
                Text(L10n.string("video_starting"))
                    .font(.subheadline)
                    .foregroundStyle(.white)
            }
        }
        .padding(24)
    }

    private func videoHudIcon(
        systemName: String,
        label: String,
        tint: Color = .white,
        fill: Color = Color.black.opacity(0.76),
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(tint)
                .frame(width: 44, height: 44)
                .background(fill, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }

    @ViewBuilder
    private func modeToggle(ui: ParentUi) -> some View {
        let isAlerts = ui.mode == .alertsOnly
        HStack(spacing: 4) {
            modePill(
                title: L10n.format("mode_alerts", L10n.alertModeLabel(ui.alertMode)),
                selected: isAlerts
            ) {
                onSetMode(.alertsOnly)
            }
            modePill(
                title: L10n.string("mode_live"),
                selected: !isAlerts
            ) {
                onSetMode(.live)
            }
        }
        .padding(4)
        .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)
    }

    private func modePill(title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(selected ? c.fg : c.muted)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(selected ? c.surface2 : Color.clear, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func volumeRow(ui: ParentUi) -> some View {
        HStack(spacing: 12) {
            BmRoundIconButton(
                systemName: ui.soundMuted(now: nowMs) ? "speaker.slash.fill" : "speaker.wave.2.fill",
                label: L10n.string("sound_mute"),
                active: ui.soundMuted(now: nowMs)
            ) {
                onSetSoundMuted(!ui.soundMuted(now: nowMs))
            }
            Text(L10n.string("listen_volume")).font(.subheadline).foregroundStyle(c.muted)
            Slider(
                value: Binding(
                    get: { ui.listenVolume },
                    set: { onSetListenVolume($0) }
                ),
                in: 0...1
            )
            .tint(c.accent)
        }
    }

    private func controlsRow(ui: ParentUi) -> some View {
        HStack(spacing: 10) {
            BmActionTile(
                systemName: ui.watching ? "video.fill" : "video",
                title: L10n.string("act_watch"),
                active: ui.watching
            ) {
                onSetWatching(!ui.watching, false)
            }
            BmHoldTile(
                systemName: "mic.fill",
                title: L10n.string("act_talk"),
                subtitle: L10n.string("light_hold"),
                holding: ui.talking
            ) { talking in
                onSetTalking(talking)
            }
            BmActionTile(
                systemName: "lightbulb.fill",
                title: L10n.string("act_glow"),
                subtitle: ui.light.on ? L10n.string("light_soft") : nil,
                active: ui.light.on,
                action: onOpenLight
            )
        }
    }

    @ViewBuilder
    private func alertActionsRow(ui: ParentUi) -> some View {
        HStack(spacing: 10) {
            BmActionTile(
                systemName: "bell.slash.fill",
                title: L10n.string("alert_snooze"),
                subtitle: L10n.string("alert_snooze_sub")
            ) {
                onSnooze(5)
            }
            BmActionTile(
                systemName: "figure.walk",
                title: L10n.string("alert_going"),
                subtitle: L10n.string("alert_going_sub"),
                active: true,
                tint: c.alert,
                action: onAcknowledgeAlert
            )
        }
    }

    private func tonightBar(ui: ParentUi) -> some View {
        Button(action: onOpenTonight) {
            HStack {
                Text(L10n.string("tonight")).font(.subheadline.weight(.semibold))
                if let latest = ui.events.last {
                    Text(BmFormat.timeOfDay(latest.at) + " " + L10n.nightEventTitle(latest))
                        .font(.subheadline)
                        .monospacedDigit()
                        .foregroundStyle(c.muted)
                        .lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(c.muted)
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: c.surface)
        }
        .buttonStyle(.plain)
    }

    private func stateTitle(state: SessionState, mode: AlertMode) -> String {
        switch state {
        case .quiet: return L10n.string("state_quiet")
        case .stirring: return L10n.string("state_stirring")
        case .alert:
            switch mode {
            case .crying: return L10n.string("state_crying")
            case .babySounds: return L10n.string("state_baby")
            case .anySound: return L10n.string("state_sound")
            }
        }
    }

    private func heroHeadline(ui: ParentUi, babyName: String) -> String {
        if let alert = ui.alert {
            switch alert.mode {
            case .crying: return L10n.format("alert_crying", babyName)
            case .babySounds: return L10n.format("alert_baby", babyName)
            case .anySound: return L10n.string("alert_sound")
            }
        }
        return stateTitle(state: ui.state, mode: ui.alertMode)
    }
}

private struct ParentFullScreenVideoView<VideoContent: View>: View {
    @Environment(\.bmColors) private var c
    let ui: ParentUi
    let babyName: String
    let nowMs: Int64
    let onExitFull: () -> Void
    let onCloseVideo: () -> Void
    let onRetryVideo: () -> Void
    let onSetVideoSound: (Bool) -> Void
    let onFlipCamera: () -> Void
    let onPinVideo: () -> Void
    let onOpenLight: () -> Void
    let onOpenHears: () -> Void
    @ViewBuilder let videoContent: (@escaping (CGFloat) -> Void, Int, CGFloat) -> VideoContent

    @State private var videoZoom: CGFloat = 1
    @State private var resetZoomToken = 0
    @State private var targetZoom: CGFloat = 1

    var body: some View {
        let scrim = Color.black.opacity(0.76)
        let audible = ui.hearing && !ui.soundMuted(now: nowMs)
        ZStack {
            Color.black.ignoresSafeArea()
            if ui.videoActive {
                videoContent({ videoZoom = $0 }, resetZoomToken, targetZoom)
                    .ignoresSafeArea()
            } else {
                VStack(spacing: 10) {
                    ProgressView().tint(c.accent)
                    Text(L10n.string("video_starting")).foregroundStyle(Color.white)
                }
            }
            VStack {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        HStack(spacing: 6) {
                            Circle().fill(Color(hex: 0xFF4D4D)).frame(width: 8, height: 8)
                            Text(L10n.string("video_live")).font(.caption.weight(.semibold))
                            Text("· " + babyName).font(.caption)
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(scrim, in: Capsule())

                        Spacer()

                        Button { onSetVideoSound(!audible) } label: {
                            Image(systemName: audible ? "speaker.wave.2.fill" : "speaker.slash.fill")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(width: 44, height: 44)
                                .background(scrim, in: Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(L10n.string(audible ? "sound_mute" : "sound_unmute"))

                        if ui.canFlip {
                            Button(action: onFlipCamera) {
                                Image(systemName: "arrow.triangle.2.circlepath.camera")
                                    .font(.system(size: 16, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .frame(width: 44, height: 44)
                                    .background(scrim, in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(L10n.string("video_flip"))
                        }

                        Button(action: onExitFull) {
                            Image(systemName: "arrow.down.right.and.arrow.up.left")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(width: 44, height: 44)
                                .background(scrim, in: Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(L10n.string("video_exit_full"))

                        Button(action: onCloseVideo) {
                            Image(systemName: "xmark")
                                .font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(width: 44, height: 44)
                                .background(scrim, in: Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(L10n.string("video_close"))
                    }

                    if !ui.videoPinned && ui.videoEndsAt > 0 {
                        let left = max(1, Int((ui.videoEndsAt - nowMs + 59_999) / 60_000))
                        Button(action: onPinVideo) {
                            Text(L10n.format("video_auto_off", left) + " · " + L10n.string("video_pin"))
                                .font(.caption.weight(.semibold))
                                .monospacedDigit()
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(scrim, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding()

                Spacer()

                HStack {
                    if let heard = ui.hears {
                        Button(action: onOpenHears) {
                            Text(L10n.format("hears_now", L10n.hearsCategory(heard)) + " ›")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(Color.black.opacity(0.80), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer()
                    if ui.videoActive {
                        let zoomed = videoZoom > 1.05
                        Button {
                            targetZoom = zoomed ? 1 : 2
                            resetZoomToken += 1
                        } label: {
                            Text(L10n.string(zoomed ? "video_zoom_reset" : "video_zoom_1x"))
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(Color.black.opacity(0.80), in: Capsule())
                                .frame(minWidth: 44, minHeight: 44)
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer()
                    Button(action: onOpenLight) {
                        Image(systemName: ui.light.on ? "lightbulb.fill" : "lightbulb")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(ui.light.on ? c.accentInk : .white)
                            .frame(width: 44, height: 44)
                            .background(ui.light.on ? c.accent : scrim, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L10n.string("light_title"))
                }
                .padding(.horizontal)
                .padding(.bottom, 12)
            }
        }
    }
}

struct TonightSheet: View {
    @Environment(\.bmColors) private var c
    let events: [NightEvent]
    let onClose: () -> Void

    var body: some View {
        BmScreen(scroll: false) {
            HStack {
                Text(L10n.string("tonight")).font(.title3.weight(.bold))
                Spacer()
                BmRoundIconButton(systemName: "xmark", label: L10n.string("done"), action: onClose)
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    ForEach(Array(events.reversed().enumerated()), id: \.offset) { _, event in
                        HStack(alignment: .top, spacing: 12) {
                            Text(BmFormat.timeOfDay(event.at))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(c.muted)
                                .frame(width: 48, alignment: .leading)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(L10n.nightEventTitle(event)).font(.subheadline.weight(.medium))
                            }
                            Spacer()
                        }
                        .padding(12)
                        .plainGlassSurface(cornerRadius: 14, fallbackFill: c.surface)
                    }
                }
            }
        }
    }
}

struct HearsSheet: View {
    @Environment(\.bmColors) private var c
    let top: [HeardSound]
    let onClose: () -> Void

    var body: some View {
        BmScreen {
            HStack {
                Text(L10n.string("hears_detail_title")).font(.title3.weight(.bold))
                Spacer()
                BmRoundIconButton(systemName: "xmark", label: L10n.string("done"), action: onClose)
            }
            if top.isEmpty {
                Text(L10n.string("hears_detail_waiting")).foregroundStyle(c.muted)
            } else {
                ForEach(top, id: \.i) { sound in
                    let idx = Int(sound.i)
                    let names = YamnetLabels.shared.NAMES
                    let name = (0..<names.count).contains(idx) ? names[idx] : "#\(idx)"
                    let pct = Int((sound.s * 100).rounded())
                    HStack {
                        Text(name).font(.subheadline.weight(.medium))
                        Spacer()
                        Text(L10n.format("percent", pct))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(c.muted)
                    }
                    .padding(.vertical, 6)
                }
            }
            Text(L10n.string("hears_detail_note")).font(.caption).foregroundStyle(c.muted)
            Spacer()
        }
    }
}
