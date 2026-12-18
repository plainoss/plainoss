@preconcurrency import CoreLocation
import Foundation
@preconcurrency import MapKit
import SunTrackerCore

/// Device location and address lookup via CoreLocation + MapKit MKLocalSearch + bundled offline `tzmap.bin`.
@MainActor
final class IosPlaceLookup: NSObject, PlaceLookingUp {
    private let manager = CLLocationManager()
    private var authContinuations: [CheckedContinuation<Void, Never>] = []
    private var fixContinuations: [(id: UUID, cont: CheckedContinuation<CLLocation?, Never>)] = []

    private static let maxResults = 8
    private static let recentFixSeconds: TimeInterval = 10 * 60
    private static let fixTimeoutSeconds: UInt64 = 8

    private nonisolated static let zoneMap: TimeZoneMap? = {
        guard let url = Bundle.main.url(forResource: "tzmap", withExtension: "bin"),
              let data = try? Data(contentsOf: url) else {
            return nil
        }
        return try? TimeZoneMap(data: data)
    }()

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
    }

    var canSearchAddresses: Bool { true }

    func hasLocationPermission() -> Bool {
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            return true
        default:
            return false
        }
    }

    func requestLocationPermission() async {
        guard manager.authorizationStatus == .notDetermined else { return }
        await withCheckedContinuation { cont in
            authContinuations.append(cont)
            manager.requestWhenInUseAuthorization()
        }
    }

    func currentPlace() async -> LocationResult {
        if !hasLocationPermission() {
            let denied = manager.authorizationStatus == .denied
            if denied {
                let enabled = await Task.detached { CLLocationManager.locationServicesEnabled() }.value
                if !enabled { return .disabled }
            }
            return .permissionMissing
        }

        let cached = manager.location
        let recent = cached.flatMap { loc -> CLLocation? in
            Date().timeIntervalSince(loc.timestamp) < Self.recentFixSeconds ? loc : nil
        }

        let location: CLLocation?
        if let recent {
            location = recent
        } else {
            let fresh = await requestFixWithTimeout()
            location = fresh ?? cached
        }

        guard let location else { return .unavailable }
        let point = GeoPoint(
            latitude: clampDouble(location.coordinate.latitude, -90.0, 90.0),
            longitude: clampDouble(location.coordinate.longitude, -180.0, 180.0)
        )
        let placemark = await reverseGeocode(point: point)
        let name = placemark.map(shortName) ?? SunStrings.localized("place_current_location")
        let detail = placemark.map(detailLine) ?? SunFormat.coordinates(latitude: point.latitude, longitude: point.longitude, labels: SunStrings.formatLabels)
        return .found(Place(name: name, detail: detail, point: point, zoneId: TimeZone.current.identifier))
    }

    func search(query: String) async throws -> [Place] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.count >= 2 else { return [] }
        if let point = GeoPoint.parse(text) {
            let mark = await reverseGeocode(point: point)
            return [await placeFor(point: point, placemark: mark)]
        }

        let mapItems = try await searchMapItems(text)
        var results: [Place] = []
        var seenKeys = Set<String>()
        for item in mapItems.prefix(Self.maxResults) {
            let mark = item.placemark
            guard let coord = mark.location?.coordinate else { continue }
            let pt = GeoPoint(
                latitude: clampDouble(coord.latitude, -90.0, 90.0),
                longitude: clampDouble(coord.longitude, -180.0, 180.0)
            )
            let place = await placeFor(point: pt, placemark: mark, fallbackName: item.name)
            if seenKeys.insert(place.key).inserted {
                results.append(place)
            }
        }
        return results
    }

    func placeAt(point: GeoPoint) async -> Place {
        let mark = await reverseGeocode(point: point)
        return await placeFor(point: point, placemark: mark)
    }

    private func placeFor(point: GeoPoint, placemark: CLPlacemark?, fallbackName: String? = nil) async -> Place {
        let countryCode = placemark?.isoCountryCode
        let zoneId = await Task.detached(priority: .userInitiated) {
            Self.zoneFor(point: point, countryCode: countryCode)
        }.value
        let name = placemark.map(shortName)
            ?? fallbackName?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
            ?? SunStrings.localized("place_dropped_pin")
        let detail = placemark.map(detailLine) ?? SunFormat.coordinates(latitude: point.latitude, longitude: point.longitude, labels: SunStrings.formatLabels)
        return Place(name: name, detail: detail, point: point, zoneId: zoneId)
    }

    private nonisolated static func zoneFor(point: GeoPoint, countryCode: String?) -> String {
        if let mapped = zoneMap?.zoneAt(point), TimeZone(identifier: mapped) != nil {
            return mapped
        }
        return TimeZoneResolver.resolve(point, countryCode: countryCode)
    }

    private func requestFixWithTimeout() async -> CLLocation? {
        let requestId = UUID()
        return await withCheckedContinuation { cont in
            fixContinuations.append((id: requestId, cont: cont))
            manager.requestLocation()
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(Self.fixTimeoutSeconds))
                guard let self,
                      let index = self.fixContinuations.firstIndex(where: { $0.id == requestId }) else { return }
                let waiter = self.fixContinuations.remove(at: index)
                waiter.cont.resume(returning: nil)
            }
        }
    }

    private func reverseGeocode(point: GeoPoint) async -> CLPlacemark? {
        let geocoder = CLGeocoder()
        let loc = CLLocation(latitude: point.latitude, longitude: point.longitude)
        return await withTaskCancellationHandler {
            let marks = try? await geocoder.reverseGeocodeLocation(loc)
            return marks?.first
        } onCancel: {
            Task { @MainActor in geocoder.cancelGeocode() }
        }
    }

    private func searchMapItems(_ query: String) async throws -> [MKMapItem] {
        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = query
        let localSearch = MKLocalSearch(request: request)
        return try await withTaskCancellationHandler {
            do {
                let response = try await localSearch.start()
                return response.mapItems
            } catch let mkError as MKError where mkError.code == .placemarkNotFound {
                return []
            } catch let urlError as URLError where urlError.code == .cancelled {
                throw CancellationError()
            }
        } onCancel: {
            Task { @MainActor in localSearch.cancel() }
        }
    }

    private func shortName(_ p: CLPlacemark) -> String {
        let candidates: [String?] = [
            p.name == p.subThoroughfare ? nil : p.name,
            p.locality,
            p.subAdministrativeArea,
            p.administrativeArea,
            p.country,
        ]
        for cand in candidates {
            if let text = cand?.trimmingCharacters(in: .whitespacesAndNewlines),
               !text.isEmpty,
               !text.allSatisfy(\.isNumber) {
                return text
            }
        }
        return SunStrings.localized("place_unnamed")
    }

    private func detailLine(_ p: CLPlacemark) -> String {
        var seen = Set<String>()
        let parts = [p.name, p.locality, p.administrativeArea, p.country]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seen.insert($0).inserted }
        return parts.joined(separator: ", ")
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}

extension IosPlaceLookup: CLLocationManagerDelegate {
    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor [weak self] in
            guard let self, status != .notDetermined else { return }
            let waiters = self.authContinuations
            self.authContinuations.removeAll()
            waiters.forEach { $0.resume() }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let latest = locations.last
        Task { @MainActor [weak self] in
            guard let self else { return }
            let waiters = self.fixContinuations
            self.fixContinuations.removeAll()
            waiters.forEach { $0.cont.resume(returning: latest) }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            let waiters = self.fixContinuations
            self.fixContinuations.removeAll()
            waiters.forEach { $0.cont.resume(returning: nil) }
        }
    }
}
