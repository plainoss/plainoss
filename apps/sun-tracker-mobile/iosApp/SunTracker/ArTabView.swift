import AVFoundation
import CoreLocation
import CoreMotion
import Observation
import PlainOssUI
import QuartzCore
import SunTrackerShared
import SwiftUI
import UIKit

// MARK: - Camera Access State

enum ArCameraAccess: Equatable {
    case granted
    case needsExplanation
    case blocked
    case noCamera
    case unavailable
    case drawnSkyOnly
}

// MARK: - 120 Hz CoreMotion Pose Manager

@Observable
@MainActor
final class MotionPoseManager {
    @ObservationIgnored private let manager = CMMotionManager()
    @ObservationIgnored private let smoother = PoseSmoother(minFraction: 0.12, fastAngleDegrees: 15.0)
    @ObservationIgnored private let locationManager = CLLocationManager()
    @ObservationIgnored private let hardwareAvailable: Bool

    private(set) var pose: CameraPose?
    private(set) var compassUnreliable: Bool = false
    private(set) var headingOffset: Double = 0.0
    private(set) var motionFailed: Bool = false
    var displayQuarterTurns: Int32 = 0

    var available: Bool { hardwareAvailable && !motionFailed }

    @ObservationIgnored private var latitude: Double = 0.0
    @ObservationIgnored private var longitude: Double = 0.0
    @ObservationIgnored private var declinationDegrees: Double = 0.0
    @ObservationIgnored private var usingMagneticNorth: Bool = false
    @ObservationIgnored private var fellBackToMagneticNorth: Bool = false
    @ObservationIgnored private var activeFrame: CMAttitudeReferenceFrame?
    @ObservationIgnored private var orientationObserver: NSObjectProtocol?
    @ObservationIgnored private var lastTimestamp: Double?
    @ObservationIgnored private var detectedDeviceToRef: Bool?
    @ObservationIgnored private var hasPublishedFrame: Bool = false

    init() {
        let frames = CMMotionManager.availableAttitudeReferenceFrames()
        let hasCompassFrame = frames.contains(.xTrueNorthZVertical) || frames.contains(.xMagneticNorthZVertical)
        self.hardwareAvailable = manager.isDeviceMotionAvailable && manager.isMagnetometerAvailable && hasCompassFrame
    }

    func updateLocation(latitude: Double, longitude: Double) {
        self.latitude = latitude
        self.longitude = longitude
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        self.declinationDegrees = GeomagneticDeclination.shared.declinationDegrees(
            latitude: latitude,
            longitude: longitude,
            epochMillis: nowMs,
            altitudeKm: 0.0
        )
        restartIfReferenceFrameChanged()
    }

    func applyHeadingOffset(_ degrees: Double) {
        headingOffset = PoseMathKt.wrap180(degrees: degrees)
    }

    private func desiredReferenceFrame() -> (CMAttitudeReferenceFrame, Bool)? {
        let frames = CMMotionManager.availableAttitudeReferenceFrames()
        let auth = locationManager.authorizationStatus
        let locationAuthorized = (auth == .authorizedWhenInUse || auth == .authorizedAlways)
        if !fellBackToMagneticNorth && locationAuthorized && frames.contains(.xTrueNorthZVertical) {
            return (.xTrueNorthZVertical, false)
        }
        if frames.contains(.xMagneticNorthZVertical) {
            return (.xMagneticNorthZVertical, true)
        }
        return nil
    }

    private func restartIfReferenceFrameChanged() {
        guard manager.isDeviceMotionActive, let (wanted, _) = desiredReferenceFrame() else { return }
        if activeFrame != wanted {
            stop()
            start()
        }
    }

    func start() {
        motionFailed = false
        observeInterfaceOrientation()
        refreshInterfaceOrientation()
        guard available, !manager.isDeviceMotionActive else { return }
        guard let (frame, magneticFallback) = desiredReferenceFrame() else { return }
        usingMagneticNorth = magneticFallback
        startWithFrame(frame)
    }

    func refreshInterfaceOrientation() {
        let scenes = UIApplication.shared.connectedScenes
        let windowScene = scenes.first(where: { $0 is UIWindowScene }) as? UIWindowScene
        guard let orientation = windowScene?.effectiveGeometry.interfaceOrientation ?? windowScene?.interfaceOrientation else { return }
        updateInterfaceOrientation(orientation)
    }

    func updateInterfaceOrientation(_ orientation: UIInterfaceOrientation) {
        let turns: Int32
        switch orientation {
        case .landscapeRight: turns = 1
        case .portraitUpsideDown: turns = 2
        case .landscapeLeft: turns = 3
        default: turns = 0
        }
        if turns != displayQuarterTurns {
            displayQuarterTurns = turns
        }
    }

    private func observeInterfaceOrientation() {
        guard orientationObserver == nil else { return }
        UIDevice.current.beginGeneratingDeviceOrientationNotifications()
        orientationObserver = NotificationCenter.default.addObserver(
            forName: UIDevice.orientationDidChangeNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.refreshInterfaceOrientation()
            }
        }
    }

    private func startWithFrame(_ frame: CMAttitudeReferenceFrame) {
        activeFrame = frame
        manager.deviceMotionUpdateInterval = 1.0 / 120.0
        // The app provides its own compass hint and sun-alignment UI.
        manager.showsDeviceMovementDisplay = false
        manager.startDeviceMotionUpdates(using: frame, to: .main) { [weak self] motion, error in
            guard let self else { return }
            if let _ = error {
                let frames = CMMotionManager.availableAttitudeReferenceFrames()
                if !self.usingMagneticNorth && !self.fellBackToMagneticNorth && frames.contains(.xMagneticNorthZVertical) {
                    self.fellBackToMagneticNorth = true
                    self.usingMagneticNorth = true
                    self.manager.stopDeviceMotionUpdates()
                    self.smoother.reset()
                    self.lastTimestamp = nil
                    self.detectedDeviceToRef = nil
                    self.hasPublishedFrame = false
                    self.startWithFrame(.xMagneticNorthZVertical)
                    return
                }
                self.manager.stopDeviceMotionUpdates()
                self.smoother.reset()
                self.activeFrame = nil
                self.pose = nil
                self.motionFailed = true
                return
            }
            guard let motion else { return }
            self.publish(motion)
        }
    }

    func stop() {
        if let token = orientationObserver {
            NotificationCenter.default.removeObserver(token)
            orientationObserver = nil
            UIDevice.current.endGeneratingDeviceOrientationNotifications()
        }
        manager.stopDeviceMotionUpdates()
        smoother.reset()
        fellBackToMagneticNorth = false
        activeFrame = nil
        lastTimestamp = nil
        detectedDeviceToRef = nil
        hasPublishedFrame = false
    }

    private func publish(_ motion: CMDeviceMotion) {
        let m = motion.attitude.rotationMatrix
        let values = [m.m11, m.m12, m.m13, m.m21, m.m22, m.m23, m.m31, m.m32, m.m33]
        guard values.allSatisfy({ $0.isFinite }) else { return }
        let normSq = m.m11 * m.m11 + m.m12 * m.m12 + m.m13 * m.m13
        guard normSq >= 0.5 else { return }

        let g = motion.gravity
        if detectedDeviceToRef == nil && g.x.isFinite && g.y.isFinite && g.z.isFinite {
            if let detected = PoseMath.shared.detectDeviceToRef(
                m13: m.m13, m23: m.m23,
                m31: m.m31, m32: m.m32, m33: m.m33,
                gx: g.x, gy: g.y, gz: g.z
            )?.boolValue {
                if hasPublishedFrame && detected {
                    smoother.reset()
                }
                detectedDeviceToRef = detected
            }
        }

        let raw: KotlinDoubleArray
        if detectedDeviceToRef == true {
            raw = PoseMath.shared.enuFromDeviceToRef(
                m11: m.m11, m12: m.m12, m13: m.m13,
                m21: m.m21, m22: m.m22, m23: m.m23,
                m31: m.m31, m32: m.m32, m33: m.m33
            )
        } else {
            raw = PoseMath.shared.enuFromRefToDevice(
                m11: m.m11, m12: m.m12, m13: m.m13,
                m21: m.m21, m22: m.m22, m23: m.m23,
                m31: m.m31, m32: m.m32, m33: m.m33
            )
        }

        let w = motion.rotationRate
        let timestamp = motion.timestamp
        let rawDt = lastTimestamp.map { timestamp - $0 } ?? (1.0 / 60.0)
        let dt = min(max(rawDt, 0.001), 0.2)
        lastTimestamp = timestamp
        let maxPhysicalStep: KotlinDouble?
        if w.x.isFinite && w.y.isFinite && w.z.isFinite {
            let speedRad = sqrt(w.x * w.x + w.y * w.y + w.z * w.z)
            maxPhysicalStep = KotlinDouble(double: speedRad * (180.0 / .pi) * dt)
        } else {
            maxPhysicalStep = nil
        }

        let smoothed = smoother.update(matrix: raw, maxPhysicalStepDegrees: maxPhysicalStep)
        let unreliable = motion.magneticField.accuracy.rawValue <= CMMagneticFieldCalibrationAccuracy.low.rawValue
        if unreliable != compassUnreliable {
            compassUnreliable = unreliable
        }
        let declination = usingMagneticNorth ? declinationDegrees : 0.0
        pose = PoseMath.shared.cameraPose(
            r: smoothed,
            displayRotation: displayQuarterTurns,
            declinationDegrees: declination + headingOffset
        )
        hasPublishedFrame = true
    }
}

// MARK: - AVFoundation Camera Preview with RotationCoordinator & Interruption Resume

final class ArCameraUIView: UIView {
    let previewLayer = AVCaptureVideoPreviewLayer()
    var onInterfaceOrientationChange: ((UIInterfaceOrientation) -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        previewLayer.videoGravity = .resizeAspectFill
        layer.addSublayer(previewLayer)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        CATransaction.commit()
        if let orientation = window?.windowScene?.interfaceOrientation {
            onInterfaceOrientationChange?(orientation)
        }
    }
}

struct ArCameraPreviewView: UIViewRepresentable {
    let isActive: Bool
    let onFrame: (CameraFrame) -> Void
    let onOrientationQuarterTurns: (Int32) -> Void
    let onUnavailable: () -> Void
    let onRecovered: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> ArCameraUIView {
        let view = ArCameraUIView(frame: .zero)
        let coord = context.coordinator
        coord.view = view
        view.onInterfaceOrientationChange = { orientation in
            coord.reportInterfaceOrientation(orientation)
        }
        coord.configureIfNeeded(active: isActive)
        return view
    }

    func updateUIView(_ uiView: ArCameraUIView, context: Context) {
        let coord = context.coordinator
        coord.parent = self
        coord.configureIfNeeded(active: isActive)
    }

    static func dismantleUIView(_ uiView: ArCameraUIView, coordinator: Coordinator) {
        coordinator.teardown()
    }

    @MainActor
    final class Coordinator: NSObject {
        private static let nominalFocalMm: Double = 4.0
        private static let defaultStreamAspect: Double = 4.0 / 3.0
        private static let sessionQueue = DispatchQueue(label: "app.plainoss.suntracker.camera")

        var parent: ArCameraPreviewView
        weak var view: ArCameraUIView?

        private var session: AVCaptureSession?
        private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
        private var rotationObservation: NSKeyValueObservation?
        private var notificationTokens: [NSObjectProtocol] = []
        private var lastQuarterTurns: Int32 = -1
        private var interrupted = false

        init(parent: ArCameraPreviewView) {
            self.parent = parent
        }

        func reportInterfaceOrientation(_ orientation: UIInterfaceOrientation) {
            let turns: Int32
            switch orientation {
            case .landscapeRight: turns = 1
            case .portraitUpsideDown: turns = 2
            case .landscapeLeft: turns = 3
            default: turns = 0
            }
            if turns != lastQuarterTurns {
                lastQuarterTurns = turns
                parent.onOrientationQuarterTurns(turns)
            }
        }

        func configureIfNeeded(active: Bool) {
            if !active {
                stopRunning()
                return
            }
            if let session {
                if !interrupted {
                    Self.sessionQueue.async { [weak session] in
                        guard let session, !session.isRunning else { return }
                        session.startRunning()
                    }
                }
                return
            }
            startSession()
        }

        private func startSession() {
            guard let view else { return }
            guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
                  let input = try? AVCaptureDeviceInput(device: device) else {
                parent.onUnavailable()
                return
            }

            let session = AVCaptureSession()
            session.beginConfiguration()
            if session.canSetSessionPreset(.photo) {
                session.sessionPreset = .photo
            }
            guard session.canAddInput(input) else {
                session.commitConfiguration()
                parent.onUnavailable()
                return
            }
            session.addInput(input)
            session.commitConfiguration()

            CATransaction.begin()
            CATransaction.setDisableActions(true)
            view.previewLayer.session = session
            CATransaction.commit()
            self.session = session

            let coordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: view.previewLayer)
            self.rotationCoordinator = coordinator
            self.rotationObservation = coordinator.observe(
                \.videoRotationAngleForHorizonLevelPreview,
                options: [.initial, .new]
            ) { [weak self] coord, _ in
                let angle = coord.videoRotationAngleForHorizonLevelPreview
                Task { @MainActor [weak self] in
                    guard let connection = self?.view?.previewLayer.connection else { return }
                    if connection.isVideoRotationAngleSupported(angle) {
                        connection.videoRotationAngle = angle
                    }
                    if let orientation = self?.view?.window?.windowScene?.interfaceOrientation {
                        self?.reportInterfaceOrientation(orientation)
                    }
                }
            }

            parent.onFrame(Self.frameFor(device: device))
            registerNotifications(for: session)

            Self.sessionQueue.async { [weak session] in
                guard let session, !session.isRunning else { return }
                session.startRunning()
            }
        }

        private func registerNotifications(for session: AVCaptureSession) {
            let center = NotificationCenter.default
            notificationTokens.forEach { center.removeObserver($0) }
            notificationTokens.removeAll()

            let wasInterrupted = center.addObserver(
                forName: .AVCaptureSessionWasInterrupted,
                object: session,
                queue: .main
            ) { [weak self] _ in
                Task { @MainActor [weak self] in
                    self?.interrupted = true
                }
            }

            let interruptionEnded = center.addObserver(
                forName: .AVCaptureSessionInterruptionEnded,
                object: session,
                queue: .main
            ) { [weak self] _ in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.interrupted = false
                    self.parent.onRecovered()
                    if self.parent.isActive, let session = self.session {
                        Self.sessionQueue.async { [weak session] in
                            guard let session, !session.isRunning else { return }
                            session.startRunning()
                        }
                    }
                }
            }

            let runtimeError = center.addObserver(
                forName: .AVCaptureSessionRuntimeError,
                object: session,
                queue: .main
            ) { [weak self] notification in
                let err = notification.userInfo?[AVCaptureSessionErrorKey] as? AVError
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    if err?.code == .mediaServicesWereReset {
                        self.teardown()
                        if self.parent.isActive {
                            self.startSession()
                        }
                    } else {
                        self.parent.onUnavailable()
                    }
                }
            }

            notificationTokens = [wasInterrupted, interruptionEnded, runtimeError]
        }

        private func stopRunning() {
            guard let session else { return }
            Self.sessionQueue.async { [weak session] in
                guard let session, session.isRunning else { return }
                session.stopRunning()
            }
        }

        func teardown() {
            rotationObservation?.invalidate()
            rotationObservation = nil
            rotationCoordinator = nil
            notificationTokens.forEach { NotificationCenter.default.removeObserver($0) }
            notificationTokens.removeAll()
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            view?.previewLayer.session = nil
            CATransaction.commit()
            let s = session
            session = nil
            if let s {
                Self.sessionQueue.async {
                    if s.isRunning { s.stopRunning() }
                }
            }
        }

        private static func frameFor(device: AVCaptureDevice) -> CameraFrame {
            let format = device.activeFormat
            let dims = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
            let w = Double(dims.width)
            let h = Double(dims.height)
            let fov = Double(format.videoFieldOfView)
            guard w > 0 && h > 0 else {
                return CameraFrame(optics: nil, streamAspect: defaultStreamAspect)
            }
            let aspect = max(w, h) / min(w, h)
            guard fov > 0 && fov < 180 else {
                return CameraFrame(optics: nil, streamAspect: aspect)
            }
            let sensorWidth = 2.0 * nominalFocalMm * tan((fov / 2.0) * .pi / 180.0)
            let optics = CameraOptics(
                focalLengthMm: nominalFocalMm,
                sensorWidthMm: sensorWidth,
                sensorHeightMm: sensorWidth / aspect,
                sensorOrientation: 90
            )
            return CameraFrame(optics: optics, streamAspect: aspect)
        }
    }
}

// MARK: - AR Tab Screen

struct ArTabView: View {
    let ui: SunUiState
    let controller: SunController
    let onOpenSearch: () -> Void

    /// Optional overrides for deterministic snapshot rendering without live hardware sensors.
    var poseOverride: CameraPose? = nil
    var cameraAccessOverride: ArCameraAccess? = nil

    @State private var motion = MotionPoseManager()
    @State private var cameraAccess: ArCameraAccess = .needsExplanation
    @State private var cameraFrame = CameraFrame(optics: nil, streamAspect: 4.0 / 3.0)
    @State private var alignOpen = false
    @State private var findPulse = false
    @State private var hintDismissed = false
    @State private var alignFeedback: String?
    @State private var canvasGlobalFrame: CGRect = .zero
    @State private var scrubberGlobalFrame: CGRect = .zero

    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL
    @Environment(\.windowWidthClass) private var widthClass
    @Environment(\.plainReduceMotion) private var reduceMotion

    private func resolvePose(for state: SunState) -> CameraPose? {
        poseOverride ?? (
            motion.available
                ? motion.pose
                : CameraPose.companion.fromHeadingPitch(
                    heading: state.sun.azimuth,
                    pitch: max(state.sun.altitude, 10.0),
                    roll: 0.0
                )
        )
    }

    var body: some View {
        let state = ui.sun
        let effectiveAccess = cameraAccessOverride ?? cameraAccess
        let showCamera = effectiveAccess == .granted && poseOverride == nil

        GeometryReader { geo in
            let isLandscape = geo.size.width > geo.size.height
            let useSplit = isLandscape && widthClass != .compact
            let fov = verticalFov(for: geo.size)

            ZStack {
                if showCamera {
                    ArCameraPreviewView(
                        isActive: scenePhase == .active,
                        onFrame: { cameraFrame = $0 },
                        onOrientationQuarterTurns: { turns in
                            if motion.displayQuarterTurns != turns {
                                motion.displayQuarterTurns = turns
                            }
                        },
                        onUnavailable: { cameraAccess = .unavailable },
                        onRecovered: { cameraAccess = .granted }
                    )
                    .ignoresSafeArea()
                } else {
                    ArLiveBackdropView(
                        sunAltitude: state.sun.altitude,
                        verticalFovDegrees: fov,
                        poseProvider: { resolvePose(for: state) }
                    )
                    .ignoresSafeArea()
                }

                ArLiveOverlayView(
                    state: state,
                    verticalFovDegrees: fov,
                    findPulse: findPulse,
                    scrubberExclusionRect: scrubberExclusionRect,
                    poseProvider: { resolvePose(for: state) }
                )
                .ignoresSafeArea()
                .onGeometryChange(for: CGRect.self) { proxy in
                    proxy.frame(in: .global)
                } action: { frame in
                    canvasGlobalFrame = frame
                }

                if alignOpen {
                    ArAlignCrosshairView(sunUp: state.sun.isUp)
                        .allowsHitTesting(false)
                }

                chromeOverlay(
                    geo: geo,
                    state: state,
                    verticalFov: fov,
                    access: effectiveAccess,
                    useSplit: useSplit
                )
            }
            .onChange(of: geo.size) { _, _ in
                guard poseOverride == nil else { return }
                motion.refreshInterfaceOrientation()
            }
        }
        .onAppear {
            guard poseOverride == nil else { return }
            cameraAccess = currentCameraAccess()
            motion.updateLocation(latitude: state.latitude, longitude: state.longitude)
            motion.start()
        }
        .onDisappear {
            motion.stop()
        }
        .onChange(of: state.latitude) { _, _ in
            motion.updateLocation(latitude: state.latitude, longitude: state.longitude)
        }
        .onChange(of: state.longitude) { _, _ in
            motion.updateLocation(latitude: state.latitude, longitude: state.longitude)
        }
        .onChange(of: scenePhase) { _, newPhase in
            guard poseOverride == nil else { return }
            if newPhase == .active {
                let refreshed = currentCameraAccess()
                if cameraAccess != .drawnSkyOnly {
                    cameraAccess = refreshed
                }
                motion.start()
            } else {
                motion.stop()
            }
        }
    }

    @ViewBuilder
    private func chromeOverlay(
        geo: GeometryProxy,
        state: SunState,
        verticalFov: Double,
        access: ArCameraAccess,
        useSplit: Bool
    ) -> some View {
        let onDarkInk = Color.white

        VStack(spacing: 8) {
            HStack(alignment: .center, spacing: 8) {
                LocationChipView(place: state.place, foreground: onDarkInk, useDarkScrim: true, onTap: onOpenSearch)

                Spacer(minLength: 6)

                ArLiveHudPillView(sun: state.sun, poseProvider: { resolvePose(for: state) })
            }
            .readableWidth()

            if access != .granted {
                ArDrawnSkyNoticeView(
                    access: access,
                    onEnableCamera: {
                        if access == .needsExplanation || access == .drawnSkyOnly {
                            if currentCameraAccess() == .granted {
                                cameraAccess = .granted
                            } else {
                                requestCameraPermission()
                            }
                        } else if access == .blocked {
                            if let url = URL(string: UIApplication.openSettingsURLString) {
                                openURL(url)
                            }
                        }
                    }
                )
            }

            if poseOverride == nil {
                ArLiveCompassStatusView(
                    motion: motion,
                    hintDismissed: hintDismissed,
                    onDismissHint: { hintDismissed = true }
                )
                ArLiveDirectionHintView(
                    sun: state.sun,
                    verticalFov: verticalFov,
                    viewSize: geo.size,
                    poseProvider: { resolvePose(for: state) }
                )
            }

            Spacer()

            if alignOpen {
                ArLiveAlignPanelView(
                    motion: motion,
                    sun: state.sun,
                    feedback: alignFeedback,
                    poseProvider: { resolvePose(for: state) },
                    onSetFeedback: { alignFeedback = $0 },
                    onClose: {
                        alignOpen = false
                        alignFeedback = nil
                    }
                )
                .readableWidth()
            }

            if useSplit {
                HStack(alignment: .bottom, spacing: 12) {
                    actionPills(state: state)
                    Spacer()
                    timeAndDateBar(state: state, contentColor: onDarkInk)
                        .frame(width: min(geo.size.width * 0.44, 420))
                }
            } else {
                VStack(spacing: 10) {
                    HStack {
                        Spacer()
                        actionPills(state: state)
                    }
                    timeAndDateBar(state: state, contentColor: onDarkInk)
                }
                .readableWidth()
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 10)
    }

    private func actionPills(state: SunState) -> some View {
        HStack(spacing: 8) {
            Button {
                findPulse = true
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(1.5))
                    findPulse = false
                }
            } label: {
                Label(SunStrings.localized("ar_find_sun"), systemImage: "sun.max.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(SunThemeColors.amberTextOnSun)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .frame(minHeight: 44)
                    .background(Capsule(style: .continuous).fill(PhasePalette.sun))
            }
            .buttonStyle(.plain)

            Button {
                if reduceMotion {
                    alignOpen.toggle()
                    alignFeedback = nil
                } else {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        alignOpen.toggle()
                        alignFeedback = nil
                    }
                }
            } label: {
                ArAlignButtonLabel(motion: motion, alignOpen: alignOpen)
            }
            .buttonStyle(.plain)
        }
    }

    private var scrubberExclusionRect: CGRect? {
        guard canvasGlobalFrame.width > 0, scrubberGlobalFrame.width > 0 else { return nil }
        let minX = scrubberGlobalFrame.minX - canvasGlobalFrame.minX - 6
        let minY = scrubberGlobalFrame.minY - canvasGlobalFrame.minY - 4
        return CGRect(
            x: minX,
            y: minY,
            width: scrubberGlobalFrame.width + 12,
            height: max(0, canvasGlobalFrame.height - minY)
        )
    }

    private func timeAndDateBar(state: SunState, contentColor: Color) -> some View {
        VStack(spacing: 6) {
            TimeRibbonView(
                state: state,
                contentColor: contentColor,
                onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) }
            )
            DateBarView(
                date: state.date,
                showNow: !state.followNow,
                contentColor: contentColor,
                place: state.place,
                selectedMinute: {
                    let l = SunCalendar.shared.localDateTime(epochMillis: state.epochMillis, zoneId: state.zoneId)
                    return Float(l.hour * 60 + l.minute)
                }(),
                onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                onNow: { controller.dispatch(action: SunUiActionBackToNow()) }
            )
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .arHudScrim(cornerRadius: 22)
        .onGeometryChange(for: CGRect.self) { proxy in
            proxy.frame(in: .global)
        } action: { frame in
            scrubberGlobalFrame = frame
        }
    }

    private func verticalFov(for size: CGSize) -> Double {
        guard size.width > 0 && size.height > 0 else { return CameraFov.shared.FALLBACK_PORTRAIT_DEGREES }
        if let optics = cameraFrame.optics {
            return CameraFov.shared.verticalDegrees(
                optics: optics,
                streamAspect: cameraFrame.streamAspect,
                displayRotationDegrees: motion.displayQuarterTurns * 90,
                viewWidth: Double(size.width),
                viewHeight: Double(size.height)
            )
        }
        return CameraFov.shared.fallbackDegrees(
            viewWidth: Double(size.width),
            viewHeight: Double(size.height)
        )
    }

    private func currentCameraAccess() -> ArCameraAccess {
        guard AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) != nil else {
            return .noCamera
        }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return .granted
        case .notDetermined: return .needsExplanation
        default: return .blocked
        }
    }

    private func requestCameraPermission() {
        AVCaptureDevice.requestAccess(for: .video) { granted in
            Task { @MainActor in
                cameraAccess = granted ? .granted : .blocked
            }
        }
    }
}

// MARK: - Live Pose Isolation Wrappers & Drawn Sky Backdrop

private struct ArLiveBackdropView: View {
    let sunAltitude: Double
    let verticalFovDegrees: Double
    let poseProvider: () -> CameraPose?

    var body: some View {
        PaintedSkyBackdropView(
            pose: poseProvider(),
            sunAltitude: sunAltitude,
            verticalFovDegrees: verticalFovDegrees
        )
    }
}

private struct ArLiveOverlayView: View {
    let state: SunState
    let verticalFovDegrees: Double
    let findPulse: Bool
    let scrubberExclusionRect: CGRect?
    let poseProvider: () -> CameraPose?

    var body: some View {
        if let pose = poseProvider() {
            ArOverlayCanvasView(
                state: state,
                pose: pose,
                verticalFovDegrees: verticalFovDegrees,
                findPulse: findPulse,
                scrubberExclusionRect: scrubberExclusionRect
            )
        }
    }
}

private struct ArLiveHudPillView: View {
    let sun: SunPosition
    let poseProvider: () -> CameraPose?

    var body: some View {
        if let pose = poseProvider() {
            ArHudPillView(pose: pose, sun: sun)
        }
    }
}

private struct ArLiveCompassStatusView: View {
    let motion: MotionPoseManager
    let hintDismissed: Bool
    let onDismissHint: () -> Void

    var body: some View {
        if !motion.available {
            ArBannerNoticeView(text: SunStrings.localized("ar_no_compass"))
        } else if motion.compassUnreliable && !hintDismissed {
            ArBannerNoticeView(
                text: SunStrings.localized("ar_compass_hint"),
                onDismiss: onDismissHint
            )
        }
    }
}

private struct ArLiveDirectionHintView: View {
    let sun: SunPosition
    let verticalFov: Double
    let viewSize: CGSize
    let poseProvider: () -> CameraPose?

    var body: some View {
        if let pose = poseProvider() {
            ArDirectionHintView(
                pose: pose,
                sun: sun,
                verticalFov: verticalFov,
                viewSize: viewSize
            )
        }
    }
}

private struct ArLiveAlignPanelView: View {
    let motion: MotionPoseManager
    let sun: SunPosition
    let feedback: String?
    let poseProvider: () -> CameraPose?
    let onSetFeedback: (String?) -> Void
    let onClose: () -> Void

    var body: some View {
        ArAlignPanelView(
            sunUp: sun.isUp,
            headingOffset: motion.headingOffset,
            feedback: feedback,
            onSet: {
                guard sun.isUp, let pose = poseProvider() else {
                    onSetFeedback(SunStrings.localized("ar_align_needs_sun"))
                    return
                }
                let heading = PoseMath.shared.heading(pose: pose)
                let nextOffset = HeadingAlignment.shared.offsetFor(
                    currentHeading: heading,
                    sunAzimuth: sun.azimuth,
                    currentOffset: motion.headingOffset
                )
                motion.applyHeadingOffset(nextOffset)
                onSetFeedback(SunStrings.localized("ar_aligned"))
            },
            onReset: {
                motion.applyHeadingOffset(0.0)
                onSetFeedback(nil)
            },
            onClose: onClose
        )
    }
}

private struct ArAlignButtonLabel: View {
    let motion: MotionPoseManager
    let alignOpen: Bool

    var body: some View {
        let isAligned = abs(motion.headingOffset) > 0.5
        Label(
            SunStrings.localized(isAligned ? "ar_aligned" : "ar_align"),
            systemImage: "scope"
        )
        .font(.caption.weight(.semibold))
        .foregroundStyle(alignOpen ? SunThemeColors.amberTextOnSun : .white)
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(minHeight: 44)
        .background(
            Capsule(style: .continuous)
                .fill(alignOpen ? PhasePalette.sun : SunThemeColors.ink.opacity(0.86))
                .overlay(Capsule(style: .continuous).strokeBorder(Color.white.opacity(alignOpen ? 0 : 0.18), lineWidth: 0.75))
        )
    }
}

private struct PaintedSkyBackdropView: View {
    let pose: CameraPose?
    let sunAltitude: Double
    let verticalFovDegrees: Double

    var body: some View {
        let palette = SkyPalette.shared.forAltitude(altitude: sunAltitude)
        let horizonColor = Color(argb: palette.horizon)
        let zenithColor = Color(argb: palette.zenith)
        let groundColor = SunThemeColors.ink

        GeometryReader { geo in
            Canvas { context, size in
                let skyGradient = Gradient(colors: [zenithColor, horizonColor])
                let splitY: CGFloat
                if let pose,
                   let line = Horizon.shared.line(
                       pose: pose,
                       focalPx: Horizon.shared.focalPx(height: Double(size.height), verticalFovDegrees: verticalFovDegrees)
                   ) {
                    splitY = size.height / 2.0 + CGFloat(line.pointV)
                } else {
                    splitY = size.height * 0.62
                }

                let clampedSplit = min(max(splitY, 0), size.height)
                context.fill(
                    Path(CGRect(x: 0, y: 0, width: size.width, height: clampedSplit)),
                    with: .linearGradient(
                        skyGradient,
                        startPoint: CGPoint(x: 0, y: 0),
                        endPoint: CGPoint(x: 0, y: max(clampedSplit, 1))
                    )
                )
                context.fill(
                    Path(CGRect(x: 0, y: clampedSplit, width: size.width, height: size.height - clampedSplit)),
                    with: .color(groundColor)
                )
            }
            .transaction { $0.animation = nil }
        }
    }
}

// MARK: - AR Overlay Canvas (Horizon, Cardinals, Sun Path, Live Sun)

private struct ArOverlayCanvasView: View {
    let state: SunState
    let pose: CameraPose
    let verticalFovDegrees: Double
    let findPulse: Bool
    let scrubberExclusionRect: CGRect?

    var body: some View {
        let dayPath = SunPath.companion.of(
            day: state.day,
            latitude: state.latitude,
            longitude: state.longitude,
            zoneId: state.zoneId,
            stepMinutes: 5
        )
        let cardinals: [(Double, String)] = stride(from: 0.0, to: 360.0, by: 45.0).map {
            ($0, Format.shared.compass(azimuth: $0))
        }

        Canvas { context, size in
            let w = Double(size.width)
            let h = Double(size.height)
            guard w > 0 && h > 0 else { return }

            let projection = SkyProjection(width: w, height: h, verticalFovDegrees: verticalFovDegrees)
            let focal = Horizon.shared.focalPx(height: h, verticalFovDegrees: verticalFovDegrees)

            // Horizon line
            if let line = Horizon.shared.line(pose: pose, focalPx: focal) {
                let cx = size.width / 2.0 + CGFloat(line.pointU)
                let cy = size.height / 2.0 + CGFloat(line.pointV)
                let dirX = -CGFloat(line.skyV)
                let dirY = CGFloat(line.skyU)
                let span = max(size.width, size.height) * 1.5
                var hp = Path()
                hp.move(to: CGPoint(x: cx - dirX * span, y: cy - dirY * span))
                hp.addLine(to: CGPoint(x: cx + dirX * span, y: cy + dirY * span))
                context.stroke(
                    hp,
                    with: .color(.white.opacity(0.45)),
                    style: StrokeStyle(lineWidth: 1.5, dash: [6, 5])
                )
            }

            // Compass cardinals on the horizon
            for (az, label) in cardinals {
                let pt = projection.project(pose: pose, azimuth: az, altitude: 0.0)
                if pt.inFront {
                    let isNorth = az == 0.0
                    let center = CGPoint(x: pt.x, y: pt.y - 14)
                    if let scrubberExclusionRect {
                        let labelBounds = CGRect(x: center.x - 16, y: center.y - 10, width: 32, height: 20)
                        if scrubberExclusionRect.intersects(labelBounds) {
                            continue
                        }
                    }
                    context.draw(
                        Text(label)
                            .font(.caption.weight(isNorth ? .bold : .semibold))
                            .foregroundColor(isNorth ? SunThemeColors.amber : .white.opacity(0.85)),
                        at: center,
                        anchor: .center
                    )
                }
            }

            // Sun path curve: 3D near-plane clipped then 2D Liang-Barsky viewport clipped.
            let count = Int(dayPath.size)
            if count >= 2 {
                let margin: CGFloat = 64
                var abovePath = Path()
                var belowPath = Path()
                var lastAboveEnd: CGPoint?
                var lastBelowEnd: CGPoint?

                for i in 1..<count {
                    let az0 = dayPath.azimuths.get(index: Int32(i - 1))
                    let alt0 = dayPath.altitudes.get(index: Int32(i - 1))
                    let az1 = dayPath.azimuths.get(index: Int32(i))
                    let alt1 = dayPath.altitudes.get(index: Int32(i))
                    guard let seg = projection.projectSegment(
                        pose: pose,
                        az0: az0, alt0: alt0,
                        az1: az1, alt1: alt1,
                        nearZ: 0.05
                    ) else { continue }
                    let rawA = CGPoint(x: seg.start.x, y: seg.start.y)
                    let rawB = CGPoint(x: seg.end.x, y: seg.end.y)
                    guard rawA.x.isFinite && rawA.y.isFinite && rawB.x.isFinite && rawB.y.isFinite else { continue }
                    guard let (a, b) = clipSegmentToRect(
                        rawA, rawB,
                        left: -margin, top: -margin,
                        right: size.width + margin, bottom: size.height + margin
                    ) else { continue }

                    if alt0 + alt1 >= 0 {
                        if let prev = lastAboveEnd, abs(prev.x - a.x) <= 0.5 && abs(prev.y - a.y) <= 0.5 {
                            abovePath.addLine(to: b)
                        } else {
                            abovePath.move(to: a)
                            abovePath.addLine(to: b)
                        }
                        lastAboveEnd = b
                    } else {
                        if let prev = lastBelowEnd, abs(prev.x - a.x) <= 0.5 && abs(prev.y - a.y) <= 0.5 {
                            belowPath.addLine(to: b)
                        } else {
                            belowPath.move(to: a)
                            belowPath.addLine(to: b)
                        }
                        lastBelowEnd = b
                    }
                }
                if !abovePath.isEmpty {
                    context.stroke(abovePath, with: .color(PhasePalette.sun.opacity(0.28)), style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round))
                    context.stroke(abovePath, with: .color(PhasePalette.sun), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
                }
                if !belowPath.isEmpty {
                    context.stroke(belowPath, with: .color(.white.opacity(0.5)), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [8, 7]))
                }
            }

            // Hour tick marks along path
            for mark in dayPath.hours {
                let pt = projection.project(pose: pose, azimuth: mark.direction.azimuth, altitude: mark.direction.altitude)
                if pt.inFront && pt.x >= 0 && pt.x <= w && pt.y >= 0 && pt.y <= h {
                    let cg = CGPoint(x: pt.x, y: pt.y)
                    context.fill(Path(ellipseIn: CGRect(x: cg.x - 3, y: cg.y - 3, width: 6, height: 6)), with: .color(.white))
                    context.draw(
                        Text(mark.label).font(.caption2.monospacedDigit()).foregroundColor(.white),
                        at: CGPoint(x: cg.x, y: cg.y - 12),
                        anchor: .center
                    )
                }
            }

            // Sunrise & sunset callouts
            let horizons: [(PathMark?, String, Color)] = [
                (dayPath.sunrise, "ar_path_sunrise", Color(red: 0.94, green: 0.54, blue: 0.24)),
                (dayPath.sunset, "ar_path_sunset", Color(red: 0.88, green: 0.38, blue: 0.49)),
            ]
            for (mark, key, color) in horizons {
                guard let mark else { continue }
                let pt = projection.project(pose: pose, azimuth: mark.direction.azimuth, altitude: mark.direction.altitude)
                if pt.inFront && pt.x >= -20 && pt.x <= w + 20 && pt.y >= -20 && pt.y <= h + 20 {
                    let cg = CGPoint(x: pt.x, y: pt.y)
                    context.fill(Path(ellipseIn: CGRect(x: cg.x - 5, y: cg.y - 5, width: 10, height: 10)), with: .color(color))
                    context.draw(
                        Text(SunStrings.formatted(key, mark.label))
                            .font(.caption.weight(.semibold).monospacedDigit())
                            .foregroundColor(color),
                        at: CGPoint(x: cg.x, y: cg.y + 14),
                        anchor: .center
                    )
                }
            }

            // Live sun reticle & edge arrow when off-screen
            let sun = state.sun
            let sunPt = projection.project(pose: pose, azimuth: sun.azimuth, altitude: sun.altitude)
            let onScreen = sunPt.inFront && sunPt.x >= 16 && sunPt.x <= w - 16 && sunPt.y >= 16 && sunPt.y <= h - 16

            if onScreen {
                let cg = CGPoint(x: sunPt.x, y: sunPt.y)
                if findPulse {
                    context.stroke(
                        Path(ellipseIn: CGRect(x: cg.x - 32, y: cg.y - 32, width: 64, height: 64)),
                        with: .color(SunThemeColors.amber.opacity(0.65)),
                        lineWidth: 3
                    )
                }
                context.fill(
                    Path(ellipseIn: CGRect(x: cg.x - 16, y: cg.y - 16, width: 32, height: 32)),
                    with: .color(PhasePalette.sun.opacity(sun.isUp ? 0.35 : 0.15))
                )
                if sun.isUp {
                    context.fill(
                        Path(ellipseIn: CGRect(x: cg.x - 10, y: cg.y - 10, width: 20, height: 20)),
                        with: .color(PhasePalette.sun)
                    )
                } else {
                    context.stroke(
                        Path(ellipseIn: CGRect(x: cg.x - 10, y: cg.y - 10, width: 20, height: 20)),
                        with: .color(PhasePalette.sun),
                        style: StrokeStyle(lineWidth: 2, dash: [4, 3])
                    )
                }
                context.draw(
                    Text(state.timeText())
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .foregroundColor(.white),
                    at: CGPoint(x: cg.x, y: cg.y + 24),
                    anchor: .center
                )
            } else {
                let angleDeg = projection.directionAngle(pose: pose, azimuth: sun.azimuth, altitude: sun.altitude)
                let edge = SunGuidance.shared.edgeArrow(width: w, height: h, margin: 44, angleDegrees: angleDeg)
                let tip = CGPoint(x: edge.x, y: edge.y)
                let rad = angleDeg * .pi / 180.0
                let len: CGFloat = 14
                let spread: CGFloat = 0.55
                var arrow = Path()
                arrow.move(to: tip)
                arrow.addLine(to: CGPoint(x: tip.x - len * cos(rad - spread), y: tip.y - len * sin(rad - spread)))
                arrow.addLine(to: CGPoint(x: tip.x - len * cos(rad + spread), y: tip.y - len * sin(rad + spread)))
                arrow.closeSubpath()
                context.fill(arrow, with: .color(SunThemeColors.amber))
            }
        }
        .transaction { $0.animation = nil }
        .accessibilityHidden(true)
    }
}

/// Liang-Barsky 2D segment clipping against an axis-aligned rectangle.
private func clipSegmentToRect(
    _ a: CGPoint,
    _ b: CGPoint,
    left: CGFloat,
    top: CGFloat,
    right: CGFloat,
    bottom: CGFloat
) -> (CGPoint, CGPoint)? {
    let dx = b.x - a.x
    let dy = b.y - a.y
    var t0: CGFloat = 0
    var t1: CGFloat = 1

    func clipEdge(_ p: CGFloat, _ q: CGFloat) -> Bool {
        if p == 0 { return q >= 0 }
        let r = q / p
        if p < 0 {
            if r > t1 { return false }
            if r > t0 { t0 = r }
        } else {
            if r < t0 { return false }
            if r < t1 { t1 = r }
        }
        return true
    }

    guard clipEdge(-dx, a.x - left),
          clipEdge(dx, right - a.x),
          clipEdge(-dy, a.y - top),
          clipEdge(dy, bottom - a.y) else {
        return nil
    }
    return (
        CGPoint(x: a.x + t0 * dx, y: a.y + t0 * dy),
        CGPoint(x: a.x + t1 * dx, y: a.y + t1 * dy)
    )
}

// MARK: - AR Subviews (HUD, Notices, Guidance, Alignment, Scrim)

private struct ArHudScrimModifier: ViewModifier {
    let cornerRadius: CGFloat?

    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        let fill = SunThemeColors.ink.opacity(reduceTransparency ? 0.96 : 0.86)
        let border = Color.white.opacity(0.18)
        if let cornerRadius {
            let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            content.background(shape.fill(fill).overlay(shape.strokeBorder(border, lineWidth: 0.75)))
        } else {
            let shape = Capsule(style: .continuous)
            content.background(shape.fill(fill).overlay(shape.strokeBorder(border, lineWidth: 0.75)))
        }
    }
}

private extension View {
    func arHudPillScrim() -> some View {
        modifier(ArHudScrimModifier(cornerRadius: nil))
    }

    func arHudScrim(cornerRadius: CGFloat = 18) -> some View {
        modifier(ArHudScrimModifier(cornerRadius: cornerRadius))
    }
}

private struct ArHudPillView: View {
    let pose: CameraPose
    let sun: SunPosition

    var body: some View {
        let altText = Format.shared.degrees(value: sun.altitude, decimals: 0)
        let azText = Format.shared.degrees(value: sun.azimuth, decimals: 0)
        let dirText = Format.shared.compass(azimuth: sun.azimuth)
        let heading = PoseMath.shared.heading(pose: pose)
        let pitch = PoseMath.shared.pitch(pose: pose)
        let cameraDir = "\(Format.shared.degrees(value: heading, decimals: 0)) \(Format.shared.compass(azimuth: heading))"
        let cameraPitch = Format.shared.degrees(value: pitch, decimals: 0)

        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 1) {
                Text(SunStrings.localized("ar_hud_altitude"))
                    .font(.caption2)
                    .opacity(0.88)
                Text(altText)
                    .font(.caption.weight(.semibold).monospacedDigit())
            }
            Divider().frame(height: 22).background(Color.white.opacity(0.28))
            VStack(alignment: .leading, spacing: 1) {
                Text(SunStrings.localized("ar_hud_azimuth"))
                    .font(.caption2)
                    .opacity(0.88)
                Text("\(azText) \(dirText)")
                    .font(.caption.weight(.semibold).monospacedDigit())
            }
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 12)
        .padding(.vertical, 7)
        .frame(minHeight: 44)
        .arHudPillScrim()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(SunStrings.formatted("ar_hud_description", cameraDir, cameraPitch, altText, "\(azText) \(dirText)"))
    }
}

private struct ArDirectionHintView: View {
    let pose: CameraPose
    let sun: SunPosition
    let verticalFov: Double
    let viewSize: CGSize

    var body: some View {
        let rel = SunGuidance.shared.describe(pose: pose, sunAzimuth: sun.azimuth, sunAltitude: sun.altitude)
        let projection = SkyProjection(
            width: Double(max(viewSize.width, 1)),
            height: Double(max(viewSize.height, 1)),
            verticalFovDegrees: verticalFov
        )
        let pt = projection.project(pose: pose, azimuth: sun.azimuth, altitude: sun.altitude)
        let visible = pt.inFront
            && pt.x >= 20 && pt.x <= Double(viewSize.width) - 20
            && pt.y >= 20 && pt.y <= Double(viewSize.height) - 20

        if !visible {
            Text(SunStrings.relativeSunText(rel))
                .font(.caption.weight(.medium))
                .foregroundStyle(.white)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .arHudPillScrim()
        }
    }
}

private struct ArDrawnSkyNoticeView: View {
    let access: ArCameraAccess
    let onEnableCamera: () -> Void

    var body: some View {
        let key: String.LocalizationValue
        switch access {
        case .blocked: key = "ar_camera_blocked"
        case .noCamera: key = "ar_camera_none"
        case .unavailable: key = "ar_camera_failed"
        default: key = "ar_camera_off"
        }
        let canRequest = access == .needsExplanation || access == .drawnSkyOnly || access == .blocked

        return HStack(spacing: 8) {
            Image(systemName: "sparkles")
                .font(.caption.weight(.semibold))
            Text(SunStrings.localized(key))
                .font(.caption.weight(.medium))
            if canRequest {
                Button(
                    SunStrings.localized(access == .blocked ? "ar_camera_open_settings" : "ar_camera_use"),
                    action: onEnableCamera
                )
                .font(.caption.weight(.bold))
                .foregroundStyle(SunThemeColors.amber)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 14)
        .frame(minHeight: 44)
        .arHudPillScrim()
    }
}

private struct ArBannerNoticeView: View {
    let text: String
    var onDismiss: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundStyle(SunThemeColors.amber)
            Text(text)
                .font(.caption)
                .foregroundStyle(.white)
            if let onDismiss {
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.white.opacity(0.88))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(SunStrings.localized("ar_hide_compass_hint"))
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, onDismiss == nil ? 12 : 2)
        .padding(.vertical, onDismiss == nil ? 8 : 0)
        .arHudScrim(cornerRadius: 16)
    }
}

private struct ArAlignCrosshairView: View {
    let sunUp: Bool

    var body: some View {
        ZStack {
            Circle()
                .strokeBorder(sunUp ? SunThemeColors.amber : .white.opacity(0.55), lineWidth: 2)
                .frame(width: 48, height: 48)
            Rectangle()
                .fill(.white.opacity(0.7))
                .frame(width: 14, height: 1.5)
            Rectangle()
                .fill(.white.opacity(0.7))
                .frame(width: 1.5, height: 14)
        }
    }
}

private struct ArAlignPanelView: View {
    let sunUp: Bool
    let headingOffset: Double
    let feedback: String?
    let onSet: () -> Void
    let onReset: () -> Void
    let onClose: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(SunStrings.localized(sunUp ? "ar_align_instructions" : "ar_align_needs_sun"))
                .font(.caption)
                .foregroundStyle(.white)

            if abs(headingOffset) > 0.2 {
                Text(SunStrings.formatted(
                    "ar_align_correction",
                    EventRowsKt.signedDegrees(value: headingOffset, decimals: 0)
                ))
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.white.opacity(0.88))
            }

            if let feedback {
                Text(feedback)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(SunThemeColors.amber)
            }

            HStack(spacing: 12) {
                Button(SunStrings.localized("ar_align_reset"), action: onReset)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white.opacity(0.9))
                    .frame(minHeight: 44)
                Spacer()
                Button(SunStrings.localized("date_done"), action: onClose)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.white.opacity(0.9))
                    .frame(minHeight: 44)
                Button(SunStrings.localized("ar_align_set"), action: onSet)
                    .font(.caption.weight(.bold))
                    .foregroundStyle(SunThemeColors.amber)
                    .frame(minHeight: 44)
                    .disabled(!sunUp)
            }
        }
        .padding(14)
        .arHudScrim(cornerRadius: 18)
    }
}
