import ARKit
import AVFoundation
import os
import SwiftUI
import UIKit
import ArRulerCore

/// Native ARKit world-tracking controller: horizontal + vertical plane detection, LiDAR scene depth
/// where supported, raycasting (existing plane geometry -> estimated surface), anchor lifecycle,
/// interruption/error recovery, and clean Simulator/unsupported fallback.
@MainActor
public final class ARKitSessionController: NSObject, ARSessionDelegate {
    private static let anchorName = "measurement-point"
    private static let frameIntervalSeconds: TimeInterval = 0.016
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
    public var unit: DistanceUnit = .meters {
        didSet {
            guard unit != oldValue, running, let frame = latestFrame else { return }
            syncSceneGeometry(frame: frame)
        }
    }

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
        scnView.scene.rootNode.addChildNode(sceneRenderer.rootNode)
        return scnView
    }()

    private var sceneView: ARSCNView? { view as? ARSCNView }
    private var scale: CGFloat { view.contentScaleFactor > 0 ? view.contentScaleFactor : 1 }
    private let sceneRenderer = MeasurementSceneRenderer()

    private var anchors: [String: ARAnchor] = [:]
    private var anchorOrder: [String] = []
    private var positions: [String: Point3D] = [:]
    private var freshAnchors: [String: Date] = [:]

    private var clearedAnchors: [String: ARAnchor] = [:]
    private var clearedAnchorOrder: [String] = []
    private var clearedPositions: [String: Point3D] = [:]
    private var clearedAreaClosed = false
    private var clearedMode: MeasurementMode?

    private var latestFrame: ARFrame?
    private var lastCameraPosition: SIMD3<Float>?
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
    private let frameDispatchInFlight = OSAllocatedUnfairLock(initialState: false)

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
        guard let hit = raycast(pixelX: pixelX, pixelY: pixelY, frame: frame, sceneView: sceneView) else {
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
        discardCleared()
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
        discardCleared()
        selectedPointIndex = nil
        if mode == .area && areaClosed {
            areaClosed = false
        } else if let last = anchorOrder.popLast() {
            removeAnchor(id: last)
        }
        publishNow()
    }

    public func clear() {
        syncMode()
        discardCleared()
        if !anchorOrder.isEmpty {
            clearedAnchors = anchors
            clearedAnchorOrder = anchorOrder
            clearedPositions = positions
            clearedAreaClosed = areaClosed
            clearedMode = mode
        }
        detachAnchors(clearStash: false)
        publishNow()
    }

    public func restoreCleared() {
        syncMode()
        guard anchorOrder.isEmpty, !clearedAnchorOrder.isEmpty, clearedMode == mode else { return }
        for id in clearedAnchorOrder {
            if let anchor = clearedAnchors[id] {
                sceneView?.session.add(anchor: anchor)
                anchors[id] = anchor
                freshAnchors[id] = Date()
            }
        }
        anchorOrder = clearedAnchorOrder
        positions = clearedPositions
        areaClosed = clearedAreaClosed
        selectedPointIndex = nil
        placementMessageKey = nil
        discardCleared()
        publishNow()
    }

    private func discardCleared() {
        clearedAnchors.removeAll()
        clearedAnchorOrder.removeAll()
        clearedPositions.removeAll()
        clearedAreaClosed = false
        clearedMode = nil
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
        let shouldDispatch = frameDispatchInFlight.withLock { inFlight -> Bool in
            if inFlight { return false }
            inFlight = true
            return true
        }
        guard shouldDispatch else { return }
        Task { @MainActor [weak self] in
            defer {
                self?.frameDispatchInFlight.withLock { $0 = false }
            }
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
            syncSceneGeometry(frame: frame)
            return
        }
        publish(frame)
    }

    private func syncSceneGeometry(frame: ARFrame) {
        guard let sceneView else { return }
        syncMode()
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return }
        let cameraTracking = isTracking(frame)
        let now = Date()
        let trackedAnchorIDs = updateAnchorPositions(from: frame)
        let anchorsTracking = areAnchorsTracked(trackedAnchorIDs: trackedAnchorIDs, now: now)
        let points = anchorOrder.compactMap { positions[$0] }
        let target = cameraTracking
            ? raycast(pixelX: Float(size.width * scale / 2), pixelY: Float(size.height * scale / 2), frame: frame, sceneView: sceneView)
                .flatMap { $0.isFinite ? $0 : nil }
            : nil
        let cameraPos = Self.cameraPosition(from: frame)
        lastCameraPosition = cameraPos
        sceneRenderer.update(
            mode: mode,
            unit: unit,
            points: points,
            target: target,
            selectedPointIndex: selectedPointIndex,
            areaClosed: areaClosed,
            tracking: cameraTracking && anchorsTracking,
            cameraPosition: cameraPos
        )
    }

    private static func cameraPosition(from frame: ARFrame) -> SIMD3<Float> {
        let t = frame.camera.transform.columns.3
        return SIMD3<Float>(t.x, t.y, t.z)
    }

    private func updateAnchorPositions(from frame: ARFrame) -> Set<String> {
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
        return trackedAnchorIDs
    }

    private func areAnchorsTracked(trackedAnchorIDs: Set<String>, now: Date) -> Bool {
        anchorOrder.allSatisfy { id in
            if trackedAnchorIDs.contains(id) { return true }
            if let added = freshAnchors[id] {
                return now.timeIntervalSince(added) < Self.freshAnchorGraceSeconds
            }
            return false
        }
    }

    private func raycast(pixelX: Float, pixelY: Float, frame: ARFrame, sceneView: ARSCNView) -> Point3D? {
        guard case .normal = frame.camera.trackingState else {
            return nil
        }
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return nil }
        let orientation = view.window?.windowScene?.interfaceOrientation ?? .portrait
        let viewPoint = CGPoint(x: CGFloat(pixelX) / scale, y: CGFloat(pixelY) / scale)
        let normalizedViewPoint = CGPoint(x: viewPoint.x / size.width, y: viewPoint.y / size.height)
        let imagePoint = normalizedViewPoint.applying(frame.displayTransform(for: orientation, viewportSize: size).inverted())
        for target in Self.raycastTargets {
            let query = frame.raycastQuery(from: imagePoint, allowing: target, alignment: .any)
            guard let hit = sceneView.session.raycast(query).first else {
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
        let trackedAnchorIDs = updateAnchorPositions(from: frame)
        func isTracked(_ id: String) -> Bool {
            if trackedAnchorIDs.contains(id) { return true }
            if let added = freshAnchors[id] {
                return now.timeIntervalSince(added) < Self.freshAnchorGraceSeconds
            }
            return false
        }
        let anchorsTracking = areAnchorsTracked(trackedAnchorIDs: trackedAnchorIDs, now: now)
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
            ? raycast(pixelX: Float(size.width * scale / 2), pixelY: Float(size.height * scale / 2), frame: frame, sceneView: sceneView)
                .flatMap { $0.isFinite ? $0 : nil }
            : nil

        let cameraPos = Self.cameraPosition(from: frame)
        lastCameraPosition = cameraPos
        sceneRenderer.update(
            mode: mode,
            unit: unit,
            points: points,
            target: target,
            selectedPointIndex: selectedPointIndex,
            areaClosed: areaClosed,
            tracking: cameraTracking && anchorsTracking,
            cameraPosition: cameraPos
        )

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
            if cameraTracking && anchorsTracking && selectedPointIndex == nil {
                sceneRenderer.rootNode.isHidden = true
                let data = sceneView.snapshot().jpegData(compressionQuality: 0.92)
                sceneRenderer.rootNode.isHidden = false
                if let data, !data.isEmpty {
                    callback(.success(CapturePayload(frame: snapshot, jpegData: data)))
                } else {
                    callback(.failure(NSError(domain: "ARKit", code: 4, userInfo: [NSLocalizedDescriptionKey: "Could not capture the camera"])))
                }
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

    private func detachAnchors(removeFromSession: Bool = true, clearStash: Bool = true) {
        if clearStash { discardCleared() }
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
        sceneRenderer.clear()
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
        sceneRenderer.update(
            mode: lastPublished.mode ?? mode,
            unit: unit,
            points: lastPublished.points,
            target: nil,
            selectedPointIndex: lastPublished.selectedPointIndex,
            areaClosed: lastPublished.areaClosed,
            tracking: false,
            cameraPosition: lastCameraPosition
        )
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

/// Renders placed measurement dots, solid/preview segment cylinders, selection/close rings,
/// area fill polygons, and billboarded distance/badge labels directly inside `ARSCNView.scene`
/// so all 3D geometry and typography lock to the exact same GPU render pass as the camera feed.
@MainActor
private final class MeasurementSceneRenderer {
    let rootNode = SCNNode()

    private let fillNode = SCNNode()
    private let segmentsNode = SCNNode()
    private let previewSegmentsNode = SCNNode()
    private let pointsNode = SCNNode()
    private let staticLabelsNode = SCNNode()
    private let previewLabelsNode = SCNNode()

    private let limeColor = UIColor(red: 0xD3 / 255.0, green: 0xF8 / 255.0, blue: 0x8B / 255.0, alpha: 1.0)
    private let mutedColor = UIColor(red: 0xB2 / 255.0, green: 0xBD / 255.0, blue: 0xB5 / 255.0, alpha: 1.0)
    private let inkColor = UIColor(red: 0x10 / 255.0, green: 0x15 / 255.0, blue: 0x12 / 255.0, alpha: 1.0)

    private let inkMaterial: SCNMaterial
    private let limeMaterial: SCNMaterial
    private let mutedMaterial: SCNMaterial
    private let limePreviewMaterial: SCNMaterial
    private let mutedPreviewMaterial: SCNMaterial
    private let limeFillOpenMaterial: SCNMaterial
    private let limeFillClosedMaterial: SCNMaterial
    private let mutedFillOpenMaterial: SCNMaterial
    private let mutedFillClosedMaterial: SCNMaterial

    private let outerDotGeometry: SCNSphere
    private let innerDotGeometry: SCNSphere
    private let selectionRingGeometry: SCNTorus
    private let closeRingGeometry: SCNTorus

    private struct StaticKey: Equatable {
        let mode: MeasurementMode
        let unit: DistanceUnit
        let points: [Point3D]
        let selectedPointIndex: Int?
        let replacing: Bool
        let areaClosed: Bool
        let tracking: Bool
        let canCloseArea: Bool
    }

    private struct LabelStyleKey: Hashable {
        let text: String
        let isHighlighted: Bool
        let isPreview: Bool
        let isBadge: Bool
    }

    private struct CachedLabel {
        let image: UIImage
        let aspectRatio: CGFloat
    }

    private struct LabelEntry {
        let key: LabelStyleKey
        let position: SIMD3<Float>
    }

    private final class LabelNodeHandle {
        let node: SCNNode
        let plane: SCNPlane
        let material: SCNMaterial
        let isBadge: Bool
        var key: LabelStyleKey

        init(key: LabelStyleKey, cached: CachedLabel) {
            self.key = key
            self.isBadge = key.isBadge

            let mat = SCNMaterial()
            mat.lightingModel = .constant
            mat.diffuse.contents = cached.image
            mat.isDoubleSided = true
            mat.readsFromDepthBuffer = false
            mat.writesToDepthBuffer = false
            self.material = mat

            let plane = SCNPlane(width: cached.aspectRatio, height: 1.0)
            plane.firstMaterial = mat
            self.plane = plane

            let node = SCNNode(geometry: plane)
            node.renderingOrder = 20
            let billboard = SCNBillboardConstraint()
            billboard.freeAxes = .all
            node.constraints = [billboard]
            self.node = node
        }

        func update(key: LabelStyleKey, cached: CachedLabel) {
            guard self.key != key else { return }
            self.key = key
            plane.width = cached.aspectRatio
            plane.height = 1.0
            material.diffuse.contents = cached.image
        }
    }

    private var lastStaticKey: StaticKey?
    private var labelCache: [LabelStyleKey: CachedLabel] = [:]
    private var staticLabelHandles: [LabelNodeHandle] = []
    private var previewLabelHandles: [LabelNodeHandle] = []

    init() {
        inkMaterial = Self.makeUnlitMaterial(color: inkColor)
        limeMaterial = Self.makeUnlitMaterial(color: limeColor)
        mutedMaterial = Self.makeUnlitMaterial(color: mutedColor)
        limePreviewMaterial = Self.makeUnlitMaterial(color: limeColor.withAlphaComponent(0.78))
        mutedPreviewMaterial = Self.makeUnlitMaterial(color: mutedColor.withAlphaComponent(0.78))
        limeFillOpenMaterial = Self.makeUnlitMaterial(color: limeColor.withAlphaComponent(0.16), doubleSided: true)
        limeFillClosedMaterial = Self.makeUnlitMaterial(color: limeColor.withAlphaComponent(0.24), doubleSided: true)
        mutedFillOpenMaterial = Self.makeUnlitMaterial(color: mutedColor.withAlphaComponent(0.14), doubleSided: true)
        mutedFillClosedMaterial = Self.makeUnlitMaterial(color: mutedColor.withAlphaComponent(0.20), doubleSided: true)

        outerDotGeometry = SCNSphere(radius: 0.009)
        outerDotGeometry.segmentCount = 16
        outerDotGeometry.firstMaterial = inkMaterial

        innerDotGeometry = SCNSphere(radius: 0.006)
        innerDotGeometry.segmentCount = 16

        selectionRingGeometry = SCNTorus(ringRadius: 0.017, pipeRadius: 0.0018)
        selectionRingGeometry.ringSegmentCount = 24
        selectionRingGeometry.pipeSegmentCount = 8

        closeRingGeometry = SCNTorus(ringRadius: 0.022, pipeRadius: 0.0020)
        closeRingGeometry.ringSegmentCount = 28
        closeRingGeometry.pipeSegmentCount = 8

        fillNode.renderingOrder = 5
        segmentsNode.renderingOrder = 10
        previewSegmentsNode.renderingOrder = 10
        pointsNode.renderingOrder = 11
        staticLabelsNode.renderingOrder = 20
        previewLabelsNode.renderingOrder = 20

        rootNode.addChildNode(fillNode)
        rootNode.addChildNode(segmentsNode)
        rootNode.addChildNode(previewSegmentsNode)
        rootNode.addChildNode(pointsNode)
        rootNode.addChildNode(staticLabelsNode)
        rootNode.addChildNode(previewLabelsNode)
    }

    func clear() {
        SCNTransaction.begin()
        SCNTransaction.disableActions = true
        fillNode.geometry = nil
        segmentsNode.childNodes.forEach { $0.removeFromParentNode() }
        previewSegmentsNode.childNodes.forEach { $0.removeFromParentNode() }
        pointsNode.childNodes.forEach { $0.removeFromParentNode() }
        staticLabelsNode.childNodes.forEach { $0.removeFromParentNode() }
        previewLabelsNode.childNodes.forEach { $0.removeFromParentNode() }
        staticLabelHandles.removeAll()
        previewLabelHandles.removeAll()
        lastStaticKey = nil
        SCNTransaction.commit()
    }

    func update(
        mode: MeasurementMode,
        unit: DistanceUnit,
        points: [Point3D],
        target: Point3D?,
        selectedPointIndex: Int?,
        areaClosed: Bool,
        tracking: Bool,
        cameraPosition: SIMD3<Float>?
    ) {
        SCNTransaction.begin()
        SCNTransaction.disableActions = true
        defer { SCNTransaction.commit() }

        guard !points.isEmpty else {
            if lastStaticKey != nil || fillNode.geometry != nil || !previewSegmentsNode.childNodes.isEmpty || !previewLabelHandles.isEmpty {
                fillNode.geometry = nil
                segmentsNode.childNodes.forEach { $0.removeFromParentNode() }
                previewSegmentsNode.childNodes.forEach { $0.removeFromParentNode() }
                pointsNode.childNodes.forEach { $0.removeFromParentNode() }
                staticLabelsNode.childNodes.forEach { $0.removeFromParentNode() }
                previewLabelsNode.childNodes.forEach { $0.removeFromParentNode() }
                staticLabelHandles.removeAll()
                previewLabelHandles.removeAll()
                lastStaticKey = nil
            }
            return
        }

        let solidMat = tracking ? limeMaterial : mutedMaterial
        let previewMat = tracking ? limePreviewMaterial : mutedPreviewMaterial
        let fillMat: SCNMaterial = {
            if tracking {
                return areaClosed ? limeFillClosedMaterial : limeFillOpenMaterial
            } else {
                return areaClosed ? mutedFillClosedMaterial : mutedFillOpenMaterial
            }
        }()

        let selected = selectedPointIndex.flatMap { points.indices.contains($0) ? $0 : nil }
        let canCloseArea = mode == .area && !areaClosed && points.count >= 3 && selected == nil
        let replacing = selected != nil && target != nil
        var effectivePoints = points
        if replacing, let sel = selected, let tgt = target {
            effectivePoints[sel] = tgt
        }

        let complete =
            (mode == .distance && points.count % 2 == 0)
            || (mode == .area && areaClosed)
            || (mode.maximumPoints.map { points.count >= $0 } ?? false)
        let appending = selected == nil && target != nil && !points.isEmpty && !complete

        // Rebuild placed dots, solid segments, badges, and solid segment labels only when static state changes.
        let staticKey = StaticKey(
            mode: mode,
            unit: unit,
            points: points,
            selectedPointIndex: selected,
            replacing: replacing,
            areaClosed: areaClosed,
            tracking: tracking,
            canCloseArea: canCloseArea
        )
        if staticKey != lastStaticKey {
            lastStaticKey = staticKey
            rebuildPoints(
                points: points,
                selected: selected,
                canCloseArea: canCloseArea,
                material: solidMat
            )
            rebuildSolidSegments(
                mode: mode,
                points: points,
                areaClosed: areaClosed,
                replacingSelected: replacing ? selected : nil,
                material: solidMat
            )
            rebuildStaticLabels(
                mode: mode,
                unit: unit,
                points: points,
                selected: selected,
                replacingSelected: replacing ? selected : nil,
                tracking: tracking
            )
        }

        // Update preview/moving segments & preview distance labels every frame.
        previewSegmentsNode.childNodes.forEach { $0.removeFromParentNode() }
        var previewLabelEntries: [LabelEntry] = []
        if replacing, let sel = selected {
            let step = (mode == .distance) ? 2 : 1
            var index = 0
            while index < points.count - 1 {
                if sel == index || sel == index + 1 {
                    let a = effectivePoints[index]
                    let b = effectivePoints[index + 1]
                    addCylinder(
                        from: a,
                        to: b,
                        radius: 0.0020,
                        material: previewMat,
                        to: previewSegmentsNode
                    )
                    if mode == .distance || mode == .path {
                        let dist = distance3D(a, b)
                        if dist.isFinite, dist > 0.0005 {
                            previewLabelEntries.append(
                                LabelEntry(
                                    key: LabelStyleKey(
                                        text: formatDistance(dist, unit: unit),
                                        isHighlighted: tracking,
                                        isPreview: true,
                                        isBadge: false
                                    ),
                                    position: Self.midpoint(a, b)
                                )
                            )
                        }
                    }
                }
                index += step
            }
            if mode == .area && points.count >= 3 && (sel == 0 || sel == points.count - 1) {
                addCylinder(
                    from: effectivePoints[points.count - 1],
                    to: effectivePoints[0],
                    radius: 0.0020,
                    material: previewMat,
                    to: previewSegmentsNode
                )
            }
        } else {
            if mode == .area && points.count >= 3 && !areaClosed && !appending {
                addCylinder(
                    from: points[points.count - 1],
                    to: points[0],
                    radius: 0.0018,
                    material: previewMat,
                    to: previewSegmentsNode
                )
            }
            if appending, let tgt = target {
                let start = points[points.count - 1]
                addCylinder(
                    from: start,
                    to: tgt,
                    radius: 0.0018,
                    material: previewMat,
                    to: previewSegmentsNode
                )
                if mode == .distance || mode == .path {
                    let dist = distance3D(start, tgt)
                    if dist.isFinite, dist > 0.0005 {
                        previewLabelEntries.append(
                            LabelEntry(
                                key: LabelStyleKey(
                                    text: formatDistance(dist, unit: unit),
                                    isHighlighted: tracking,
                                    isPreview: true,
                                    isBadge: false
                                ),
                                position: Self.midpoint(start, tgt)
                            )
                        )
                    }
                }
                if mode == .area && points.count >= 2 {
                    addCylinder(
                        from: tgt,
                        to: points[0],
                        radius: 0.0018,
                        material: previewMat,
                        to: previewSegmentsNode
                    )
                }
                effectivePoints.append(tgt)
            }
        }

        syncLabelHandles(
            entries: previewLabelEntries,
            handles: &previewLabelHandles,
            parent: previewLabelsNode
        )

        updateLabelScales(cameraPosition: cameraPosition)

        // Update area fill mesh.
        if mode == .area && effectivePoints.count >= 3 {
            fillNode.geometry = makePolygonGeometry(points: effectivePoints, material: fillMat)
        } else {
            fillNode.geometry = nil
        }
    }

    private func rebuildPoints(
        points: [Point3D],
        selected: Int?,
        canCloseArea: Bool,
        material: SCNMaterial
    ) {
        pointsNode.childNodes.forEach { $0.removeFromParentNode() }
        innerDotGeometry.firstMaterial = material
        selectionRingGeometry.firstMaterial = material
        closeRingGeometry.firstMaterial = material

        for (index, pt) in points.enumerated() {
            let holder = SCNNode()
            holder.simdPosition = SIMD3(Float(pt.x), Float(pt.y), Float(pt.z))

            let outer = SCNNode(geometry: outerDotGeometry)
            outer.renderingOrder = 11
            holder.addChildNode(outer)

            let inner = SCNNode(geometry: innerDotGeometry)
            inner.renderingOrder = 12
            holder.addChildNode(inner)

            if index == 0 && canCloseArea {
                holder.addChildNode(makeBillboardRing(geometry: closeRingGeometry))
            }
            if selected == index {
                holder.addChildNode(makeBillboardRing(geometry: selectionRingGeometry))
            }
            pointsNode.addChildNode(holder)
        }
    }

    private func rebuildSolidSegments(
        mode: MeasurementMode,
        points: [Point3D],
        areaClosed: Bool,
        replacingSelected: Int?,
        material: SCNMaterial
    ) {
        segmentsNode.childNodes.forEach { $0.removeFromParentNode() }
        let step = (mode == .distance) ? 2 : 1
        var index = 0
        while index < points.count - 1 {
            let skip = replacingSelected.map { $0 == index || $0 == index + 1 } ?? false
            if !skip {
                addCylinder(
                    from: points[index],
                    to: points[index + 1],
                    radius: 0.0028,
                    material: material,
                    to: segmentsNode
                )
            }
            index += step
        }
        if mode == .area && points.count >= 3 && areaClosed {
            let skip = replacingSelected.map { $0 == 0 || $0 == points.count - 1 } ?? false
            if !skip {
                addCylinder(
                    from: points[points.count - 1],
                    to: points[0],
                    radius: 0.0028,
                    material: material,
                    to: segmentsNode
                )
            }
        }
    }

    private func addCylinder(
        from a: Point3D,
        to b: Point3D,
        radius: CGFloat,
        material: SCNMaterial,
        to parent: SCNNode
    ) {
        let start = SIMD3<Float>(Float(a.x), Float(a.y), Float(a.z))
        let end = SIMD3<Float>(Float(b.x), Float(b.y), Float(b.z))
        let delta = end - start
        let length = simd_length(delta)
        guard length.isFinite, length > 0.0005 else { return }

        let cylinder = SCNCylinder(radius: radius, height: CGFloat(length))
        cylinder.radialSegmentCount = 12
        cylinder.firstMaterial = material

        let node = SCNNode(geometry: cylinder)
        node.renderingOrder = 10
        node.simdPosition = (start + end) * 0.5
        let dir = delta / length
        let up = SIMD3<Float>(0, 1, 0)
        if simd_dot(up, dir) < -0.9999 {
            node.simdOrientation = simd_quatf(angle: .pi, axis: SIMD3<Float>(1, 0, 0))
        } else {
            node.simdOrientation = simd_quatf(from: up, to: dir)
        }
        parent.addChildNode(node)
    }

    private func makeBillboardRing(geometry: SCNGeometry) -> SCNNode {
        let billboard = SCNNode()
        let constraint = SCNBillboardConstraint()
        constraint.freeAxes = .all
        billboard.constraints = [constraint]

        let ring = SCNNode(geometry: geometry)
        ring.eulerAngles.x = .pi / 2
        ring.renderingOrder = 12
        billboard.addChildNode(ring)
        return billboard
    }

    private func makePolygonGeometry(points: [Point3D], material: SCNMaterial) -> SCNGeometry? {
        guard points.count >= 3 else { return nil }
        let vertices = points.map { SCNVector3(Float($0.x), Float($0.y), Float($0.z)) }
        var indices: [Int32] = []
        indices.reserveCapacity((points.count - 2) * 3)
        for i in 1..<(points.count - 1) {
            indices.append(0)
            indices.append(Int32(i))
            indices.append(Int32(i + 1))
        }
        let source = SCNGeometrySource(vertices: vertices)
        let element = SCNGeometryElement(indices: indices, primitiveType: .triangles)
        let geometry = SCNGeometry(sources: [source], elements: [element])
        geometry.firstMaterial = material
        return geometry
    }

    private static func makeUnlitMaterial(color: UIColor, doubleSided: Bool = false) -> SCNMaterial {
        let mat = SCNMaterial()
        mat.lightingModel = .constant
        mat.diffuse.contents = color
        mat.isDoubleSided = doubleSided
        mat.readsFromDepthBuffer = false
        mat.writesToDepthBuffer = false
        return mat
    }

    private func rebuildStaticLabels(
        mode: MeasurementMode,
        unit: DistanceUnit,
        points: [Point3D],
        selected: Int?,
        replacingSelected: Int?,
        tracking: Bool
    ) {
        var entries: [LabelEntry] = []
        entries.reserveCapacity(points.count * 2)

        for (index, pt) in points.enumerated() {
            let pos = SIMD3<Float>(Float(pt.x), Float(pt.y), Float(pt.z)) + SIMD3<Float>(0, 0.022, 0)
            entries.append(
                LabelEntry(
                    key: LabelStyleKey(
                        text: "\(index + 1)",
                        isHighlighted: selected == index,
                        isPreview: false,
                        isBadge: true
                    ),
                    position: pos
                )
            )
        }

        if mode == .distance || mode == .path {
            let step = (mode == .distance) ? 2 : 1
            var index = 0
            while index < points.count - 1 {
                let skip = replacingSelected.map { $0 == index || $0 == index + 1 } ?? false
                if !skip {
                    let a = points[index]
                    let b = points[index + 1]
                    let dist = distance3D(a, b)
                    if dist.isFinite, dist > 0.0005 {
                        entries.append(
                            LabelEntry(
                                key: LabelStyleKey(
                                    text: formatDistance(dist, unit: unit),
                                    isHighlighted: tracking,
                                    isPreview: false,
                                    isBadge: false
                                ),
                                position: Self.midpoint(a, b)
                            )
                        )
                    }
                }
                index += step
            }
        }

        syncLabelHandles(entries: entries, handles: &staticLabelHandles, parent: staticLabelsNode)
    }

    private func syncLabelHandles(
        entries: [LabelEntry],
        handles: inout [LabelNodeHandle],
        parent: SCNNode
    ) {
        for (index, entry) in entries.enumerated() {
            let cached = cachedLabel(for: entry.key)
            if index < handles.count, handles[index].isBadge == entry.key.isBadge {
                handles[index].update(key: entry.key, cached: cached)
                handles[index].node.simdPosition = entry.position
            } else {
                let handle = LabelNodeHandle(key: entry.key, cached: cached)
                handle.node.simdPosition = entry.position
                if index < handles.count {
                    handles[index].node.removeFromParentNode()
                    handles[index] = handle
                } else {
                    handles.append(handle)
                }
                parent.addChildNode(handle.node)
            }
        }
        while handles.count > entries.count {
            handles.removeLast().node.removeFromParentNode()
        }
    }

    private func updateLabelScales(cameraPosition: SIMD3<Float>?) {
        let defaultScale: Float = 0.036
        func apply(to handles: [LabelNodeHandle]) {
            for handle in handles {
                let base: Float
                if let cameraPosition {
                    let dist = simd_length(handle.node.simdPosition - cameraPosition)
                    base = min(max(dist * 0.045, 0.015), 0.14)
                } else {
                    base = defaultScale
                }
                let s = handle.isBadge ? base * 0.72 : base
                handle.node.simdScale = SIMD3<Float>(repeating: s)
            }
        }
        apply(to: staticLabelHandles)
        apply(to: previewLabelHandles)
    }

    private func cachedLabel(for key: LabelStyleKey) -> CachedLabel {
        if let existing = labelCache[key] {
            return existing
        }
        if labelCache.count > 128 {
            labelCache.removeAll(keepingCapacity: true)
        }
        let image = makeLabelImage(
            text: key.text,
            isHighlighted: key.isHighlighted,
            isPreview: key.isPreview,
            isBadge: key.isBadge
        )
        let size = image.size
        let aspect = size.height > 0 ? max(size.width / size.height, 1.0) : 1.0
        let cached = CachedLabel(image: image, aspectRatio: aspect)
        labelCache[key] = cached
        return cached
    }

    private func makeLabelImage(
        text: String,
        isHighlighted: Bool,
        isPreview: Bool,
        isBadge: Bool
    ) -> UIImage {
        let font: UIFont = isBadge
            ? .monospacedDigitSystemFont(ofSize: 13, weight: .bold)
            : .monospacedDigitSystemFont(ofSize: 15, weight: .semibold)
        let textColor: UIColor = {
            if isBadge {
                return isHighlighted ? inkColor : .white
            }
            return isHighlighted ? limeColor : .white.withAlphaComponent(0.92)
        }()

        let attrs: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: textColor,
        ]
        let textSize = (text as NSString).size(withAttributes: attrs)
        let horizontalPadding: CGFloat = isBadge ? 7 : 11
        let verticalPadding: CGFloat = isBadge ? 4 : 6
        let height = ceil(textSize.height + verticalPadding * 2)
        let width = isBadge
            ? max(height, ceil(textSize.width + horizontalPadding * 2))
            : max(height * 1.4, ceil(textSize.width + horizontalPadding * 2))
        let canvasSize = CGSize(width: width, height: height)

        let format = UIGraphicsImageRendererFormat()
        format.scale = 3.0
        format.opaque = false
        return UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            let rect = CGRect(origin: .zero, size: canvasSize).insetBy(dx: 1, dy: 1)
            let path = UIBezierPath(roundedRect: rect, cornerRadius: rect.height / 2)

            let fillColor: UIColor = {
                if isBadge {
                    return isHighlighted ? limeColor : inkColor.withAlphaComponent(0.86)
                }
                return inkColor.withAlphaComponent(isPreview ? 0.78 : 0.88)
            }()
            fillColor.setFill()
            path.fill()

            let strokeColor: UIColor = {
                if isBadge {
                    return isHighlighted ? inkColor.withAlphaComponent(0.35) : UIColor.white.withAlphaComponent(0.34)
                }
                return isHighlighted
                    ? limeColor.withAlphaComponent(isPreview ? 0.55 : 0.38)
                    : UIColor.white.withAlphaComponent(0.24)
            }()
            strokeColor.setStroke()
            path.lineWidth = isPreview ? 1.25 : 1.0
            path.stroke()

            let textOrigin = CGPoint(
                x: (canvasSize.width - textSize.width) / 2,
                y: (canvasSize.height - textSize.height) / 2
            )
            (text as NSString).draw(at: textOrigin, withAttributes: attrs)
        }
    }

    private static func midpoint(_ a: Point3D, _ b: Point3D) -> SIMD3<Float> {
        SIMD3<Float>(
            Float((a.x + b.x) * 0.5),
            Float((a.y + b.y) * 0.5),
            Float((a.z + b.z) * 0.5)
        )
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
