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

    var body: some View {
        let ui = uiObs.value
        let babyName = L10n.babyDisplayName(engine.pairing.babyName)

        ZStack {
            if let ui {
                if ui.watching && fullVideo {
                    fullScreenVideoView(ui: ui, babyName: babyName)
                } else {
                    monitoringBody(ui: ui, babyName: babyName)
                }
            } else {
                BmScreen(alignment: .center) {
                    Spacer()
                    ProgressView().tint(c.accent)
                    Spacer()
                }
            }
        }
        .sheet(isPresented: $showTonight) {
            TonightSheet(events: uiObs.value?.events ?? [], onClose: { showTonight = false })
        }
        .sheet(isPresented: $showHears) {
            HearsSheet(
                top: uiObs.value?.top ?? [],
                onClose: { showHears = false }
            )
            .onAppear { engine.setHearsDetailShown(shown: true) }
            .onDisappear { engine.setHearsDetailShown(shown: false) }
            .presentationDetents([.medium])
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

    @ViewBuilder
    private func monitoringBody(ui: ParentUi, babyName: String) -> some View {
        let alerting = ui.alert != nil
        ZStack {
            if alerting {
                LinearGradient(
                    colors: [c.alert.opacity(0.32), c.bg, c.bg],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            }

            BmScreen {
                topBar(ui: ui, babyName: babyName)

                if ui.watching {
                    embeddedVideoCard(ui: ui)
                } else {
                    heroArea(ui: ui, babyName: babyName)
                }

                Spacer(minLength: 4)

                if alerting {
                    alertActionsRow(ui: ui)
                } else {
                    modeToggle(ui: ui)
                    volumeRow(ui: ui)
                }

                controlsRow(ui: ui)

                if alerting {
                    Button(L10n.string("stop_monitoring")) {
                        controller.stopSession()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.muted)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
                } else {
                    tonightBar(ui: ui)
                }
            }
        }
    }

    @ViewBuilder
    private func topBar(ui: ParentUi, babyName: String) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(babyName).font(.headline.weight(.bold))
                Text(engine.pairing.babyPhoneName).font(.caption).foregroundStyle(c.muted)
            }
            Spacer()
            BmRoundIconButton(
                systemName: c.night ? "moon.fill" : "moon",
                label: L10n.string("night_colours"),
                active: c.night
            ) {
                let nextNight = !c.night
                let morning = FormatKt.nextNightSwitch(epochMs: nowMs)
                controller.updateSettings {
                    $0.doCopy(alertMode: $0.alertMode, listenMode: $0.listenMode, alertStyle: $0.alertStyle, videoAutoStopMinutes: $0.videoAutoStopMinutes, nightMode: $0.nightMode, glowLevel: $0.glowLevel, frontCamera: $0.frontCamera, listenVolume: $0.listenVolume, nightOverride: nextNight, nightOverrideUntil: morning, showHears: $0.showHears)
                }
            }
            BmRoundIconButton(systemName: "gearshape.fill", label: L10n.string("settings"), action: onSettings)
            Button {
                controller.stopSession()
            } label: {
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
        VStack(spacing: 12) {
            if case .monitoring = conn {
                BabyIllustration(state: ui.state, level: ui.level)
                    .frame(width: 210, height: 210)
                Text(heroHeadline(ui: ui, babyName: babyName))
                    .font(.largeTitle.weight(.bold))
                    .multilineTextAlignment(.center)
                HStack(spacing: 6) {
                    BreathingDot(color: c.ok, size: 8)
                    Text(L10n.string("conn_live"))
                        .font(.subheadline.weight(.semibold))
                    Text("· " + L10n.format("for_duration", BmFormat.duration(max(0, nowMs - ui.stateSince))))
                        .font(.subheadline)
                        .foregroundStyle(c.muted)
                }
                if ui.battery >= 0 {
                    Text(L10n.format(ui.charging ? "nursery_battery_charging" : "nursery_battery_short", ui.battery))
                        .font(.caption.weight(.medium))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .plainGlassPill(fallbackFill: c.surface)
                }
                if let heard = ui.hears, ui.hearing, app.settings.showHears {
                    Button {
                        showHears = true
                    } label: {
                        Text(L10n.format("hears_now", L10n.hearsCategory(heard)))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(c.accent)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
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
            Text(L10n.format("st_dropped_body", remSec)).font(.subheadline).foregroundStyle(c.warn)
        case .lost(let l):
            ConnIllustration(look: .lost, tint: c.alert).frame(height: 150)
            Text(L10n.string("lost_title")).font(.title2.weight(.bold)).foregroundStyle(c.alert)
            Text(L10n.format("st_lost_body", BmFormat.since(l.since, now: nowMs))).font(.subheadline).foregroundStyle(c.muted)
            BmSecondaryButton(title: L10n.string("st_pause_alarm")) { engine.snooze(minutes: 5) }
        case .stopped(let s):
            ConnIllustration(look: .asleep, tint: c.muted).frame(height: 150)
            Text(L10n.string("st_stopped_title")).font(.title2.weight(.bold))
            Text(L10n.format("st_stopped_body", BmFormat.since(s.at, now: nowMs))).font(.subheadline).foregroundStyle(c.muted)
            BmPrimaryButton(title: L10n.string("st_stop_here")) { controller.stopSession() }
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
        ZStack(alignment: .topTrailing) {
            if ui.videoHandle != nil {
                TrackVideoView(handle: ui.videoHandle, allowsZoom: true, fillMode: .scaleAspectFit)
            } else {
                ZStack {
                    c.surface
                    VStack(spacing: 8) {
                        ProgressView().tint(c.accent)
                        Text(L10n.string("video_starting")).font(.subheadline).foregroundStyle(c.muted)
                    }
                }
            }
            HStack(spacing: 8) {
                BmRoundIconButton(systemName: "arrow.up.left.and.arrow.down.right", label: L10n.string("video_full")) {
                    fullVideo = true
                }
                BmRoundIconButton(systemName: "xmark", label: L10n.string("video_close")) {
                    engine.setWatching(on: false, pinned: false)
                }
            }
            .padding(10)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 280)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    @ViewBuilder
    private func fullScreenVideoView(ui: ParentUi, babyName: String) -> some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if ui.videoHandle != nil {
                TrackVideoView(handle: ui.videoHandle, allowsZoom: true, fillMode: .scaleAspectFit)
                    .ignoresSafeArea()
            } else {
                VStack(spacing: 10) {
                    ProgressView().tint(c.accent)
                    Text(L10n.string("video_starting")).foregroundStyle(Color.white.opacity(0.75))
                }
            }
            VStack {
                HStack {
                    HStack(spacing: 6) {
                        Circle().fill(Color.red).frame(width: 8, height: 8)
                        Text(L10n.string("video_live")).font(.caption.bold())
                        Text("· " + babyName).font(.caption)
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .plainGlassPill(fallbackFill: Color.black.opacity(0.6))
                    Spacer()
                    BmRoundIconButton(systemName: "arrow.down.right.and.arrow.up.left", label: L10n.string("video_exit_full")) {
                        fullVideo = false
                    }
                    BmRoundIconButton(systemName: "xmark", label: L10n.string("video_close")) {
                        fullVideo = false
                        engine.setWatching(on: false, pinned: false)
                    }
                }
                .padding()
                Spacer()
                Text(L10n.string("video_zoom_hint"))
                    .font(.caption)
                    .foregroundStyle(Color.white.opacity(0.65))
                    .padding(.bottom, 16)
            }
        }
    }

    @ViewBuilder
    private func modeToggle(ui: ParentUi) -> some View {
        let isAlerts = ui.mode == .alertsOnly
        HStack(spacing: 4) {
            modePill(
                title: L10n.format("mode_alerts", L10n.alertModeLabel(ui.alertMode)),
                selected: isAlerts
            ) {
                engine.setMode(mode: .alertsOnly)
            }
            modePill(
                title: L10n.string("mode_live"),
                selected: !isAlerts
            ) {
                engine.setMode(mode: .live)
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
                .frame(maxWidth: .infinity, minHeight: 42)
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
                engine.setSoundMuted(muted: !ui.soundMuted(now: nowMs))
            }
            Text(L10n.string("listen_volume")).font(.subheadline).foregroundStyle(c.muted)
            Slider(
                value: Binding(
                    get: { ui.listenVolume },
                    set: { engine.setListenVolume(volume: $0) }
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
                engine.setWatching(on: !ui.watching, pinned: false)
            }
            BmHoldTile(
                systemName: "mic.fill",
                title: L10n.string("act_talk"),
                subtitle: L10n.string("light_hold"),
                holding: ui.talking
            ) { talking in
                engine.setTalking(on: talking)
            }
            BmActionTile(
                systemName: "lightbulb.fill",
                title: L10n.string("act_glow"),
                subtitle: ui.light.on ? L10n.string("light_soft") : nil,
                active: ui.light.on
            ) {
                showLight = true
            }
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
                engine.snooze(minutes: 5)
            }
            BmActionTile(
                systemName: "figure.walk",
                title: L10n.string("alert_going"),
                subtitle: L10n.string("alert_going_sub"),
                active: true,
                tint: c.alert
            ) {
                engine.acknowledgeAlert()
            }
        }
    }

    private func tonightBar(ui: ParentUi) -> some View {
        Button {
            showTonight = true
        } label: {
            HStack {
                Text(L10n.string("tonight")).font(.subheadline.weight(.semibold))
                if let latest = ui.events.last {
                    Text(BmFormat.timeOfDay(latest.at) + " " + L10n.nightEventTitle(latest))
                        .font(.subheadline)
                        .foregroundStyle(c.muted)
                        .lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(c.muted)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: c.surface)
        }
        .buttonStyle(.plain)
    }

    private func heroHeadline(ui: ParentUi, babyName: String) -> String {
        if let alert = ui.alert {
            switch alert.mode {
            case .crying: return L10n.format("alert_crying", babyName)
            case .babySounds: return L10n.format("alert_baby", babyName)
            case .anySound: return L10n.string("alert_sound")
            }
        }
        switch ui.state {
        case .quiet: return L10n.string("state_quiet")
        case .stirring: return L10n.string("state_stirring")
        case .alert: return L10n.string("state_crying")
        }
    }
}

struct TonightSheet: View {
    @Environment(\.bmColors) private var c
    let events: [NightEvent]
    let onClose: () -> Void

    var body: some View {
        BmScreen {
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
                    HStack {
                        Text(name).font(.subheadline.weight(.medium))
                        Spacer()
                        Text("\(Int((sound.s * 100).rounded()))%").font(.caption.monospacedDigit()).foregroundStyle(c.muted)
                    }
                    .padding(.vertical, 6)
                }
            }
            Text(L10n.string("hears_detail_note")).font(.caption).foregroundStyle(c.muted)
            Spacer()
        }
    }
}
