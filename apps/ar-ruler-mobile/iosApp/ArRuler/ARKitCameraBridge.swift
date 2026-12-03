import ARKit
import ArRulerUi
import UIKit

/// The ARKit side of the Kotlin `ArKitSession`: the camera view, world tracking, raycasts,
/// anchors and snapshots. Measurement logic stays in Kotlin. ARKit calls the session delegate on
/// the main queue, so everything here runs on the main thread.
///
/// Screen coordinates crossing the bridge are the camera view's physical pixels; world
/// coordinates are ARKit meters.
final class ARKitCameraBridge: NSObject, ArKitBridge, ARSessionDelegate {
    private static let anchorName = "measurement-point"

    private weak var listener: (any ArKitListener)?
    private var anchors: [String: ARAnchor] = [:]

    /// The Simulator reports world tracking as supported but never delivers a camera frame.
    var isSupported: Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return ARWorldTrackingConfiguration.isSupported
        #endif
    }

    /// Devices without world tracking (and the Simulator) get a plain view; Kotlin shows why.
    private lazy var view: UIView = {
        guard isSupported else {
            let placeholder = UIView()
            placeholder.backgroundColor = .black
            return placeholder
        }
        let view = ARSCNView(frame: .zero)
        view.scene = SCNScene()
        view.automaticallyUpdatesLighting = false
        view.session.delegate = self
        view.isAccessibilityElement = false
        return view
    }()

    private var sceneView: ARSCNView? { view as? ARSCNView }

    private var scale: CGFloat { view.contentScaleFactor }

    func cameraView() -> UIView { view }

    func run(listener: any ArKitListener, reset: Bool) {
        self.listener = listener
        guard let sceneView else { return }
        let configuration = ARWorldTrackingConfiguration()
        configuration.planeDetection = [.horizontal, .vertical]
        if reset { anchors.removeAll() }
        sceneView.session.run(configuration, options: reset ? [.resetTracking, .removeExistingAnchors] : [])
    }

    func pause() {
        sceneView?.session.pause()
    }

    /// Detected plane geometry first, like ARCore's plane polygons, then ARKit's estimated
    /// surfaces (feature points, and scene depth on LiDAR devices).
    func raycast(x: Float, y: Float) -> ArKitPoint? {
        guard let sceneView, let frame = sceneView.session.currentFrame,
              case .normal = frame.camera.trackingState else { return nil }
        let point = CGPoint(x: CGFloat(x) / scale, y: CGFloat(y) / scale)
        for target in [ARRaycastQuery.Target.existingPlaneGeometry, .estimatedPlane] {
            guard let query = sceneView.raycastQuery(from: point, allowing: target, alignment: .any),
                  let hit = sceneView.session.raycast(query).first else { continue }
            return Self.point(hit.worldTransform)
        }
        return nil
    }

    func addAnchor(point: ArKitPoint) -> String? {
        guard let sceneView else { return nil }
        var transform = matrix_identity_float4x4
        transform.columns.3 = SIMD4(Float(point.x), Float(point.y), Float(point.z), 1)
        let anchor = ARAnchor(name: Self.anchorName, transform: transform)
        sceneView.session.add(anchor: anchor)
        let id = anchor.identifier.uuidString
        anchors[id] = anchor
        return id
    }

    func removeAnchor(id: String) {
        guard let anchor = anchors.removeValue(forKey: id) else { return }
        sceneView?.session.remove(anchor: anchor)
    }

    func snapshot() -> Data? {
        sceneView?.snapshot().jpegData(compressionQuality: 0.92)
    }

    // MARK: ARSessionDelegate

    func session(_ session: ARSession, didUpdate frame: ARFrame) {
        guard let listener else { return }
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return }
        let orientation = view.window?.windowScene?.interfaceOrientation ?? .portrait
        let matrix = frame.camera.projectionMatrix(for: orientation, viewportSize: size, zNear: 0.05, zFar: 100)
            * frame.camera.viewMatrix(for: orientation)
        let columns = [matrix.columns.0, matrix.columns.1, matrix.columns.2, matrix.columns.3]
        let viewProjection = columns.flatMap { [$0.x, $0.y, $0.z, $0.w] }.map { KotlinFloat(value: $0) }
        var positions: [String: ArKitPoint] = [:]
        for anchor in frame.anchors where anchor.name == Self.anchorName {
            positions[anchor.identifier.uuidString] = Self.point(anchor.transform)
        }
        listener.onFrame(frame: ArKitFrame(
            tracking: Self.tracking(frame.camera.trackingState),
            viewProjection: viewProjection,
            width: Int32((size.width * scale).rounded()),
            height: Int32((size.height * scale).rounded()),
            anchors: positions
        ))
    }

    func session(_ session: ARSession, didFailWithError error: Error) {
        let failure: ArKitFailure
        switch (error as? ARError)?.code {
        case .unsupportedConfiguration?: failure = .unsupported
        case .cameraUnauthorized?: failure = .cameraUnauthorized
        case .sensorUnavailable?, .sensorFailed?: failure = .cameraUnavailable
        default: failure = .other
        }
        anchors.removeAll()
        listener?.onSessionFailed(failure: failure)
    }

    func sessionWasInterrupted(_ session: ARSession) {
        listener?.onInterruption(interrupted: true)
    }

    func sessionInterruptionEnded(_ session: ARSession) {
        listener?.onInterruption(interrupted: false)
    }

    func sessionShouldAttemptRelocalization(_ session: ARSession) -> Bool { true }

    private static func point(_ transform: simd_float4x4) -> ArKitPoint {
        let t = transform.columns.3
        return ArKitPoint(x: Double(t.x), y: Double(t.y), z: Double(t.z))
    }

    private static func tracking(_ state: ARCamera.TrackingState) -> ArKitTracking {
        switch state {
        case .normal: return .normal
        case .notAvailable: return .notAvailable
        case .limited(.initializing): return .initializing
        case .limited(.relocalizing): return .relocalizing
        case .limited(.excessiveMotion): return .excessiveMotion
        case .limited(.insufficientFeatures): return .insufficientFeatures
        case .limited: return .notAvailable
        }
    }
}
