@preconcurrency import CoreLocation
import Foundation
@preconcurrency import MapKit
import Observation
import SunTrackerShared

private struct ResolvedPlaceInfo: Sendable {
    let name: String
    let detail: String
    let countryCode: String?
    let timeZoneId: String?
}

/// CoreLocation + MapKit (`MKLocalSearch`, `MKLocalSearchCompleter`, `MKReverseGeocodingRequest`)
/// implementation of `IosPlaceLookupBridge`.
@MainActor
final class PlaceService: NSObject, IosPlaceLookupBridge, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var authorizationWaiters: [() -> Void] = []
    private var fixWaiters: [(CLLocation?) -> Void] = []
    private(set) var authorizationStatus: CLAuthorizationStatus

    var canSearchAddresses: Bool { true }

    override init() {
        self.authorizationStatus = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
    }

    func hasLocationPermission() -> Bool {
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            return true
        default:
            return false
        }
    }

    var isLocationDenied: Bool {
        manager.authorizationStatus == .denied || manager.authorizationStatus == .restricted
    }

    func refreshAuthorization() {
        authorizationStatus = manager.authorizationStatus
    }

    func requestPermissionAndLocate(controller: SunController) {
        if hasLocationPermission() {
            controller.dispatch(action: SunUiActionUseDeviceLocation())
            return
        }
        if manager.authorizationStatus == .notDetermined {
            requestAuthorization { [weak controller] in
                controller?.dispatch(action: SunUiActionUseDeviceLocation())
            }
        } else {
            controller.dispatch(action: SunUiActionUseDeviceLocation())
        }
    }

    func requestAuthorization(completion: @escaping () -> Void) {
        if manager.authorizationStatus != .notDetermined {
            completion()
            return
        }
        authorizationWaiters.append(completion)
        manager.requestWhenInUseAuthorization()
    }

    nonisolated func currentPlace(completion: @escaping (LocationResult) -> Void) {
        Task { @MainActor in
            let result = await self.fetchCurrentPlace()
            completion(result)
        }
    }

    nonisolated func search(query: String, completion: @escaping ([Place]?, String?) -> Void) {
        Task { @MainActor in
            do {
                let places = try await self.performSearch(query: query)
                completion(places, nil)
            } catch {
                completion(nil, error.localizedDescription)
            }
        }
    }

    nonisolated func placeAt(point: GeoPoint, completion: @escaping (Place) -> Void) {
        Task { @MainActor in
            let place = await self.resolvePlaceAt(point: point)
            completion(place)
        }
    }

    // MARK: - CLLocationManagerDelegate

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor in
            self.authorizationStatus = status
            guard status != .notDetermined else { return }
            let waiters = self.authorizationWaiters
            self.authorizationWaiters.removeAll()
            waiters.forEach { $0() }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let latest = locations.last
        Task { @MainActor in
            self.deliverFix(latest)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in
            self.deliverFix(nil)
        }
    }

    private func deliverFix(_ location: CLLocation?) {
        let waiters = fixWaiters
        fixWaiters.removeAll()
        waiters.forEach { $0(location) }
    }

    // MARK: - Location & Geocoding

    private func fetchCurrentPlace() async -> LocationResult {
        if !hasLocationPermission() {
            let denied = manager.authorizationStatus == .denied || manager.authorizationStatus == .restricted
            if denied {
                let servicesEnabled = await Task.detached { CLLocationManager.locationServicesEnabled() }.value
                if !servicesEnabled { return LocationResultDisabled.shared }
            }
            return LocationResultPermissionMissing.shared
        }

        let cached = manager.location
        let recent = cached.flatMap { Date().timeIntervalSince($0.timestamp) < 600 ? $0 : nil }
        let fresh: CLLocation?
        if let recent {
            fresh = recent
        } else {
            fresh = await requestLocationWithTimeout(seconds: 8.0)
        }
        let location = fresh ?? cached
        guard let location else {
            return LocationResultUnavailable.shared
        }
        let point = GeoPoint(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude)
        let info = await reverseGeocode(point: point)
        return LocationResultFound(
            place: Place(
                name: info?.name ?? SunStrings.localized("place_current_location"),
                detail: info?.detail ?? Format.shared.coordinates(latitude: point.latitude, longitude: point.longitude),
                point: point,
                zoneId: TimeZone.current.identifier
            )
        )
    }

    private func requestLocationWithTimeout(seconds: TimeInterval) async -> CLLocation? {
        await withTaskGroup(of: CLLocation?.self) { group in
            group.addTask { @MainActor [weak self] in
                guard let self else { return nil }
                return await withCheckedContinuation { cont in
                    self.fixWaiters.append { cont.resume(returning: $0) }
                    self.manager.requestLocation()
                }
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    private func performSearch(query: String) async throws -> [Place] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.count < 2 { return [] }
        if let point = GeoPoint.companion.parse(text: text) {
            return [await resolvePlaceAt(point: point)]
        }

        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = text
        request.resultTypes = [.address, .pointOfInterest]
        let search = MKLocalSearch(request: request)
        do {
            let response = try await search.start()
            return await placesFromMapItems(Array(response.mapItems.prefix(8)))
        } catch let error as MKError where error.code == .placemarkNotFound {
            return []
        } catch {
            throw error
        }
    }

    func resolveCompletion(_ completion: MKLocalSearchCompletion) async throws -> [Place] {
        let request = MKLocalSearch.Request(completion: completion)
        let search = MKLocalSearch(request: request)
        do {
            let response = try await search.start()
            return await placesFromMapItems(Array(response.mapItems.prefix(8)))
        } catch let error as MKError where error.code == .placemarkNotFound {
            return []
        } catch {
            throw error
        }
    }

    private func placesFromMapItems(_ items: [MKMapItem]) async -> [Place] {
        var results: [Place] = []
        var seenKeys = Set<String>()
        for item in items {
            let coord = coordinate(of: item)
            let point = GeoPoint(
                latitude: min(max(coord.latitude, -90.0), 90.0),
                longitude: min(max(coord.longitude, -180.0), 180.0)
            )
            let info = info(from: item, fallbackPoint: point)
            let zone = await resolveZone(point: point, countryCode: info.countryCode, mapItemZone: info.timeZoneId)
            let place = Place(name: info.name, detail: info.detail, point: point, zoneId: zone)
            if seenKeys.insert(place.key).inserted {
                results.append(place)
            }
        }
        return results
    }

    private func resolvePlaceAt(point: GeoPoint) async -> Place {
        let info = await reverseGeocode(point: point)
        let zone = await resolveZone(point: point, countryCode: info?.countryCode, mapItemZone: info?.timeZoneId)
        return Place(
            name: info?.name ?? SunStrings.localized("place_dropped_pin"),
            detail: info?.detail ?? Format.shared.coordinates(latitude: point.latitude, longitude: point.longitude),
            point: point,
            zoneId: zone
        )
    }

    private func resolveZone(point: GeoPoint, countryCode: String?, mapItemZone: String?) async -> String {
        if let mapItemZone, TimeZone(identifier: mapItemZone) != nil {
            return mapItemZone
        }
        return await Task.detached(priority: .userInitiated) {
            IosSun.shared.zoneFor(point: point, countryCode: countryCode)
        }.value
    }

    private func reverseGeocode(point: GeoPoint) async -> ResolvedPlaceInfo? {
        let location = CLLocation(latitude: point.latitude, longitude: point.longitude)
        if #available(iOS 26.0, *) {
            if let request = MKReverseGeocodingRequest(location: location) {
                if let item = try? await request.mapItems.first {
                    return info(from: item, fallbackPoint: point)
                }
            }
            return nil
        } else {
            return await reverseGeocodeLegacy(location: location, fallbackPoint: point)
        }
    }

    @available(iOS, deprecated: 26.0)
    private func reverseGeocodeLegacy(location: CLLocation, fallbackPoint: GeoPoint) async -> ResolvedPlaceInfo? {
        let geocoder = CLGeocoder()
        guard let mark = try? await geocoder.reverseGeocodeLocation(location).first else {
            return nil
        }
        let candidates = [
            mark.name.flatMap { $0 == mark.subThoroughfare ? nil : $0 },
            mark.locality,
            mark.subAdministrativeArea,
            mark.administrativeArea,
            mark.country,
        ]
        let name = candidates
            .compactMap { $0 }
            .first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !$0.allSatisfy(\.isNumber) }
            ?? SunStrings.localized("place_unnamed")
        let detailParts = [mark.name, mark.locality, mark.administrativeArea, mark.country]
            .compactMap { $0 }
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        let uniqueDetail = detailParts.reduce(into: [String]()) { acc, part in
            if !acc.contains(part) { acc.append(part) }
        }
        let detail = uniqueDetail.isEmpty
            ? Format.shared.coordinates(latitude: fallbackPoint.latitude, longitude: fallbackPoint.longitude)
            : uniqueDetail.joined(separator: ", ")
        return ResolvedPlaceInfo(
            name: name,
            detail: detail,
            countryCode: mark.isoCountryCode,
            timeZoneId: mark.timeZone?.identifier
        )
    }

    private func coordinate(of item: MKMapItem) -> CLLocationCoordinate2D {
        if #available(iOS 26.0, *) {
            return item.location.coordinate
        } else {
            return legacyCoordinate(of: item)
        }
    }

    @available(iOS, deprecated: 26.0)
    private func legacyCoordinate(of item: MKMapItem) -> CLLocationCoordinate2D {
        item.placemark.coordinate
    }

    private func info(from item: MKMapItem, fallbackPoint: GeoPoint) -> ResolvedPlaceInfo {
        if #available(iOS 26.0, *) {
            let name = item.name?.trimmingCharacters(in: .whitespacesAndNewlines)
            let city = item.addressRepresentations?.cityWithContext
            let resolvedName = (name?.isEmpty == false ? name : nil)
                ?? city
                ?? SunStrings.localized("place_unnamed")
            let address = item.address?.shortAddress ?? item.address?.fullAddress ?? city
            let detail = (address?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false ? address : nil)
                ?? Format.shared.coordinates(latitude: fallbackPoint.latitude, longitude: fallbackPoint.longitude)
            return ResolvedPlaceInfo(
                name: resolvedName,
                detail: detail,
                countryCode: item.addressRepresentations?.region?.identifier,
                timeZoneId: item.timeZone?.identifier
            )
        } else {
            return legacyInfo(from: item, fallbackPoint: fallbackPoint)
        }
    }

    @available(iOS, deprecated: 26.0)
    private func legacyInfo(from item: MKMapItem, fallbackPoint: GeoPoint) -> ResolvedPlaceInfo {
        let p = item.placemark
        let candidates = [
            item.name,
            p.name.flatMap { $0 == p.subThoroughfare ? nil : $0 },
            p.locality,
            p.subAdministrativeArea,
            p.administrativeArea,
            p.country,
        ]
        let name = candidates
            .compactMap { $0 }
            .first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !$0.allSatisfy(\.isNumber) }
            ?? SunStrings.localized("place_unnamed")
        let parts = [p.name, p.locality, p.administrativeArea, p.country]
            .compactMap { $0 }
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        let unique = parts.reduce(into: [String]()) { acc, part in
            if !acc.contains(part) { acc.append(part) }
        }
        let detail = unique.isEmpty
            ? Format.shared.coordinates(latitude: fallbackPoint.latitude, longitude: fallbackPoint.longitude)
            : unique.joined(separator: ", ")
        return ResolvedPlaceInfo(
            name: name,
            detail: detail,
            countryCode: p.isoCountryCode,
            timeZoneId: item.timeZone?.identifier
        )
    }
}

/// Live POI/address typeahead powered by `MKLocalSearchCompleter` (no 50 req/min geocoder throttle).
@Observable
@MainActor
final class PlaceSearchCompleter: NSObject, MKLocalSearchCompleterDelegate {
    private let completer = MKLocalSearchCompleter()
    private(set) var completions: [MKLocalSearchCompletion] = []

    override init() {
        super.init()
        completer.delegate = self
        completer.resultTypes = [.address, .pointOfInterest]
    }

    func update(query: String) {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.count < 2 || GeoPoint.companion.parse(text: trimmed) != nil {
            completions = []
            completer.queryFragment = ""
            return
        }
        completer.queryFragment = trimmed
    }

    nonisolated func completerDidUpdateResults(_ completer: MKLocalSearchCompleter) {
        let results = Array(completer.results.prefix(6))
        Task { @MainActor in
            self.completions = results
        }
    }

    nonisolated func completer(_ completer: MKLocalSearchCompleter, didFailWithError error: Error) {
        Task { @MainActor in
            self.completions = []
        }
    }
}
