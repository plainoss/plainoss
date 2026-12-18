import BabyMonitorShared
import PlainOssUI
import SwiftUI

struct NurserySessionView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let engine: NurseryEngine
    let sessionHost: IosSessionHost

    @StateObject private var uiObs = FlowObserver<NurseryUi?>(initial: nil)
    @StateObject private var reqObs = FlowObserver<[ParentRequest]>(initial: [])
    @State private var dimmedVeil = false
    @State private var bedsideKeepAwake = false
    @State private var showCameraCheck = false
    @State private var showLightSheet = false
    @State private var showInviteSheet = false
    @State private var holdProgress: CGFloat = 0
    @State private var holdTimer: Timer?
    @State private var confirmStopTap = false

    var body: some View {
        let ui = uiObs.value
        let glowLevel = ui?.light.level ?? 0

        ZStack {
            BmScreen {
                if let ui {
                    statusHeader(ui: ui)

                    if let req = reqObs.value.first {
                        ParentRequestCard(
                            request: req,
                            onAllow: { controller.approveParent(id: req.id) },
                            onDeny: { controller.denyParent(id: req.id) }
                        )
                    }

                    if let problem = ui.problem {
                        Text(L10n.string(problem == .microphone ? "nursery_no_mic" : "nursery_no_detection"))
                            .font(.subheadline)
                            .foregroundStyle(c.alert)
                            .padding(14)
                            .plainGlassSurface(cornerRadius: 16, fallbackFill: c.surface2)
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Image(systemName: "waveform")
                                .foregroundStyle(ui.cameraOn ? c.warn : c.accent)
                            Text(ui.cameraOn ? L10n.string("nursery_camera_on") : (ui.parentTalking ? L10n.string("nursery_parent_talking") : L10n.string("nursery_listening")))
                                .font(.headline)
                            Spacer()
                            if ui.batteryPercent >= 0 {
                                Text(L10n.format(ui.charging ? "nursery_battery_charging" : "nursery_battery", ui.batteryPercent))
                                    .font(.caption)
                                    .monospacedDigit()
                                    .foregroundStyle(c.muted)
                            }
                        }
                        SoundLevelBar(level: ui.level, color: c.accent)
                        if !ui.charging {
                            Text(L10n.string("nursery_plug_in"))
                                .font(.caption)
                                .foregroundStyle(c.warn)
                        }
                    }
                    .padding(16)
                    .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)

                    // Listeners card
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(L10n.string(ui.listeners.isEmpty ? "nursery_no_parent" : "listened_by"))
                                .font(.subheadline.weight(.semibold))
                            Spacer()
                            Button {
                                showInviteSheet = true
                            } label: {
                                Label(L10n.string("add_parent_phone"), systemImage: "qrcode")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(c.accent)
                                    .frame(minHeight: 44)
                            }
                        }
                        if ui.listeners.isEmpty {
                            Text(L10n.string("nursery_no_parent_hint"))
                                .font(.caption)
                                .foregroundStyle(c.muted)
                        } else {
                            ForEach(ui.listeners, id: \.id) { p in
                                HStack {
                                    BreathingDot(color: c.ok, size: 8)
                                    Text(BmFormat.friendlyName(p.name) ?? p.name)
                                        .font(.subheadline)
                                }
                            }
                        }
                    }
                    .padding(16)
                    .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)

                    // Bedside keep-awake + dimmed veil toggle so iOS camera stays ready for remote Watch
                    Toggle(isOn: Binding(
                        get: { bedsideKeepAwake },
                        set: { v in
                            bedsideKeepAwake = v
                            sessionHost.setBedsideKeepAwake(v)
                            if v { dimmedVeil = true }
                        }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(L10n.string("nursery_keep_awake_title"))
                                .font(.subheadline.weight(.semibold))
                            Text(L10n.string("nursery_keep_awake_body"))
                                .font(.caption)
                                .foregroundStyle(c.muted)
                        }
                    }
                    .tint(c.accent)
                    .padding(16)
                    .plainGlassSurface(cornerRadius: 20, fallbackFill: c.surface)

                    HStack(spacing: 12) {
                        BmActionTile(systemName: "video.fill", title: L10n.string("camera_check")) {
                            showCameraCheck = true
                        }
                        BmActionTile(
                            systemName: "lightbulb.fill",
                            title: L10n.string("act_glow"),
                            active: glowLevel > 0
                        ) {
                            showLightSheet = true
                        }
                        BmActionTile(systemName: "moon.zzz.fill", title: L10n.string("night_colours")) {
                            dimmedVeil = true
                        }
                    }

                    Spacer()

                    // Hold-to-stop prevents accidental nursery stop from a stray tap
                    holdToStopButton
                } else {
                    Spacer()
                    ProgressView().tint(c.accent)
                    Spacer()
                }
            }

            if glowLevel > 0 {
                Color(hex: 0xFFB870, alpha: Double(glowLevel) * 0.85)
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
            }

            if dimmedVeil {
                Color.black.opacity(0.94)
                    .ignoresSafeArea()
                    .overlay(
                        VStack(spacing: 10) {
                            BreathingDot(color: c.accent.opacity(0.45), size: 8)
                            Text(L10n.string("nursery_tap_hint"))
                                .font(.caption)
                                .foregroundStyle(Color.white.opacity(0.35))
                        }
                    )
                    .onTapGesture { dimmedVeil = false }
            }
        }
        .sheet(isPresented: $showCameraCheck) {
            CameraCheckView(controller: controller, engine: engine, ui: uiObs.value) {
                showCameraCheck = false
            }
        }
        .sheet(isPresented: $showLightSheet) {
            LightSheet(
                level: uiObs.value?.light.level ?? 0,
                torchOn: uiObs.value?.light.torch ?? false,
                hasTorch: true,
                onSetLight: { level, torch in
                    engine.setLight(light: NightLight(level: level, torch: torch))
                },
                onClose: { showLightSheet = false }
            )
            .presentationDetents([.medium])
        }
        .sheet(isPresented: $showInviteSheet) {
            InSessionPairSheet(controller: controller) {
                showInviteSheet = false
            }
        }
        .onAppear {
            uiObs.bind {
                for await val in engine.ui {
                    await MainActor.run { uiObs.value = val }
                }
            }
            reqObs.bind {
                for await val in controller.parentRequests.requests {
                    await MainActor.run { reqObs.value = val }
                }
            }
        }
        .onDisappear {
            holdTimer?.invalidate()
        }
    }

    @ViewBuilder
    private func statusHeader(ui: NurseryUi) -> some View {
        HStack {
            BreathingDot(color: ui.connected ? c.ok : c.warn)
            Text(ui.connected ? L10n.string("conn_live") : L10n.string("nursery_connecting"))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(ui.connected ? c.ok : c.warn)
            Spacer()
        }
    }

    @ViewBuilder
    private var holdToStopButton: some View {
        if confirmStopTap {
            VStack(spacing: 8) {
                Text(L10n.string("stop_confirm_title"))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(c.fg)
                HStack(spacing: 10) {
                    BmSecondaryButton(title: L10n.string("cancel")) {
                        confirmStopTap = false
                    }
                    BmPrimaryButton(title: L10n.string("stop"), fill: c.alert, ink: .white) {
                        confirmStopTap = false
                        controller.stopSession()
                    }
                }
            }
            .task {
                try? await Task.sleep(for: .seconds(6))
                confirmStopTap = false
            }
        } else {
            ZStack(alignment: .leading) {
                GeometryReader { geo in
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(c.alert.opacity(0.28))
                        .frame(width: geo.size.width * holdProgress)
                }
                Text(L10n.string("nursery_hold_to_stop"))
                    .font(.headline)
                    .foregroundStyle(c.fg)
                    .frame(maxWidth: .infinity, minHeight: 54)
            }
            .frame(height: 54)
            .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: c.surface)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard holdTimer == nil else { return }
                        holdTimer = Timer.scheduledTimer(withTimeInterval: 0.03, repeats: true) { timer in
                            holdProgress += 0.03
                            if holdProgress >= 1.0 {
                                timer.invalidate()
                                holdTimer = nil
                                holdProgress = 0
                                controller.stopSession()
                            }
                        }
                    }
                    .onEnded { _ in
                        let completed = holdProgress >= 1.0
                        holdTimer?.invalidate()
                        holdTimer = nil
                        holdProgress = 0
                        if !completed {
                            confirmStopTap = true
                        }
                    }
            )
            .accessibilityAddTraits(.isButton)
            .accessibilityAction {
                confirmStopTap = true
            }
        }
    }
}

struct CameraCheckView: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let engine: NurseryEngine
    let ui: NurseryUi?
    let onClose: () -> Void

    var body: some View {
        let previewHandle = controller.platform.media.localPreviewHandle()
        BmScreen {
            HStack {
                Text(L10n.string("camera_check")).font(.title3.weight(.bold))
                Spacer()
                BmRoundIconButton(systemName: "xmark", label: L10n.string("done"), action: onClose)
            }
            Text(L10n.string("camera_check_hint"))
                .font(.subheadline)
                .foregroundStyle(c.muted)

            if previewHandle != nil {
                TrackVideoView(handle: previewHandle, allowsZoom: false, fillMode: .scaleAspectFit)
                    .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            } else {
                ZStack {
                    RoundedRectangle(cornerRadius: 22, style: .continuous).fill(c.surface)
                    Text(L10n.string("camera_check_no_permission"))
                        .font(.subheadline)
                        .foregroundStyle(c.muted)
                        .multilineTextAlignment(.center)
                        .padding()
                }
            }

            HStack(spacing: 12) {
                BmActionTile(
                    systemName: "arrow.triangle.2.circlepath.camera",
                    title: L10n.string("video_flip"),
                    active: ui?.frontCamera ?? false
                ) {
                    engine.setFrontCamera(front: !(ui?.frontCamera ?? false))
                }
                BmActionTile(
                    systemName: "flashlight.on.fill",
                    title: L10n.string("light_torch"),
                    active: ui?.light.torch ?? false
                ) {
                    let cur = ui?.light ?? NightLight(level: 0, torch: false)
                    engine.setLight(light: NightLight(level: cur.level, torch: !cur.torch))
                }
            }
        }
    }
}

struct LightSheet: View {
    @Environment(\.bmColors) private var c
    @State private var brightness: Float
    let torchOn: Bool
    let hasTorch: Bool
    let onSetLight: (Float, Bool) -> Void
    let onClose: () -> Void

    init(level: Float, torchOn: Bool, hasTorch: Bool, onSetLight: @escaping (Float, Bool) -> Void, onClose: @escaping () -> Void) {
        self._brightness = State(initialValue: level)
        self.torchOn = torchOn
        self.hasTorch = hasTorch
        self.onSetLight = onSetLight
        self.onClose = onClose
    }

    var body: some View {
        BmScreen {
            HStack {
                Text(L10n.string("light_title")).font(.title3.weight(.bold))
                Spacer()
                BmRoundIconButton(systemName: "xmark", label: L10n.string("done"), action: onClose)
            }
            VStack(alignment: .leading, spacing: 10) {
                Text(L10n.string("light_brightness")).font(.subheadline.weight(.semibold))
                Slider(value: $brightness, in: 0...1) { _ in
                    onSetLight(brightness, torchOn)
                }
                .tint(c.accent)
                HStack(spacing: 10) {
                    BmActionTile(systemName: "lightbulb.slash", title: L10n.string("light_off"), active: brightness == 0) {
                        brightness = 0; onSetLight(0, torchOn)
                    }
                    BmActionTile(systemName: "lightbulb", title: L10n.string("light_soft"), active: brightness > 0 && brightness < 0.7) {
                        brightness = 0.4; onSetLight(0.4, torchOn)
                    }
                    BmActionTile(systemName: "lightbulb.max.fill", title: L10n.string("light_bright"), active: brightness >= 0.7) {
                        brightness = 1.0; onSetLight(1.0, torchOn)
                    }
                }
            }
            if hasTorch {
                BmHoldTile(
                    systemName: "flashlight.on.fill",
                    title: L10n.string("light_torch"),
                    subtitle: L10n.string("light_hold"),
                    holding: torchOn
                ) { holding in
                    onSetLight(brightness, holding)
                }
                Text(L10n.string("light_torch_hint"))
                    .font(.caption)
                    .foregroundStyle(c.muted)
            }
            Spacer()
        }
    }
}

struct InSessionPairSheet: View {
    @Environment(\.bmColors) private var c
    let controller: AppController
    let onClose: () -> Void

    @State private var flow: NurseryPairingFlow?
    @StateObject private var stateObs = FlowObserver<AnyObject>(initial: NurseryPairingStatePreparing.shared)

    var body: some View {
        BmScreen(alignment: .center) {
            HStack {
                Text(L10n.string("add_parent_phone")).font(.title3.weight(.bold))
                Spacer()
                BmRoundIconButton(systemName: "xmark", label: L10n.string("done"), action: onClose)
            }
            if let ready = stateObs.value as? NurseryPairingStateReady {
                QrCodeCard(link: ready.invite.link())
                if case .shown(let shown) = onEnum(of: ready.code) {
                    Text(Pairing.shared.formatCode(code: shown.code))
                        .font(.title.bold().monospaced())
                        .monospacedDigit()
                } else {
                    Button(L10n.string("pair_show_code")) { flow?.showCode(refresh: false) }
                        .foregroundStyle(c.accent)
                        .frame(minHeight: 44)
                }
            } else if let failed = stateObs.value as? NurseryPairingStateFailed {
                Spacer()
                Text(L10n.string(failed.error == .network ? "pair_failed_network" : "pair_failed_generic"))
                    .font(.body)
                    .multilineTextAlignment(.center)
                    .padding(16)
                    .plainGlassSurface(cornerRadius: 18, fallbackFill: c.surface)
                BmPrimaryButton(title: L10n.string("pair_retry")) { flow?.start() }
                Spacer()
            } else {
                Spacer()
                ProgressView().tint(c.accent)
                Spacer()
            }
            Spacer()
        }
        .onAppear {
            let f = controller.inSessionPairing()
            flow = f
            f.start()
            stateObs.bind {
                for await val in f.state {
                    await MainActor.run { stateObs.value = val as AnyObject }
                }
            }
        }
        .onDisappear {
            flow?.stop()
        }
        .onChange(of: stateObs.value as? NurseryPairingStatePaired) { _, paired in
            if paired != nil { onClose() }
        }
    }
}
