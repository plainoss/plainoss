import Foundation

/// Coordinates in the camera viewport's physical pixels, with the origin at its top left.
public struct ScreenPoint: Equatable, Sendable {
    public let x: Float
    public let y: Float
    public let visible: Bool

    public init(x: Float, y: Float, visible: Bool = true) {
        self.x = x
        self.y = y
        self.visible = visible
    }
}

public enum ArTrackingState: Equatable, Sendable {
    case normal
    case notAvailable
    case initializing
    case relocalizing
    case excessiveMotion
    case insufficientFeatures
}

public enum ArFailure: Equatable, Sendable {
    case unsupported
    case cameraUnauthorized
    case cameraUnavailable
    case other
}

/// An immutable snapshot; no AR framework or graphics objects cross over to the UI layer.
public struct ArFrameSnapshot: Equatable, Sendable {
    public let points: [Point3D]
    public let projectedPoints: [ScreenPoint]
    public let target: Point3D?
    public let targetScreen: ScreenPoint?
    public let tracking: Bool
    public let statusKey: String
    public let statusArgs: [String]
    public let width: Int
    public let height: Int
    public let anchorsTracking: Bool
    public let selectedPointIndex: Int?
    public let mode: MeasurementMode?
    public let clipPoints: [ClipPoint?]
    public let targetClipPoint: ClipPoint?
    public let areaClosed: Bool

    public init(
        points: [Point3D] = [],
        projectedPoints: [ScreenPoint] = [],
        target: Point3D? = nil,
        targetScreen: ScreenPoint? = nil,
        tracking: Bool = false,
        statusKey: String = "ar_status_starting",
        statusArgs: [String] = [],
        width: Int = 0,
        height: Int = 0,
        anchorsTracking: Bool = true,
        selectedPointIndex: Int? = nil,
        mode: MeasurementMode? = nil,
        clipPoints: [ClipPoint?] = [],
        targetClipPoint: ClipPoint? = nil,
        areaClosed: Bool = false
    ) {
        self.points = points
        self.projectedPoints = projectedPoints
        self.target = target
        self.targetScreen = targetScreen
        self.tracking = tracking
        self.statusKey = statusKey
        self.statusArgs = statusArgs
        self.width = width
        self.height = height
        self.anchorsTracking = anchorsTracking
        self.selectedPointIndex = selectedPointIndex
        self.mode = mode
        self.clipPoints = clipPoints
        self.targetClipPoint = targetClipPoint
        self.areaClosed = areaClosed
    }
}
