import ARKit
import AVFoundation
import SwiftUI
import UIKit
import ArRulerCore

/// Native ARKit world-tracking controller: horizontal + vertical plane detection, LiDAR scene depth
/// where supported, raycasting (existing plane geometry -> estimated surface), anchor lifecycle,
/// interruption/error recovery, and clean Simulator/unsupported fallback.
@MainActor
public final class ARKitSessionController: NSObject, ARSessionDelegate {
    private static let anchorName = "measurement-point"
    private static let frameIntervalSeconds: TimeInterval = 0.05
    private static let maxAnchors = 128
    private static let freshAnchorGraceSeconds: TimeInterval = 1.0
    private static let placementMessageSeconds: TimeInterval = 2.0
    private static let raycastTargets: [ARRaycastQuery.Target] = [.existingPlaneGeometry, .estimatedPlane]

    public struct CapturePayload: Sendable {
        public let frame: ArFrameSnapshot
        public let jpegData: Data
    }

    public var onFrame: ((ArFrameSnapshot) -> Void)?
    public var onError: ((String) -> Void)?
    public var onPointAdded: (() -> Void)?

    public var mode: MeasurementMode = .distance

    /// The Simulator reports world tracking as supported but never delivers camera frames.
    public var isSupported: Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return ARWorldTrackingConfiguration.isSupported
        #endif
    }

    public lazy var view: UIView = {
        guard isSupported else {
            let placeholder = UIView()
            placeholder.backgroundColor = UIColor(red: 0x10/255, green: 0x15/255, blue: 0x12/255, alpha: 1)
            return placeholder
        }
        let scnView = ARSCNView(frame: .zero)
        scnView.scene = SCNScene()
        scnView.automaticallyUpdatesLighting = false
        scnView.session.delegate = self
        scnView.isAccessibilityElement = false
        return scnView
    }()

    private var sceneView: ARSCNView? { view as? ARSCNView }
    private var scale: CGFloat { view.contentScaleFactor > 0 ? view.contentScaleFactor : 1 }

    private var anchors: [String: ARAnchor] = [:]
    private var anchorOrder: [String] = []
    private var positions: [String: Point3D] = [:]
    private var freshAnchors: [String: Date] = [:]

    private var latestFrame: ARFrame?
    private var latestSize: CGSize = .zero
    private var running = false
    private var interrupted = false
    private var resetNeeded = false
    private var selectedPointIndex: Int?
    private var areaClosed = false
    private var commandMode: MeasurementMode = .distance
    private var lastDelivery: Date?
    private var lastPublished = ArFrameSnapshot()
    private var placementMessageKey: String?
    private var placementMessageArgs: [String] = []
    private var placementMessageUntil: Date?
    private var pendingCapture: ((Result<CapturePayload, Error>) -> Void)?

    public func resume() {
        guard !running else { return }
        guard isSupported, let sceneView else {
            reportError("ar_error_unsupported_arkit")
            return
        }
        if resetNeeded {
            detachAnchors(removeFromSession: false)
            lastPublished = ArFrameSnapshot()
        }
        latestFrame = nil
        interrupted = false

        let config = ARWorldTrackingConfiguration()
        config.planeDetection = [.horizontal, .vertical]
        if ARWorldTrackingConfiguration.supportsFrameSemantics(.smoothedSceneDepth) {
            config.frameSemantics.insert(.smoothedSceneDepth)
        } else if ARWorldTrackingConfiguration.supportsFrameSemantics(.sceneDepth) {
            config.frameSemantics.insert(.sceneDepth)
        }
        sceneView.session.run(config, options: resetNeeded ? [.resetTracking, .removeExistingAnchors] : [])
        resetNeeded = false
        running = true
        publishUnavailable("ar_status_find_surface")
    }

    public func pause() {
        cancelCapture()
        if running {
            sceneView?.session.pause()
        }
        running = false
        latestFrame = nil
    }

    public func requestAddPoint() {
        guard latestFrame != nil, latestSize.width > 0, latestSize.height > 0 else { return }
        addPoint(pixelX: Float(latestSize.width * scale / 2), pixelY: Float(latestSize.height * scale / 2))
    }

    public func requestAddPoint(pixelX: Float, pixelY: Float) {
        guard pixelX.isFinite, pixelY.isFinite else { return }
        addPoint(pixelX: pixelX, pixelY: pixelY)
    }

    private func addPoint(pixelX: Float, pixelY: Float) {
        guard running, let frame = latestFrame, let sceneView else { return }
        syncMode()
        let pixelW = Float(latestSize.width * scale)
        let pixelH = Float(latestSize.height * scale)
        guard isTracking(frame), anchorOrder.allSatisfy({ isAnchorTracked($0, in: frame) }) else {
            showPlacementMessage("ar_place_wait_tracking")
            publish(frame)
            return
        }
        guard (0...pixelW).contains(pixelX), (0...pixelH).contains(pixelY) else { return }
        guard let hit = raycast(pixelX: pixelX, pixelY: pixelY, sceneView: sceneView) else {
            showPlacementMessage("ar_place_no_surface")
            publish(frame)
            return
        }
        guard hit.isFinite else { return }

        // Create anchor first only after checking limits so a failure never erases an existing measurement.
        let isReplacing = selectedPointIndex.map { anchorOrder.indices.contains($0) } ?? false
        if !isReplacing {
            if (mode == .area && areaClosed) || (mode.maximumPoints.map { anchorOrder.count >= $0 } ?? false) {
                detachAnchors()
            }
            if anchorOrder.count >= Self.maxAnchors {
                showPlacementMessage("ar_place_max_points", args: ["\(Self.maxAnchors)"])
                publish(frame)
                return
            }
        }

        var transform = matrix_identity_float4x4
        transform.columns.3 = SIMD4(Float(hit.x), Float(hit.y), Float(hit.z), 1)
        let anchor = ARAnchor(name: Self.anchorName, transform: transform)
        sceneView.session.add(anchor: anchor)
        let id = anchor.identifier.uuidString
        anchors[id] = anchor

        if let replacing = selectedPointIndex, anchorOrder.indices.contains(replacing) {
            removeAnchor(id: anchorOrder[replacing])
            track(id: id, point: hit)
            anchorOrder[replacing] = id
            selectedPointIndex = nil
            placementMessageKey = nil
            onPointAdded?()
            publish(frame)
            return
        }

        track(id: id, point: hit)
        anchorOrder.append(id)
        placementMessageKey = nil
        onPointAdded?()
        publish(frame)
    }

    public func closeArea() {
        guard running, let frame = latestFrame else { return }
        syncMode()
        if mode == .area && !areaClosed && anchorOrder.count >= 3
            && isTracking(frame)
            && anchorOrder.allSatisfy({ isAnchorTracked($0, in: frame) })
            && selectedPointIndex == nil {
            areaClosed = true
            placementMessageKey = nil
        }
        publish(frame)
    }

    public func undo() {
        syncMode()
        selectedPointIndex = nil
        if mode == .area && areaClosed {
            areaClosed = false
        } else if let last = anchorOrder.popLast() {
            removeAnchor(id: last)
        }
        publishNow()
    }

    public func clear() {
        detachAnchors()
        publishNow()
    }

    public func requestSelectPoint(_ index: Int) {
        if anchorOrder.indices.contains(index) {
            selectedPointIndex = index
        }
        publishNow()
    }

    public func requestCancelSelection() {
        selectedPointIndex = nil
        publishNow()
    }

    public func requestCapture(completion: @escaping (Result<CapturePayload, Error>) -> Void) {
        guard running, latestFrame != nil else {
            completion(.failure(NSError(domain: "ARKit", code: 1, userInfo: [NSLocalizedDescriptionKey: "Camera is unavailable"])))
            return
        }
        guard pendingCapture == nil else {
            completion(.failure(NSError(domain: "ARKit", code: 2, userInfo: [NSLocalizedDescriptionKey: "A capture is already pending"])))
            return
        }
        pendingCapture = completion
    }

    public func cancelCapture() {
        if let callback = pendingCapture {
            pendingCapture = nil
            callback(.failure(NSError(domain: "ARKit", code: 3, userInfo: [NSLocalizedDescriptionKey: "Capture cancelled"])))
        }
    }

    // MARK: - ARSessionDelegate

    nonisolated public func session(_ session: ARSession, didUpdate frame: ARFrame) {
        Task { @MainActor [weak self] in
            self?.handleFrame(frame)
        }
    }

    nonisolated public func session(_ session: ARSession, didFailWithError error: Error) {
        let code = (error as? ARError)?.code
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.cancelCapture()
            self.running = false
            self.resetNeeded = true
            self.latestFrame = nil
            self.anchors.removeAll()
            let key: String
            switch code {
            case .unsupportedConfiguration?: key = "ar_error_unsupported_arkit"
            case .sensorUnavailable?, .sensorFailed?: key = "ar_error_camera_unavailable"
            default: key = "ar_error_start_failed"
            }
            self.reportError(key)
        }
    }

    nonisolated public func sessionWasInterrupted(_ session: ARSession) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.interrupted = true
            self.cancelCapture()
            self.publishUnavailable("ar_tracking_camera_busy")
        }
    }

    nonisolated public func sessionInterruptionEnded(_ session: ARSession) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.interrupted = false
            if let frame = self.latestFrame {
                self.publish(frame)
            }
        }
    }

    nonisolated public func sessionShouldAttemptRelocalization(_ session: ARSession) -> Bool {
        true
    }

    // MARK: - Internal helpers

    private func handleFrame(_ frame: ARFrame) {
        guard running else { return }
        latestFrame = frame
        latestSize = view.bounds.size
        if !freshAnchors.isEmpty {
            for anchor in frame.anchors where anchor.name == Self.anchorName {
                freshAnchors.removeValue(forKey: anchor.identifier.uuidString)
            }
        }

        if pendingCapture == nil, let last = lastDelivery, Date().timeIntervalSince(last) < Self.frameIntervalSeconds {
            return
        }
        publish(frame)
    }

    private func raycast(pixelX: Float, pixelY: Float, sceneView: ARSCNView) -> Point3D? {
        guard let frame = sceneView.session.currentFrame, case .normal = frame.camera.trackingState else {
            return nil
        }
        let point = CGPoint(x: CGFloat(pixelX) / scale, y: CGFloat(pixelY) / scale)
        for target in Self.raycastTargets {
            guard let query = sceneView.raycastQuery(from: point, allowing: target, alignment: .any),
                  let hit = sceneView.session.raycast(query).first else {
                continue
            }
            let t = hit.worldTransform.columns.3
            return Point3D(x: Double(t.x), y: Double(t.y), z: Double(t.z))
        }
        return nil
    }

    private func isTracking(_ frame: ARFrame) -> Bool {
        if interrupted { return false }
        if case .normal = frame.camera.trackingState { return true }
        return false
    }

    private func isAnchorTracked(_ id: String, in frame: ARFrame) -> Bool {
        if frame.anchors.contains(where: { $0.identifier.uuidString == id }) {
            return true
        }
        if let added = freshAnchors[id] {
            return Date().timeIntervalSince(added) < Self.freshAnchorGraceSeconds
        }
        return false
    }

    private func syncMode() {
        if commandMode != mode {
            areaClosed = false
            commandMode = mode
        }
    }

    private func publishNow() {
        if running, let frame = latestFrame {
            publish(frame)
            return
        }
        let pts = anchorOrder.compactMap { positions[$0] }
        lastPublished = ArFrameSnapshot(
            points: pts,
            projectedPoints: pts.map { _ in ScreenPoint(x: 0, y: 0, visible: false) },
            target: nil,
            targetScreen: nil,
            tracking: false,
            statusKey: lastPublished.statusKey,
            statusArgs: lastPublished.statusArgs,
            width: lastPublished.width,
            height: lastPublished.height,
            anchorsTracking: false,
            selectedPointIndex: selectedPointIndex,
            mode: mode,
            clipPoints: pts.map { _ in nil },
            targetClipPoint: nil,
            areaClosed: areaClosed
        )
        onFrame?(lastPublished)
    }

    private func publish(_ frame: ARFrame) {
        syncMode()
        lastDelivery = Date()
        let size = view.bounds.size
        guard size.width > 0, size.height > 0, let sceneView else { return }
        let pixelWidth = Int((size.width * scale).rounded())
        let pixelHeight = Int((size.height * scale).rounded())

        let cameraTracking = isTracking(frame)
        let now = Date()
        var trackedAnchorIDs = Set<String>()
        if !anchorOrder.isEmpty {
            trackedAnchorIDs.reserveCapacity(anchorOrder.count)
            for anchor in frame.anchors where anchor.name == Self.anchorName {
                let id = anchor.identifier.uuidString
                trackedAnchorIDs.insert(id)
                if positions[id] != nil {
                    let t = anchor.transform.columns.3
                    positions[id] = Point3D(x: Double(t.x), y: Double(t.y), z: Double(t.z))
                }
            }
        }
        func isTracked(_ id: String) -> Bool {
            if trackedAnchorIDs.contains(id) { return true }
            if let added = freshAnchors[id] {
                return now.timeIntervalSince(added) < Self.freshAnchorGraceSeconds
            }
            return false
        }
        let anchorsTracking = anchorOrder.allSatisfy(isTracked)
        let points = anchorOrder.compactMap { positions[$0] }

        let orientation = view.window?.windowScene?.interfaceOrientation ?? .portrait
        let vpMatrix = frame.camera.projectionMatrix(for: orientation, viewportSize: size, zNear: 0.05, zFar: 100)
            * frame.camera.viewMatrix(for: orientation)
        let c0 = vpMatrix.columns.0
        let c1 = vpMatrix.columns.1
        let c2 = vpMatrix.columns.2
        let c3 = vpMatrix.columns.3
        let viewProjection: [Float] = [
            c0.x, c0.y, c0.z, c0.w,
            c1.x, c1.y, c1.z, c1.w,
            c2.x, c2.y, c2.z, c2.w,
            c3.x, c3.y, c3.z, c3.w,
        ]

        let target = cameraTracking
            ? raycast(pixelX: Float(size.width * scale / 2), pixelY: Float(size.height * scale / 2), sceneView: sceneView)
                .flatMap { $0.isFinite ? $0 : nil }
            : nil

        let clipPoints: [ClipPoint?] = anchorOrder.map { id in
            guard cameraTracking, isTracked(id), let pt = positions[id] else { return nil }
            return clipSpacePoint(pt, matrix: viewProjection)
        }
        let targetClip = target.flatMap { clipSpacePoint($0, matrix: viewProjection) }

        let activeMessageKey: String? = (placementMessageUntil.map { now < $0 } ?? false) ? placementMessageKey : nil
        let statusKey: String
        var statusArgs: [String] = []
        if interrupted {
            statusKey = "ar_tracking_camera_busy"
        } else if !cameraTracking {
            statusKey = trackingStatusKey(frame.camera.trackingState)
        } else if !anchorsTracking {
            statusKey = "ar_status_anchor_lost"
        } else if let activeMessageKey {
            statusKey = activeMessageKey
            statusArgs = placementMessageArgs
        } else if target == nil {
            statusKey = "ar_status_aim_textured"
        } else if let selectedPointIndex {
            statusKey = "ar_status_point_selected"
            statusArgs = ["\(selectedPointIndex + 1)"]
        } else {
            statusKey = "ar_status_surface_found"
        }

        let snapshot = ArFrameSnapshot(
            points: points,
            projectedPoints: clipPoints.map { project($0, width: pixelWidth, height: pixelHeight) },
            target: target,
            targetScreen: targetClip.map { project($0, width: pixelWidth, height: pixelHeight) },
            tracking: cameraTracking,
            statusKey: statusKey,
            statusArgs: statusArgs,
            width: pixelWidth,
            height: pixelHeight,
            anchorsTracking: anchorsTracking,
            selectedPointIndex: selectedPointIndex,
            mode: mode,
            clipPoints: clipPoints,
            targetClipPoint: targetClip,
            areaClosed: areaClosed
        )

        if let callback = pendingCapture {
            pendingCapture = nil
            if cameraTracking && anchorsTracking && selectedPointIndex == nil,
               let data = sceneView.snapshot().jpegData(compressionQuality: 0.92), !data.isEmpty {
                callback(.success(CapturePayload(frame: snapshot, jpegData: data)))
            } else {
                callback(.failure(NSError(domain: "ARKit", code: 4, userInfo: [NSLocalizedDescriptionKey: "Could not capture the camera"])))
            }
        }

        lastPublished = snapshot
        onFrame?(snapshot)
    }

    private func project(_ clip: ClipPoint?, width: Int, height: Int) -> ScreenPoint {
        guard let clip, let vp = projectToViewport(clip, width: width, height: height) else {
            return ScreenPoint(x: 0, y: 0, visible: false)
        }
        return ScreenPoint(x: Float(vp.x), y: Float(vp.y), visible: true)
    }

    private func track(id: String, point: Point3D) {
        positions[id] = point
        freshAnchors[id] = Date()
    }

    private func removeAnchor(id: String) {
        positions.removeValue(forKey: id)
        freshAnchors.removeValue(forKey: id)
        if let anchor = anchors.removeValue(forKey: id) {
            sceneView?.session.remove(anchor: anchor)
        }
    }

    private func detachAnchors(removeFromSession: Bool = true) {
        if removeFromSession {
            for id in anchorOrder {
                if let anchor = anchors[id] {
                    sceneView?.session.remove(anchor: anchor)
                }
            }
        }
        anchors.removeAll()
        anchorOrder.removeAll()
        positions.removeAll()
        freshAnchors.removeAll()
        selectedPointIndex = nil
        areaClosed = false
        placementMessageKey = nil
    }

    private func showPlacementMessage(_ key: String, args: [String] = []) {
        placementMessageKey = key
        placementMessageArgs = args
        placementMessageUntil = Date().addingTimeInterval(Self.placementMessageSeconds)
    }

    private func trackingStatusKey(_ state: ARCamera.TrackingState) -> String {
        switch state {
        case .limited(.excessiveMotion): return "ar_tracking_motion"
        case .limited(.insufficientFeatures): return "ar_tracking_features"
        default: return "ar_status_find_surface"
        }
    }

    private func publishUnavailable(_ key: String) {
        lastPublished = ArFrameSnapshot(
            points: lastPublished.points,
            projectedPoints: lastPublished.projectedPoints.map { ScreenPoint(x: $0.x, y: $0.y, visible: false) },
            target: nil,
            targetScreen: nil,
            tracking: false,
            statusKey: key,
            width: lastPublished.width,
            height: lastPublished.height,
            anchorsTracking: false,
            selectedPointIndex: lastPublished.selectedPointIndex,
            mode: lastPublished.mode,
            clipPoints: Array(repeating: nil, count: lastPublished.points.count),
            targetClipPoint: nil,
            areaClosed: lastPublished.areaClosed
        )
        onFrame?(lastPublished)
    }

    private func reportError(_ key: String) {
        publishUnavailable(key)
        onError?(key)
    }
}

/// SwiftUI wrapper around `ARKitSessionController.view`.
public struct ARCameraViewRepresentable: UIViewRepresentable {
    public let controller: ARKitSessionController

    public init(controller: ARKitSessionController) {
        self.controller = controller
    }

    public func makeUIView(context: Context) -> UIView {
        controller.view
    }

    public func updateUIView(_ uiView: UIView, context: Context) {}
}
