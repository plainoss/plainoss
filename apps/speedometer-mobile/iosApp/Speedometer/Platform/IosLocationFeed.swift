import CoreLocation
import Foundation
import SpeedometerCore

public enum LocationAccess: Sendable, Equatable {
    case none
    case approximate
    case precise
}

@MainActor
public protocol LocationFeeding: AnyObject {
    var hasAuthorizationStatus: Bool { get }
    var access: LocationAccess { get }
    var canAsk: Bool { get }
    var servicesEnabled: Bool { get }
    var onFix: (@MainActor (LocationSample) -> Void)? { get set }
    var onAuthorizationChanged: (@MainActor (LocationAccess, Bool) -> Void)? { get set }
    var onServicesEnabledChanged: (@MainActor (Bool) -> Void)? { get set }
    func activate()
    func requestPermission()
    func startUpdating()
    func stopUpdating()
    func refreshServicesEnabled()
}

@MainActor
public final class IosLocationFeed: NSObject, CLLocationManagerDelegate, LocationFeeding {
    private var manager: CLLocationManager?
    private var asked = false
    public private(set) var hasAuthorizationStatus = false
    public private(set) var access: LocationAccess = .none
    public private(set) var canAsk: Bool = true
    public private(set) var servicesEnabled = true

    public var onFix: (@MainActor (LocationSample) -> Void)?
    public var onAuthorizationChanged: (@MainActor (LocationAccess, Bool) -> Void)?
    public var onServicesEnabledChanged: (@MainActor (Bool) -> Void)?

    public override init() {
        super.init()
    }

    @discardableResult
    private func ensureManager() -> CLLocationManager {
        if let manager { return manager }
        let m = CLLocationManager()
        m.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        m.distanceFilter = kCLDistanceFilterNone
        m.activityType = .automotiveNavigation
        m.pausesLocationUpdatesAutomatically = false
        m.delegate = self
        self.manager = m
        return m
    }

    public func activate() {
        _ = ensureManager()
        refreshServicesEnabled()
    }

    public func requestPermission() {
        asked = true
        ensureManager().requestWhenInUseAuthorization()
    }

    public func startUpdating() {
        ensureManager().startUpdatingLocation()
    }

    public func stopUpdating() {
        manager?.stopUpdatingLocation()
    }

    public func refreshServicesEnabled() {
        Task.detached(priority: .userInitiated) { [weak self] in
            let enabled = CLLocationManager.locationServicesEnabled()
            await MainActor.run {
                guard let self else { return }
                if enabled != self.servicesEnabled {
                    self.servicesEnabled = enabled
                    self.onServicesEnabledChanged?(enabled)
                }
            }
        }
    }

    public static func uptimeMs() -> Int64 {
        Int64(ProcessInfo.processInfo.systemUptime * 1000.0)
    }

    public static func epochMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }

    public nonisolated static func accessOf(status: CLAuthorizationStatus, accuracy: CLAccuracyAuthorization) -> LocationAccess {
        switch status {
        case .authorizedWhenInUse, .authorizedAlways:
            return accuracy == .fullAccuracy ? .precise : .approximate
        default:
            return .none
        }
    }

    // MARK: - CLLocationManagerDelegate

    public nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let samples = locations.compactMap { Self.convert($0) }
        guard !samples.isEmpty else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            for sample in samples {
                self.onFix?(sample)
            }
        }
    }

    public nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        // Transient kCLErrorLocationUnknown is ignored; denials arrive via authorization callback.
    }

    public nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        let accuracy = manager.accuracyAuthorization
        let acc = Self.accessOf(status: status, accuracy: accuracy)
        let canAskNow = (status == .notDetermined)
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.hasAuthorizationStatus = true
            self.access = acc
            self.canAsk = canAskNow
            self.refreshServicesEnabled()
            self.onAuthorizationChanged?(acc, self.asked)
        }
    }

    private nonisolated static func convert(_ loc: CLLocation) -> LocationSample? {
        guard loc.horizontalAccuracy >= 0 else { return nil }
        let ageMs = Int64(max(0, Date().timeIntervalSince(loc.timestamp)) * 1000.0)
        return LocationSample(
            elapsedMs: Int64(ProcessInfo.processInfo.systemUptime * 1000.0) - ageMs,
            lat: loc.coordinate.latitude,
            lon: loc.coordinate.longitude,
            hAccM: loc.horizontalAccuracy,
            speedMps: loc.speed >= 0 ? loc.speed : nil,
            speedAccMps: (loc.speed >= 0 && loc.speedAccuracy >= 0) ? loc.speedAccuracy : nil,
            bearingDeg: loc.course >= 0 ? loc.course : nil,
            bearingAccDeg: (loc.course >= 0 && loc.courseAccuracy >= 0) ? loc.courseAccuracy : nil,
            altMslM: loc.verticalAccuracy > 0 ? loc.altitude : nil,
            vAccM: loc.verticalAccuracy > 0 ? loc.verticalAccuracy : nil
        )
    }
}
