@preconcurrency import CoreMotion
import Foundation
import Observation
import SunTrackerCore
import UIKit

@MainActor
public protocol PoseProviding: AnyObject {
    var available: Bool { get }
    var pose: CameraPose? { get }
    var compassUnreliable: Bool { get }
    var headingOffset: Double { get }
    func applyHeadingOffset(_ degrees: Double)
}

/// Device orientation from CoreMotion fused device motion (true-north with magnetic-north + WMM2025 fallback).
@Observable
@MainActor
final class MotionPoseSource: PoseProviding {
    private let manager = CMMotionManager()
    private let smoother = PoseSmoother()

    let available: Bool
    private(set) var pose: CameraPose?
    private(set) var compassUnreliable: Bool = false
    private(set) var headingOffset: Double = 0.0

    var displayQuarterTurns: Int = 0
    var declinationDegrees: Double = 0.0
    private var usingMagneticNorth: Bool = false

    init() {
        self.available = manager.isDeviceMotionAvailable
    }

    func applyHeadingOffset(_ degrees: Double) {
        headingOffset = wrap180(degrees)
    }

    func updateLocation(latitude: Double, longitude: Double) {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        declinationDegrees = GeomagneticDeclination.declinationDegrees(
            latitude: latitude,
            longitude: longitude,
            epochMillis: nowMs
        )
    }

    func start() {
        guard available, !manager.isDeviceMotionActive else { return }
        let frames = CMMotionManager.availableAttitudeReferenceFrames()
        let frame: CMAttitudeReferenceFrame
        if frames.contains(.xTrueNorthZVertical) {
            usingMagneticNorth = false
            frame = .xTrueNorthZVertical
        } else {
            usingMagneticNorth = true
            frame = .xMagneticNorthZVertical
        }
        manager.deviceMotionUpdateInterval = 1.0 / 60.0
        manager.showsDeviceMovementDisplay = true
        manager.startDeviceMotionUpdates(using: frame, to: .main) { [weak self] motion, _ in
            guard let motion else { return }
            MainActor.assumeIsolated {
                self?.publish(motion)
            }
        }
    }

    func stop() {
        manager.stopDeviceMotionUpdates()
        smoother.reset()
    }

    private func publish(_ motion: CMDeviceMotion) {
        let rm = motion.attitude.rotationMatrix
        let enu = PoseMath.enuRotationFromCoreMotion(
            m11: rm.m11, m12: rm.m12, m13: rm.m13,
            m21: rm.m21, m22: rm.m22, m23: rm.m23,
            m31: rm.m31, m32: rm.m32, m33: rm.m33
        )
        let unreliable = motion.magneticField.accuracy.rawValue <= CMMagneticFieldCalibrationAccuracy.low.rawValue
        if unreliable != compassUnreliable {
            compassUnreliable = unreliable
        }
        let declination = usingMagneticNorth ? declinationDegrees : 0.0
        let smoothed = smoother.update(enu)
        pose = PoseMath.cameraPose(
            rotation: smoothed,
            displayRotation: displayQuarterTurns,
            declinationDegrees: declination + headingOffset
        )
    }

    static func currentDisplayRotationDegrees() -> Int {
        let orientation = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first(where: { $0.activationState == .foregroundActive })?
            .interfaceOrientation
        switch orientation {
        case .landscapeRight: return 90
        case .portraitUpsideDown: return 180
        case .landscapeLeft: return 270
        default: return 0
        }
    }
}

@Observable
@MainActor
final class StaticPoseSource: PoseProviding {
    let available: Bool
    var pose: CameraPose?
    var compassUnreliable: Bool
    var headingOffset: Double = 0.0

    init(pose: CameraPose? = nil, available: Bool? = nil, compassUnreliable: Bool = false) {
        self.pose = pose
        self.available = available ?? (pose != nil)
        self.compassUnreliable = compassUnreliable
    }

    func applyHeadingOffset(_ degrees: Double) {
        headingOffset = wrap180(degrees)
    }
}
