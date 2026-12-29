import PlainOssUI
import QuartzCore
import SunTrackerCore
import SwiftUI

/// AR tab: camera preview (or painted sky fallback) with sun path, horizon compass tape,
/// HUD, direction guidance, manual sun alignment, and shared TimeRibbon + DateBar.
struct ArView: View {
    let store: SunStore
    var injectedPoses: PoseProviding? = nil
    var injectedInitialAccess: CameraAccess? = nil

    @State private var motionSource = MotionPoseSource()
    @State private var access: CameraAccess = .needsExplanation
    @State private var cameraInterrupted = false
    @State private var initialized = false
    @State private var cameraFrame: CameraFrame?
    @State private var aligning = false
    @State private var compassHintDismissed = false
    @State private var guiding = false
    @State private var pulse: Double = 0.0
    @State private var pulseDriver = ArPulseDriver()
    @State private var guidanceTask: Task<Void, Never>?
    @State private var displayRotationDegrees: Int = 0
    @State private var bottomControlsHeight: CGFloat = 0
    @State private var isVisible = false

    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.windowWidthClass) private var widthClass

    private var poses: PoseProviding {
        injectedPoses ?? motionSource
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if access == .needsExplanation {
                cameraExplanation
            } else {
                arContent
            }
        }
        .keepScreenOn(true)
        .onAppear {
            isVisible = true
            UIDevice.current.beginGeneratingDeviceOrientationNotifications()
            if !initialized {
                access = injectedInitialAccess ?? IosCamera.initialAccess()
                initialized = true
            }
            refreshDisplayRotation()
            if injectedPoses == nil {
                motionSource.updateLocation(latitude: store.sun.latitude, longitude: store.sun.longitude)
                motionSource.start()
            }
        }
        .onDisappear {
            isVisible = false
            UIDevice.current.endGeneratingDeviceOrientationNotifications()
            guidanceTask?.cancel()
            guidanceTask = nil
            pulseDriver.cancel()
            pulse = 0.0
            cameraInterrupted = false
            if injectedPoses == nil {
                motionSource.stop()
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                guard isVisible else { return }
                refreshDisplayRotation()
                if injectedInitialAccess == nil {
                    let hasPerm = IosCamera.hasPermission()
                    if (access == .declined || access == .blocked || access == .failed) && hasPerm {
                        access = .granted
                        cameraInterrupted = false
                    } else if access == .granted && !hasPerm {
                        access = .needsExplanation
                        cameraInterrupted = false
                    }
                }
                if injectedPoses == nil { motionSource.start() }
            } else if phase == .background {
                guidanceTask?.cancel()
                guidanceTask = nil
                pulseDriver.cancel()
                pulse = 0.0
                if injectedPoses == nil { motionSource.stop() }
            }
        }
        .onChange(of: store.sun.place.key) { _, _ in
            if injectedPoses == nil {
                motionSource.updateLocation(latitude: store.sun.latitude, longitude: store.sun.longitude)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in
            refreshDisplayRotation()
        }
    }

    private func refreshDisplayRotation() {
        let deg = MotionPoseSource.currentDisplayRotationDegrees()
        displayRotationDegrees = deg
        motionSource.displayQuarterTurns = deg / 90
    }

    private var cameraExplanation: some View {
        VStack(spacing: 16) {
            Image(systemName: "camera.viewfinder")
                .font(.system(size: 52))
                .foregroundStyle(PhaseColors.sun)
                .padding(.bottom, 8)
            Text(SunStrings.localized("ar_camera_title"))
                .font(.title2.weight(.semibold))
                .foregroundStyle(.white)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            Text(SunStrings.localized("ar_camera_body"))
                .font(.body)
                .foregroundStyle(.white.opacity(0.8))
                .multilineTextAlignment(.center)
                .frame(maxWidth: 360)

            VStack(spacing: 10) {
                Button {
                    requestCamera()
                } label: {
                    Text(SunStrings.localized("ar_camera_continue"))
                        .font(.body.weight(.semibold))
                        .frame(minWidth: 200)
                        .padding(.vertical, 12)
                        .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                        .background(PhaseColors.sun, in: Capsule(style: .continuous))
                }
                .buttonStyle(.plain)

                Button {
                    access = .declined
                } label: {
                    Text(SunStrings.localized("ar_camera_use_drawn_sky"))
                        .font(.body)
                        .foregroundStyle(.white)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("ar_camera_use_drawn_sky")
            }
            .padding(.top, 16)
        }
        .padding(32)
    }

    private var arContent: some View {
        let state = store.sun
        let sun = Direction(azimuth: state.sun.azimuth, altitude: state.sun.altitude)
        let path = store.cachedSunPath(for: state)
        let nowSun: Direction? = {
            guard !state.followNow else { return nil }
            let p = SolarCalculator.position(epochMillis: store.nowMillis(), latitude: state.latitude, longitude: state.longitude)
            let d = Direction(azimuth: p.azimuth, altitude: p.altitude)
            if abs(wrap180(d.azimuth - sun.azimuth)) < 0.3 && abs(d.altitude - sun.altitude) < 0.3 { return nil }
            return d
        }()
        let showsLiveCamera = access.showsCamera && !cameraInterrupted
        let painted = showsLiveCamera ? nil : PaintedSkyColors.from(SkyPalette.forAltitude(state.sun.altitude))
        let model = ArOverlayModel(path: path, sun: sun, sunLabel: state.timeText(), nowSun: nowSun, paintedSky: painted)
        let aligned = abs(poses.headingOffset) >= 0.5

        return GeometryReader { geo in
            let landscape = geo.size.width > geo.size.height
            let ipadBarExtra: CGFloat = (widthClass != .compact && geo.safeAreaInsets.top >= 80) ? 46 : 0
            let measuredControlsHeight = bottomControlsHeight > 0 ? bottomControlsHeight : (landscape ? 116 : 168)
            let bottomObstacleHeight = measuredControlsHeight + geo.safeAreaInsets.bottom

            ZStack {
                if access.showsCamera {
                    CameraPreviewRepresentable(
                        onFrame: { cameraFrame = $0 },
                        onUnavailable: {
                            cameraInterrupted = false
                            access = .failed
                        },
                        onInterrupted: { interrupted in
                            cameraInterrupted = interrupted
                        }
                    )
                    .ignoresSafeArea()
                }

                ArOverlayView(
                    model: model,
                    pose: poses.pose,
                    cameraFrame: cameraFrame,
                    showsCamera: showsLiveCamera,
                    displayRotationDegrees: displayRotationDegrees,
                    pulse: pulse,
                    bottomObstacleHeight: bottomObstacleHeight
                )
                .ignoresSafeArea()

                // Top gradient scrim for status bar & HUD readability
                VStack {
                    LinearGradient(
                        colors: [.black.opacity(0.45), .clear],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: 150)
                    .ignoresSafeArea(edges: .top)
                    Spacer()
                }
                .allowsHitTesting(false)

                if aligning {
                    alignCrosshair
                        .allowsHitTesting(false)
                }

                // Top HUD + Direction line + Hints
                VStack(spacing: 8) {
                    if landscape {
                        FlowHStack(spacing: 8, rowSpacing: 8, horizontalAlignment: .center) {
                            arHudPill(state: state)
                            sunDirectionLine(sun: sun)
                        }
                    } else {
                        arHudPill(state: state)
                        sunDirectionLine(sun: sun)
                    }

                    let showingCompassHint = poses.compassUnreliable && !compassHintDismissed && !aligned && !aligning && poses.available
                    if showingCompassHint {
                        compassHint
                    }
                    if !poses.available {
                        Text(SunStrings.localized("ar_no_compass"))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(SunPaletteColors.hudBackground, in: Capsule(style: .continuous))
                    }
                    drawnSkyNotice(suppressNonActionable: showingCompassHint)

                    Spacer()
                }
                .padding(.horizontal, 16)
                .padding(.top, 8 + ipadBarExtra)

                // Sun alignment panel
                if aligning {
                    let realSun = SolarCalculator.position(epochMillis: store.nowMillis(), latitude: state.latitude, longitude: state.longitude)
                    let sunUp = realSun.altitude >= HeadingAlignment.minSunAltitude && poses.available
                    if landscape {
                        // Beside the crosshair in landscape, clear of the center and bottom controls.
                        alignPanel(sunUp: sunUp, realSunAzimuth: realSun.azimuth, maxWidth: 300)
                            .padding(.trailing, 16)
                            .padding(.bottom, 96)
                            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
                    } else {
                        alignPanel(sunUp: sunUp, realSunAzimuth: realSun.azimuth)
                            .padding(.horizontal, 16)
                            .padding(.top, 150)
                    }
                }

                // Bottom controls + TimeRibbon + DateBar
                VStack(spacing: 0) {
                    Spacer(minLength: 0)
                    VStack(spacing: 8) {
                        if !landscape {
                            FlowHStack(spacing: 10, rowSpacing: 8, horizontalAlignment: .center) {
                                arActionButtons(aligned: aligned)
                            }
                            .padding(.horizontal, 16)
                        }
                        VStack(spacing: 0) {
                            TimeRibbonView(
                                state: state,
                                onScrub: { store.scrubTo($0) },
                                contentColor: .white,
                                snapTargets: store.cachedSnapTargets(for: state)
                            )
                                .padding(.top, 6)
                            HStack(spacing: 8) {
                                DateBarView(
                                    date: state.date,
                                    showNow: !state.followNow,
                                    onSelectDate: { store.selectDate($0) },
                                    onNow: { store.backToNow() },
                                    contentColor: .white,
                                    place: state.place,
                                    selectedMinute: state.minuteOfDay
                                )
                                if landscape {
                                    HStack(spacing: 10) {
                                        arActionButtons(aligned: aligned)
                                    }
                                }
                            }
                            .padding(.horizontal, 8)
                            .padding(.bottom, 4)
                        }
                        .padding(.horizontal, 8)
                        .background(Color.black.opacity(0.62))
                    }
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { bottomControlsHeight = $0 }
                }
            }
            .onChange(of: geo.size) { _, _ in
                refreshDisplayRotation()
            }
        }
    }

    private func arHudPill(state: SunState) -> some View {
        let labels = SunStrings.formatLabels
        let sun = state.sun
        let phase = SunStrings.phase(state.phase)
        let alt = SunFormat.degrees(sun.altitude, decimals: 0)
        let az = "\(SunFormat.degrees(sun.azimuth, decimals: 0)) \(SunFormat.compass(sun.azimuth, labels: labels))"
        let desc = SunStrings.formatted("ar_hud_description", state.timeText(), phase, alt, az)

        return HStack(spacing: 12) {
            Text(state.timeText())
                .font(.subheadline.weight(.semibold).monospacedDigit())
            HStack(spacing: 5) {
                Circle()
                    .fill(PhaseColors.of(state.phase))
                    .frame(width: 9, height: 9)
                Text(phase)
                    .font(.caption.weight(.medium))
            }
            HStack(spacing: 3) {
                Text(SunStrings.localized("ar_hud_altitude"))
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.7))
                Text(alt)
                    .font(.caption.weight(.semibold).monospacedDigit())
            }
            HStack(spacing: 3) {
                Text(SunStrings.localized("ar_hud_azimuth"))
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.7))
                Text(az)
                    .font(.caption.weight(.semibold).monospacedDigit())
            }
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 14)
        .padding(.vertical, 9)
        .background(SunPaletteColors.hudBackground, in: Capsule(style: .continuous))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(desc)
    }

    private func sunDirectionLine(sun: Direction) -> some View {
        let labels = SunStrings.formatLabels
        let posText: String
        if let pose = poses.pose {
            let phrase = SunGuidance.describe(pose: pose, sunAzimuth: sun.azimuth, sunAltitude: sun.altitude)
            posText = SunStrings.guidancePhrase(phrase)
        } else {
            posText = SunStrings.formatted(
                "ar_sun_unposed",
                SunFormat.degrees(sun.altitude, decimals: 0),
                SunFormat.degrees(sun.azimuth, decimals: 0),
                SunFormat.compass(sun.azimuth, labels: labels)
            )
        }
        let text = sun.altitude < 0 ? SunStrings.formatted("ar_sun_below_horizon", posText) : posText
        return Text(text)
            .font(.subheadline)
            .foregroundStyle(.white)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(SunPaletteColors.hudBackground, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .onChange(of: text) { _, newValue in
                if guiding {
                    announceForAccessibility(newValue)
                }
            }
    }

    private var compassHint: some View {
        HStack(spacing: 6) {
            Text(SunStrings.localized("ar_compass_hint"))
                .font(.caption.weight(.semibold))
                .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                .padding(.vertical, 6)
            Button {
                aligning = true
            } label: {
                Text(SunStrings.localized("ar_align"))
                    .font(.caption.weight(.bold))
                    .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                    .padding(.horizontal, 6)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Button {
                compassHintDismissed = true
            } label: {
                Image(systemName: "xmark")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel(SunStrings.localized("ar_hide_compass_hint"))
        }
        .padding(.leading, 14)
        .padding(.trailing, 2)
        .background(Color(hex: 0xFFB547, alpha: 0.92), in: Capsule(style: .continuous))
        .onAppear {
            announceForAccessibility(SunStrings.localized("ar_compass_hint"))
        }
    }

    @ViewBuilder
    private func drawnSkyNotice(suppressNonActionable: Bool) -> some View {
        if access == .granted && cameraInterrupted {
            if !suppressNonActionable {
                noticePill(message: SunStrings.localized("ar_camera_failed"), actionTitle: nil, action: nil)
            }
        } else {
            switch access {
            case .granted:
                EmptyView()
            case .declined, .needsExplanation:
                noticePill(message: SunStrings.localized("ar_camera_off"), actionTitle: SunStrings.localized("ar_camera_use")) {
                    requestCamera()
                }
            case .blocked:
                noticePill(message: SunStrings.localized("ar_camera_blocked"), actionTitle: SunStrings.localized("ar_camera_open_settings")) {
                    IosCamera.openAppSettings()
                }
            case .noCamera:
                if !suppressNonActionable {
                    noticePill(message: SunStrings.localized("ar_camera_none"), actionTitle: nil, action: nil)
                }
            case .failed:
                if !suppressNonActionable {
                    noticePill(message: SunStrings.localized("ar_camera_failed"), actionTitle: nil, action: nil)
                }
            }
        }
    }

    private func noticePill(message: String, actionTitle: String?, action: (() -> Void)?) -> some View {
        let compact = actionTitle == nil
        return HStack(spacing: 8) {
            Text(message)
                .font(.caption.weight(.medium))
                .foregroundStyle(.white)
            if let actionTitle, let action {
                Button(action: action) {
                    Text(actionTitle)
                        .font(.caption.weight(.bold))
                        .foregroundStyle(PhaseColors.sun)
                        .frame(minHeight: 44)
                        .padding(.horizontal, 4)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, compact ? 10 : 14)
        .padding(.vertical, compact ? 5 : 2)
        .background(Color.black.opacity(0.58), in: Capsule(style: .continuous))
    }

    private var alignCrosshair: some View {
        Canvas { context, size in
            let c = CGPoint(x: size.width / 2, y: size.height / 2)
            let r: CGFloat = 22
            let gap: CGFloat = 8
            for (color, width) in [(Color.black.opacity(0.5), CGFloat(4.4)), (Color.white, CGFloat(2.0))] {
                context.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(color), lineWidth: width)
                var lines = Path()
                lines.move(to: CGPoint(x: c.x - r - gap, y: c.y)); lines.addLine(to: CGPoint(x: c.x - gap, y: c.y))
                lines.move(to: CGPoint(x: c.x + gap, y: c.y)); lines.addLine(to: CGPoint(x: c.x + r + gap, y: c.y))
                lines.move(to: CGPoint(x: c.x, y: c.y - r - gap)); lines.addLine(to: CGPoint(x: c.x, y: c.y - gap))
                lines.move(to: CGPoint(x: c.x, y: c.y + gap)); lines.addLine(to: CGPoint(x: c.x, y: c.y + r + gap))
                context.stroke(lines, with: .color(color), lineWidth: width)
            }
        }
    }

    private func alignPanel(sunUp: Bool, realSunAzimuth: Double, maxWidth: CGFloat = 420) -> some View {
        let offset = poses.headingOffset
        let instruction = SunStrings.localized(sunUp ? "ar_align_instructions" : "ar_align_needs_sun")
        return VStack(spacing: 10) {
            Text(instruction)
                .font(.subheadline)
                .foregroundStyle(.white)
                .multilineTextAlignment(.center)
            if abs(offset) >= 0.5 {
                Text(SunStrings.formatted("ar_align_correction", SunStrings.signedOffsetDegrees(offset)))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.white.opacity(0.7))
            }
            FlowHStack(spacing: 12, rowSpacing: 8, horizontalAlignment: .center) {
                Button {
                    aligning = false
                } label: {
                    Text(SunStrings.localized("app_cancel"))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 8)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if abs(offset) >= 0.5 {
                    Button {
                        poses.applyHeadingOffset(0.0)
                        aligning = false
                    } label: {
                        Text(SunStrings.localized("ar_align_reset"))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 8)
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("ar_align_reset")
                }

                Button {
                    if let pose = poses.pose {
                        let newOffset = HeadingAlignment.offsetFor(
                            currentHeading: PoseMath.heading(pose),
                            sunAzimuth: realSunAzimuth,
                            currentOffset: poses.headingOffset
                        )
                        poses.applyHeadingOffset(newOffset)
                    }
                    aligning = false
                } label: {
                    Text(SunStrings.localized("ar_align_set"))
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 16)
                        .padding(.vertical, 9)
                        .frame(minHeight: 44)
                        .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                        .background(PhaseColors.sun.opacity(sunUp ? 1.0 : 0.4), in: Capsule(style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(!sunUp)
                .accessibilityIdentifier("ar_align_set")
            }
        }
        .padding(16)
        .frame(maxWidth: maxWidth)
        .background(SunPaletteColors.hudBackground, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .onAppear {
            announceForAccessibility(instruction)
        }
        .onChange(of: instruction) { _, newValue in
            announceForAccessibility(newValue)
        }
    }

    @ViewBuilder
    private func arActionButtons(aligned: Bool) -> some View {
        Button {
            triggerFindSun()
        } label: {
            Label(SunStrings.localized("ar_find_sun"), systemImage: "sun.max.fill")
                .font(.subheadline.weight(.semibold))
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .frame(minHeight: 44)
                .foregroundStyle(SunPaletteColors.darkInkOnAmber)
                .background(PhaseColors.sun, in: Capsule(style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ar_find_sun")

        Button {
            aligning.toggle()
        } label: {
            Label(
                SunStrings.localized(aligned ? "ar_aligned" : "ar_align"),
                systemImage: "safari"
            )
            .font(.subheadline.weight(.semibold))
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .frame(minHeight: 44)
            .foregroundStyle(aligned ? .black : .white)
            .background(
                aligned ? Color.white : Color.black.opacity(0.55),
                in: Capsule(style: .continuous)
            )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ar_align")
    }

    private func announceForAccessibility(_ message: String) {
        #if canImport(UIKit)
        guard UIAccessibility.isVoiceOverRunning else { return }
        UIAccessibility.post(notification: .announcement, argument: message)
        #endif
    }

    private func triggerFindSun() {
        guidanceTask?.cancel()
        guidanceTask = nil
        guiding = true
        pulseDriver.start(
            onPulse: { value in pulse = value },
            onComplete: {
                pulse = 0.0
                guidanceTask = Task { @MainActor in
                    try? await Task.sleep(for: .seconds(4))
                    guard !Task.isCancelled else { return }
                    guiding = false
                }
            }
        )
    }

    private func requestCamera() {
        Task { @MainActor in
            access = await IosCamera.requestPermission()
        }
    }
}

@MainActor
private final class ArPulseLinkProxy: NSObject {
    weak var owner: ArPulseDriver?
    @objc func tick(_ link: CADisplayLink) {
        owner?.step(link)
    }
}

/// 60–120 Hz CADisplayLink pulse animator for the "Find Sun" ring/arrow guidance.
@MainActor
private final class ArPulseDriver {
    private static let cycleDuration: CFTimeInterval = 0.72
    private static let cycles = 3
    private var displayLink: CADisplayLink?
    private let proxy = ArPulseLinkProxy()
    private var startTime: CFTimeInterval = 0
    private var onPulse: ((Double) -> Void)?
    private var onComplete: (() -> Void)?

    init() {
        proxy.owner = self
    }

    func start(onPulse: @escaping (Double) -> Void, onComplete: @escaping () -> Void) {
        cancel()
        self.onPulse = onPulse
        self.onComplete = onComplete
        self.startTime = CACurrentMediaTime()
        let link = CADisplayLink(target: proxy, selector: #selector(ArPulseLinkProxy.tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.displayLink = link
    }

    func step(_ link: CADisplayLink) {
        let elapsed = max(0, link.timestamp - startTime)
        let total = Self.cycleDuration * Double(Self.cycles)
        if elapsed >= total {
            let done = onComplete
            cancel()
            done?()
            return
        }
        let phase = (elapsed.truncatingRemainder(dividingBy: Self.cycleDuration)) / Self.cycleDuration
        onPulse?(phase)
    }

    func cancel() {
        displayLink?.invalidate()
        displayLink = nil
        onPulse = nil
        onComplete = nil
    }
}
