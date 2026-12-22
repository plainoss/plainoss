@preconcurrency import CoreLocation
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

struct MotionSample: Sendable {
    let m11, m12, m13: Double
    let m21, m22, m23: Double
    let m31, m32, m33: Double
    let magneticCalibrationLow: Bool

    init(
        m11: Double, m12: Double, m13: Double,
        m21: Double, m22: Double, m23: Double,
        m31: Double, m32: Double, m33: Double,
        magneticCalibrationLow: Bool = false
    ) {
        self.m11 = m11; self.m12 = m12; self.m13 = m13
        self.m21 = m21; self.m22 = m22; self.m23 = m23
        self.m31 = m31; self.m32 = m32; self.m33 = m33
        self.magneticCalibrationLow = magneticCalibrationLow
    }

    init(motion: CMDeviceMotion) {
        let rm = motion.attitude.rotationMatrix
        self.init(
            m11: rm.m11, m12: rm.m12, m13: rm.m13,
            m21: rm.m21, m22: rm.m22, m23: rm.m23,
            m31: rm.m31, m32: rm.m32, m33: rm.m33,
            magneticCalibrationLow: motion.magneticField.accuracy.rawValue <= CMMagneticFieldCalibrationAccuracy.low.rawValue
        )
    }
}

@MainActor
protocol MotionBackend: AnyObject {
    var isDeviceMotionAvailable: Bool { get }
    var isDeviceMotionActive: Bool { get }
    func availableAttitudeReferenceFrames() -> CMAttitudeReferenceFrame
    func startDeviceMotionUpdates(
        using frame: CMAttitudeReferenceFrame,
        handler: @escaping @MainActor (Result<MotionSample, Error>) -> Void
    )
    func stopDeviceMotionUpdates()
}

@MainActor
private final class CoreMotionBackend: MotionBackend {
    private let manager = CMMotionManager()

    var isDeviceMotionAvailable: Bool { manager.isDeviceMotionAvailable }
    var isDeviceMotionActive: Bool { manager.isDeviceMotionActive }

    func availableAttitudeReferenceFrames() -> CMAttitudeReferenceFrame {
        CMMotionManager.availableAttitudeReferenceFrames()
    }

    func startDeviceMotionUpdates(
        using frame: CMAttitudeReferenceFrame,
        handler: @escaping @MainActor (Result<MotionSample, Error>) -> Void
    ) {
        manager.deviceMotionUpdateInterval = 1.0 / 60.0
        manager.showsDeviceMovementDisplay = true
        manager.startDeviceMotionUpdates(using: frame, to: .main) { motion, error in
            if let motion {
                let sample = MotionSample(motion: motion)
                MainActor.assumeIsolated {
                    handler(.success(sample))
                }
            } else if let error {
                MainActor.assumeIsolated {
                    handler(.failure(error))
                }
            }
        }
    }

    func stopDeviceMotionUpdates() {
        manager.stopDeviceMotionUpdates()
    }
}

/// Device orientation from CoreMotion fused device motion (true-north with magnetic-north + WMM2025 fallback).
@Observable
@MainActor
final class MotionPoseSource: PoseProviding {
    static let defaultTrueNorthTimeout: Duration = .milliseconds(1500)

    @ObservationIgnored private let backend: MotionBackend
    @ObservationIgnored private let smoother = PoseSmoother()
    @ObservationIgnored private let hasLocationAuthorization: @MainActor () -> Bool
    @ObservationIgnored private let trueNorthTimeout: Duration
    @ObservationIgnored private var watchdogTask: Task<Void, Never>?
    @ObservationIgnored private var isRunning: Bool = false
    @ObservationIgnored private var sessionToken: UInt64 = 0
    @ObservationIgnored private var receivedSampleInCurrentSession: Bool = false

    let available: Bool
    private(set) var pose: CameraPose?
    private(set) var compassUnreliable: Bool = false
    private(set) var headingOffset: Double = 0.0

    @ObservationIgnored var displayQuarterTurns: Int = 0
    @ObservationIgnored var declinationDegrees: Double = 0.0
    @ObservationIgnored private(set) var usingMagneticNorth: Bool = false
    @ObservationIgnored private(set) var activeReferenceFrame: CMAttitudeReferenceFrame?

    convenience init() {
        let locationManager = CLLocationManager()
        self.init(
            backend: CoreMotionBackend(),
            hasLocationAuthorization: {
                switch locationManager.authorizationStatus {
                case .authorizedWhenInUse, .authorizedAlways:
                    return true
                default:
                    return false
                }
            },
            trueNorthTimeout: Self.defaultTrueNorthTimeout
        )
    }

    init(
        backend: MotionBackend,
        hasLocationAuthorization: @escaping @MainActor () -> Bool,
        trueNorthTimeout: Duration = MotionPoseSource.defaultTrueNorthTimeout
    ) {
        self.backend = backend
        self.hasLocationAuthorization = hasLocationAuthorization
        self.trueNorthTimeout = trueNorthTimeout
        self.available = backend.isDeviceMotionAvailable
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
        guard available, !isRunning else { return }
        let frames = backend.availableAttitudeReferenceFrames()
        let selection = Self.selectInitialFrame(
            availableFrames: frames,
            hasLocationAuthorization: hasLocationAuthorization()
        )
        isRunning = true
        beginUpdates(using: selection.frame, magneticNorth: selection.usesMagneticNorth)

        if activeReferenceFrame == .xTrueNorthZVertical
            && !receivedSampleInCurrentSession
            && frames.contains(.xMagneticNorthZVertical) {
            scheduleTrueNorthFallback(expectedToken: sessionToken)
        }
    }

    func stop() {
        watchdogTask?.cancel()
        watchdogTask = nil
        sessionToken &+= 1
        isRunning = false
        receivedSampleInCurrentSession = false
        activeReferenceFrame = nil
        backend.stopDeviceMotionUpdates()
        smoother.reset()
    }

    static func selectInitialFrame(
        availableFrames frames: CMAttitudeReferenceFrame,
        hasLocationAuthorization: Bool
    ) -> (frame: CMAttitudeReferenceFrame, usesMagneticNorth: Bool) {
        if hasLocationAuthorization && frames.contains(.xTrueNorthZVertical) {
            return (.xTrueNorthZVertical, false)
        }
        if frames.contains(.xMagneticNorthZVertical) {
            return (.xMagneticNorthZVertical, true)
        }
        if frames.contains(.xArbitraryCorrectedZVertical) {
            return (.xArbitraryCorrectedZVertical, false)
        }
        return (.xArbitraryZVertical, false)
    }

    private func beginUpdates(using frame: CMAttitudeReferenceFrame, magneticNorth: Bool) {
        watchdogTask?.cancel()
        watchdogTask = nil
        sessionToken &+= 1
        let token = sessionToken
        receivedSampleInCurrentSession = false
        usingMagneticNorth = magneticNorth
        activeReferenceFrame = frame
        backend.startDeviceMotionUpdates(using: frame) { [weak self] result in
            guard let self, self.isRunning, self.sessionToken == token else { return }
            switch result {
            case .success(let sample):
                if !self.receivedSampleInCurrentSession {
                    self.receivedSampleInCurrentSession = true
                    self.watchdogTask?.cancel()
                    self.watchdogTask = nil
                }
                self.publish(sample)
            case .failure:
                self.fallbackToMagneticNorthIfPossible()
            }
        }
    }

    private func scheduleTrueNorthFallback(expectedToken: UInt64) {
        let timeout = trueNorthTimeout
        watchdogTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: timeout)
            guard !Task.isCancelled,
                  let self,
                  self.isRunning,
                  self.sessionToken == expectedToken,
                  !self.receivedSampleInCurrentSession else { return }
            self.fallbackToMagneticNorthIfPossible()
        }
    }

    private func fallbackToMagneticNorthIfPossible() {
        guard isRunning,
              activeReferenceFrame == .xTrueNorthZVertical,
              backend.availableAttitudeReferenceFrames().contains(.xMagneticNorthZVertical) else {
            return
        }
        backend.stopDeviceMotionUpdates()
        smoother.reset()
        beginUpdates(using: .xMagneticNorthZVertical, magneticNorth: true)
    }

    private func publish(_ sample: MotionSample) {
        let enu = PoseMath.enuRotationFromCoreMotion(
            m11: sample.m11, m12: sample.m12, m13: sample.m13,
            m21: sample.m21, m22: sample.m22, m23: sample.m23,
            m31: sample.m31, m32: sample.m32, m33: sample.m33
        )
        if sample.magneticCalibrationLow != compassUnreliable {
            compassUnreliable = sample.magneticCalibrationLow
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
