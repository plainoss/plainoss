import Foundation
import Observation
import SunTrackerCore

public enum LocatingStatus: Sendable, Equatable {
    case idle
    case locating
    case permissionMissing
    case disabled
    case unavailable
}

public enum LocationResult: Sendable, Equatable {
    case found(Place)
    case permissionMissing
    case disabled
    case unavailable
}

public enum SunTab: String, CaseIterable, Hashable, Sendable {
    case sky
    case map
    case ar
}

public protocol PlaceStoring: Sendable {
    func load() -> SavedSettings
    func rememberPlace(_ place: Place) -> SavedSettings
    func toggleFavorite(_ place: Place) -> SavedSettings
    func removeRecent(_ place: Place) -> SavedSettings
    func savePole(meters: Double, unit: LengthUnit)
    func saveMapStyle(_ style: MapStyle)
}

@MainActor
public protocol PlaceLookingUp: AnyObject {
    var canSearchAddresses: Bool { get }
    func hasLocationPermission() -> Bool
    func requestLocationPermission() async
    func currentPlace() async -> LocationResult
    func search(query: String) async throws -> [Place]
    func placeAt(point: GeoPoint) async -> Place
    func refreshAuthorization(_ onAuthorized: @MainActor @escaping () -> Void)
}

public extension PlaceLookingUp {
    func refreshAuthorization(_ onAuthorized: @MainActor @escaping () -> Void) {
        if hasLocationPermission() {
            onAuthorized()
        }
    }
}

public final class UserDefaultsPlaceStore: PlaceStoring, @unchecked Sendable {
    private let defaults: UserDefaults
    private let prefix: String
    private static let maxRecents = 8

    public init(defaults: UserDefaults = .standard, prefix: String = "sun_tracker.") {
        self.defaults = defaults
        self.prefix = prefix
    }

    private func k(_ name: String) -> String { prefix + name }

    public func load() -> SavedSettings {
        let last = defaults.string(forKey: k("last_place")).flatMap(PlaceCodec.decode)
        let recents = PlaceCodec.decodeList(defaults.string(forKey: k("recent_places")))
        let favorites = PlaceCodec.decodeList(defaults.string(forKey: k("favorite_places")))
        let poleObj = defaults.object(forKey: k("pole_height_m")) as? NSNumber
        let pole = poleObj.map { clampDouble($0.doubleValue, SunState.minPoleHeightM, SunState.maxPoleHeightM) }
        let unit = defaults.string(forKey: k("length_unit")).flatMap(LengthUnit.init(rawValue:))
        let style = MapStyle.fromName(defaults.string(forKey: k("map_style")))
        return SavedSettings(
            lastPlace: last,
            recents: recents,
            favorites: favorites,
            poleHeightMeters: pole,
            unit: unit,
            mapStyle: style
        )
    }

    public func rememberPlace(_ place: Place) -> SavedSettings {
        defaults.set(PlaceCodec.encode(place), forKey: k("last_place"))
        var recents = PlaceCodec.decodeList(defaults.string(forKey: k("recent_places")))
            .filter { $0.key != place.key }
        recents.insert(place, at: 0)
        if recents.count > Self.maxRecents {
            recents = Array(recents.prefix(Self.maxRecents))
        }
        defaults.set(PlaceCodec.encodeList(recents), forKey: k("recent_places"))
        return load()
    }

    public func toggleFavorite(_ place: Place) -> SavedSettings {
        var current = PlaceCodec.decodeList(defaults.string(forKey: k("favorite_places")))
        if current.contains(where: { $0.key == place.key }) {
            current.removeAll { $0.key == place.key }
        } else {
            current.append(place)
        }
        defaults.set(PlaceCodec.encodeList(current), forKey: k("favorite_places"))
        return load()
    }

    public func removeRecent(_ place: Place) -> SavedSettings {
        let next = PlaceCodec.decodeList(defaults.string(forKey: k("recent_places")))
            .filter { $0.key != place.key }
        defaults.set(PlaceCodec.encodeList(next), forKey: k("recent_places"))
        return load()
    }

    public func savePole(meters: Double, unit: LengthUnit) {
        defaults.set(meters, forKey: k("pole_height_m"))
        defaults.set(unit.rawValue, forKey: k("length_unit"))
    }

    public func saveMapStyle(_ style: MapStyle) {
        defaults.set(style.rawValue, forKey: k("map_style"))
    }
}

@Observable
@MainActor
public final class SunStore {
    public private(set) var sun: SunState
    public private(set) var recents: [Place] = []
    public private(set) var favorites: [Place] = []
    public private(set) var locating: LocatingStatus = .idle
    public private(set) var canSearchAddresses: Bool
    public private(set) var mapStyle: MapStyle = .defaultStyle
    public private(set) var ready: Bool = false

    public var isFavorite: Bool {
        favorites.contains { $0.key == sun.place.key }
    }

    public var isFallbackPlace: Bool {
        sun.place == SunState.fallbackPlace
    }

    private let store: PlaceStoring
    private let lookup: PlaceLookingUp
    private let clock: @Sendable () -> Int64
    private var locateTask: Task<Void, Never>?
    private var poleSaveTask: Task<Void, Never>?
    private var tickTask: Task<Void, Never>?

    @ObservationIgnored private var skyDayCache: (key: String, value: SkyDay)?
    @ObservationIgnored private var dayModelCache: (key: String, value: DayModel)?
    @ObservationIgnored private var dayOverlayCache: (key: String, value: DayOverlay)?
    @ObservationIgnored private var sunPathCache: (key: String, value: SunPath)?
    @ObservationIgnored private var snapTargetsCache: (key: String, value: [Int64])?
    @ObservationIgnored private var horizonLabelsCache: (key: String, value: [(Double, String)])?

    private static let tickMillis: Int64 = 15_000

    public init(
        store: PlaceStoring = UserDefaultsPlaceStore(),
        lookup: PlaceLookingUp? = nil,
        clock: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000.0) },
        startTicker: Bool = true
    ) {
        let resolvedLookup = lookup ?? IosPlaceLookup()
        self.store = store
        self.lookup = resolvedLookup
        self.clock = clock
        self.canSearchAddresses = resolvedLookup.canSearchAddresses

        let saved = store.load()
        self.sun = SunState(
            place: saved.lastPlace ?? SunState.fallbackPlace,
            placeSource: .saved,
            epochMillis: clock(),
            followNow: true,
            poleHeightMeters: saved.poleHeightMeters ?? SunState.defaultPoleHeightM,
            unit: saved.unit ?? .meters
        )
        self.recents = saved.recents
        self.favorites = saved.favorites
        self.mapStyle = saved.mapStyle ?? .defaultStyle
        self.ready = true

        if saved.lastPlace == nil {
            Task { @MainActor [weak self] in
                await Task.yield()
                guard let self,
                      self.sun.place == SunState.fallbackPlace,
                      self.sun.placeSource == .saved else { return }
                self.lookup.refreshAuthorization { [weak self] in
                    guard let self,
                          self.sun.place == SunState.fallbackPlace,
                          self.sun.placeSource == .saved else { return }
                    self.useDeviceLocation()
                }
            }
        }
        if startTicker {
            startClockTicker()
        }
    }

    public func startClockTicker() {
        tickTask?.cancel()
        tickTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                let now = self.clock()
                let remainder = ((now % Self.tickMillis) + Self.tickMillis) % Self.tickMillis
                let waitMs = max(100, Self.tickMillis - remainder)
                try? await Task.sleep(for: .milliseconds(waitMs))
                guard !Task.isCancelled else { return }
                self.sun = SunActions.tick(self.sun, nowMillis: self.clock())
            }
        }
    }

    public func stopClockTicker() {
        tickTask?.cancel()
        tickTask = nil
    }

    public func onResume() {
        sun = SunActions.tick(sun, nowMillis: clock())
        canSearchAddresses = lookup.canSearchAddresses
    }

    public func scrubTo(_ epochMillis: Int64) {
        sun = SunActions.scrubTo(sun, epochMillis: epochMillis)
    }

    public func backToNow() {
        sun = SunActions.backToNow(sun, nowMillis: clock())
    }

    public func selectDate(_ date: CalendarDate) {
        sun = SunActions.selectDate(sun, date: date)
    }

    public func selectPlace(_ place: Place, source: PlaceSource) {
        if source != .device {
            locateTask?.cancel()
            locateTask = nil
        }
        sun = SunActions.selectPlace(sun, place: place, source: source, nowMillis: clock())
        if source != .device {
            locating = .idle
        }
        let updated = store.rememberPlace(place)
        recents = updated.recents
        favorites = updated.favorites
    }

    public func requestLocationAndLocate() {
        locateTask?.cancel()
        locateTask = Task { [weak self] in
            guard let self else { return }
            if !self.lookup.hasLocationPermission() {
                await self.lookup.requestLocationPermission()
                guard !Task.isCancelled else { return }
            }
            await self.performLocate()
        }
    }

    public func useDeviceLocation() {
        locateTask?.cancel()
        locateTask = Task { [weak self] in
            await self?.performLocate()
        }
    }

    private func performLocate() async {
        locating = .locating
        let result = await lookup.currentPlace()
        guard !Task.isCancelled else { return }
        switch result {
        case .found(let place):
            selectPlace(place, source: .device)
            locating = .idle
        case .permissionMissing:
            locating = .permissionMissing
        case .disabled:
            locating = .disabled
        case .unavailable:
            locating = .unavailable
        }
    }

    public func dismissLocatingStatus() {
        locating = .idle
    }

    public func setPoleHeight(_ meters: Double) {
        sun = SunActions.setPoleHeight(sun, meters: meters)
        schedulePoleSave()
    }

    public func setUnit(_ unit: LengthUnit) {
        sun = SunActions.setUnit(sun, unit: unit)
        schedulePoleSave()
    }

    private func schedulePoleSave() {
        poleSaveTask?.cancel()
        let meters = sun.poleHeightMeters
        let unit = sun.unit
        let st = store
        poleSaveTask = Task {
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            st.savePole(meters: meters, unit: unit)
        }
    }

    public func toggleFavorite(_ place: Place) {
        let updated = store.toggleFavorite(place)
        favorites = updated.favorites
        recents = updated.recents
    }

    public func removeRecent(_ place: Place) {
        let updated = store.removeRecent(place)
        recents = updated.recents
        favorites = updated.favorites
    }

    public func setMapStyle(_ style: MapStyle) {
        mapStyle = style
        store.saveMapStyle(style)
    }

    public func search(query: String) async throws -> [Place] {
        try await lookup.search(query: query)
    }

    public func placeAt(point: GeoPoint) async -> Place {
        await lookup.placeAt(point: point)
    }

    public func nowMillis() -> Int64 {
        clock()
    }

    private func dayCacheKey(for state: SunState) -> String {
        "\(state.place.key)|\(state.zoneId)|\(state.date)"
    }

    public func cachedSkyDay(for state: SunState) -> SkyDay {
        let key = dayCacheKey(for: state)
        if let hit = skyDayCache, hit.key == key {
            return hit.value
        }
        let computed = SkyDay.compute(place: state.place, date: state.date)
        skyDayCache = (key, computed)
        return computed
    }

    public func cachedDayModel(for state: SunState) -> DayModel {
        let key = dayCacheKey(for: state)
        if let hit = dayModelCache, hit.key == key {
            return hit.value
        }
        let computed = DayModel(place: state.place, date: state.date)
        dayModelCache = (key, computed)
        return computed
    }

    public func cachedDayOverlay(for state: SunState) -> DayOverlay {
        let key = "\(dayCacheKey(for: state))|\(state.poleHeightMeters)"
        if let hit = dayOverlayCache, hit.key == key {
            return hit.value
        }
        let computed = DayOverlay.of(state)
        dayOverlayCache = (key, computed)
        return computed
    }

    public func cachedSunPath(for state: SunState) -> SunPath {
        let key = dayCacheKey(for: state)
        if let hit = sunPathCache, hit.key == key {
            return hit.value
        }
        let computed = SunPath.of(
            day: state.day,
            latitude: state.latitude,
            longitude: state.longitude,
            zoneId: state.zoneId
        )
        sunPathCache = (key, computed)
        return computed
    }

    public func cachedSnapTargets(for state: SunState) -> [Int64] {
        let key = dayCacheKey(for: state)
        if let hit = snapTargetsCache, hit.key == key {
            return hit.value
        }
        let skyDay = cachedSkyDay(for: state)
        var targets: [Int64] = []
        for d in [skyDay.previous, skyDay.today, skyDay.next] {
            if let sr = d.sunrise { targets.append(sr) }
            if let ss = d.sunset { targets.append(ss) }
            targets.append(d.solarNoonMillis)
        }
        let sorted = targets.sorted()
        snapTargetsCache = (key, sorted)
        return sorted
    }

    public func cachedHorizonLabels(for state: SunState) -> [(Double, String)] {
        let key = dayCacheKey(for: state)
        if let hit = horizonLabelsCache, hit.key == key {
            return hit.value
        }
        let skyDay = cachedSkyDay(for: state)
        let labels: [(Double, String)] = skyDay.today.horizonEvents().map { ev in
            let az = SolarCalculator.position(
                epochMillis: ev.epochMillis,
                latitude: state.place.point.latitude,
                longitude: state.place.point.longitude
            ).azimuth
            return (az, SunCalendar.formatTime(epochMillis: ev.epochMillis, zoneId: state.place.zoneId))
        }
        horizonLabelsCache = (key, labels)
        return labels
    }
}
