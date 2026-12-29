import Foundation
import Observation
import SpeedometerCore
import UIKit

@MainActor
@Observable
public final class SpeedStore {
    public private(set) var state: SpeedState
    public var prefs: AppPreferences {
        didSet {
            guard prefs != oldValue else { return }
            stores.saveAppPreferences(prefs)
            updateIdleTimer()
        }
    }
    public private(set) var trips: [StoredTrip] = []
    public private(set) var locationAccess: LocationAccess = .none
    public private(set) var canAskLocation: Bool = true
    public private(set) var servicesEnabled: Bool = true
    public private(set) var activeSummary: TripSummary?

    public let stores: SpeedStores
    private let locationFeed: (any LocationFeeding)?
    private let alertSink: IosAlertSink
    private var lastVibrations = 0
    private var lastChimes = 0
    private var lastSavedOdometerM = 0.0
    private var tickTask: Task<Void, Never>?
    private let ioQueue = DispatchQueue(label: "speedometer.io", qos: .utility)
    private var isForeground = false
    private let isPreviewOrTest: Bool
    #if DEBUG
    private let isUITest: Bool
    private var uiTestCanAsk: Bool = true
    private var uiTestDenyOnAllow: Bool = false
    public let uiTestOpenScreen: String?
    #endif

    public init(
        stores: SpeedStores = SpeedStores(),
        initialState: SpeedState? = nil,
        initialPrefs: AppPreferences? = nil,
        initialTrips: [StoredTrip]? = nil,
        locationAccess: LocationAccess? = nil,
        servicesEnabled: Bool = true,
        isPreviewOrTest: Bool = false,
        isUITest: Bool = false,
        uiTestCanAsk: Bool = true,
        uiTestDenyOnAllow: Bool = false,
        uiTestOpenScreen: String? = nil,
        locationFeed: (any LocationFeeding)? = nil
    ) {
        self.stores = stores
        self.isPreviewOrTest = isPreviewOrTest
        #if DEBUG
        self.isUITest = isUITest
        self.uiTestCanAsk = uiTestCanAsk
        self.uiTestDenyOnAllow = uiTestDenyOnAllow
        self.uiTestOpenScreen = uiTestOpenScreen
        #endif
        self.locationFeed = isPreviewOrTest ? nil : (locationFeed ?? IosLocationFeed())
        self.alertSink = IosAlertSink()

        let speedSettings = stores.loadSpeedSettings()
        let odometerM = stores.loadOdometer()
        self.state = initialState ?? SpeedState.initial(settings: speedSettings, odometerM: odometerM)
        self.prefs = initialPrefs ?? stores.loadAppPreferences()
        self.lastSavedOdometerM = self.state.odometerM
        self.lastVibrations = self.state.alert.vibrations
        self.lastChimes = self.state.alert.chimes

        if let initialTrips {
            self.trips = initialTrips
        } else if !isPreviewOrTest {
            self.trips = stores.loadTrips()
        } else {
            #if DEBUG
            if isUITest {
                self.trips = stores.loadTrips()
            }
            #endif
        }

        if let locationAccess {
            self.locationAccess = locationAccess
            self.servicesEnabled = servicesEnabled
            #if DEBUG
            self.canAskLocation = isUITest ? uiTestCanAsk : false
            #else
            self.canAskLocation = false
            #endif
        } else if !isPreviewOrTest {
            self.locationAccess = .none
            self.servicesEnabled = true
            self.canAskLocation = !self.prefs.locationAsked
        } else {
            self.locationAccess = .precise
            self.servicesEnabled = servicesEnabled
            self.canAskLocation = false
        }

        if !isPreviewOrTest {
            recoverCheckpoints()
            wireLocationFeed()
        }
    }

    public func onForeground() {
        guard !isPreviewOrTest else { return }
        isForeground = true
        if let locationFeed {
            locationFeed.activate()
            if locationFeed.hasAuthorizationStatus {
                locationAccess = locationFeed.access
                canAskLocation = locationFeed.canAsk
            }
            servicesEnabled = locationFeed.servicesEnabled
        }
        updateIdleTimer()
        if locationAccess != .none {
            locationFeed?.startUpdating()
        }
        startTickLoop()
    }

    public func onBackground() {
        guard !isPreviewOrTest else { return }
        isForeground = false
        tickTask?.cancel()
        tickTask = nil
        locationFeed?.stopUpdating()
        UIApplication.shared.isIdleTimerDisabled = false
        persistCheckpoint(synchronous: true)
        persistOdometerIfNeeded(force: true)
    }

    public func requestLocationPermission() {
        #if DEBUG
        if isUITest {
            prefs.locationAsked = true
            if uiTestDenyOnAllow {
                uiTestCanAsk = false
                canAskLocation = false
                locationAccess = .none
            } else {
                canAskLocation = false
                locationAccess = .precise
            }
            return
        }
        #endif
        guard !isPreviewOrTest else { return }
        prefs.locationAsked = true
        locationFeed?.requestPermission()
    }

    public func openSystemSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    // MARK: - User Actions

    public func cycleUnit() {
        applyState(SpeedActions.cycleUnit(state))
        stores.saveSpeedSettings(state.settings)
    }

    public func setUnit(_ unit: SpeedUnit) {
        applyState(SpeedActions.setUnit(state, unit: unit))
        stores.saveSpeedSettings(state.settings)
    }

    public func setLimitInUnit(_ value: Int?) {
        applyState(SpeedActions.setLimitInUnit(state, value: value))
        stores.saveSpeedSettings(state.settings)
    }

    public func stepLimit(_ steps: Int) {
        applyState(SpeedActions.stepLimit(state, steps: steps))
        stores.saveSpeedSettings(state.settings)
    }

    public func setAlertVibrate(_ on: Bool) {
        applyState(SpeedActions.setAlertVibrate(state, on: on))
        stores.saveSpeedSettings(state.settings)
    }

    public func setAlertChime(_ on: Bool) {
        applyState(SpeedActions.setAlertChime(state, on: on))
        stores.saveSpeedSettings(state.settings)
    }

    public func setAutoTrip(_ on: Bool) {
        applyState(SpeedActions.setAutoTrip(state, on: on))
        stores.saveSpeedSettings(state.settings)
    }

    public func setAutoPause(_ on: Bool) {
        applyState(SpeedActions.setAutoPause(state, on: on))
        stores.saveSpeedSettings(state.settings)
    }

    public func resetMax() {
        applyState(SpeedActions.resetMax(state))
    }

    public func startTrip() {
        applyState(SpeedActions.startTrip(state, nowMs: nowMs()))
        persistCheckpoint()
    }

    public func pauseTrip() {
        applyState(SpeedActions.pauseTrip(state, nowMs: nowMs()))
        persistCheckpoint()
    }

    public func resumeTrip() {
        applyState(SpeedActions.resumeTrip(state, nowMs: nowMs()))
        persistCheckpoint()
    }

    public func endTrip() {
        let end = SpeedActions.endTrip(state, nowMs: nowMs(), nowEpochMs: IosLocationFeed.epochMs())
        applyState(end.state)
        let stores = self.stores
        ioQueue.sync {
            stores.writeActiveCheckpoint(nil)
        }
        if let summary = end.summary {
            activeSummary = summary
            stores.writeFinishedSummary(summary)
        }
    }

    public func saveActiveSummary() {
        guard let summary = activeSummary else { return }
        if prefs.saveHistory {
            let id = stores.saveTrip(summary)
            var next = trips
            next.append(StoredTrip(id: id, summary: summary))
            next.sort { (Int64($0.id) ?? 0) > (Int64($1.id) ?? 0) }
            if next.count > SpeedStores.maxTrips {
                next.removeLast(next.count - SpeedStores.maxTrips)
            }
            trips = next
        }
        dismissActiveSummary()
    }

    public func dismissActiveSummary() {
        activeSummary = nil
        stores.writeFinishedSummary(nil)
    }

    public func deleteTrip(id: String) {
        stores.deleteTrip(id: id)
        trips.removeAll { $0.id == id }
    }

    public func deleteAllTrips() {
        stores.deleteAllTrips()
        trips = []
    }

    // MARK: - Internals

    private func nowMs() -> Int64 {
        #if DEBUG
        if isUITest {
            return max(state.nowMs + 1_000, IosLocationFeed.uptimeMs())
        }
        #endif
        return isPreviewOrTest ? state.nowMs : IosLocationFeed.uptimeMs()
    }

    private func wireLocationFeed() {
        guard let locationFeed else { return }
        locationFeed.onFix = { [weak self] sample in
            guard let self else { return }
            self.applyState(SpeedActions.onSample(self.state, sample: sample))
            self.persistOdometerIfNeeded(force: false)
        }
        locationFeed.onAuthorizationChanged = { [weak self, weak locationFeed] access, _ in
            guard let self, let locationFeed else { return }
            self.locationAccess = access
            self.canAskLocation = locationFeed.canAsk
            if access != .none && self.isForeground {
                locationFeed.startUpdating()
            } else if access == .none {
                locationFeed.stopUpdating()
            }
        }
        locationFeed.onServicesEnabledChanged = { [weak self] enabled in
            self?.servicesEnabled = enabled
        }
    }

    private func startTickLoop() {
        tickTask?.cancel()
        tickTask = Task { [weak self] in
            var tickCount = 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled, let self else { break }
                self.applyState(SpeedActions.onTick(self.state, nowMs: IosLocationFeed.uptimeMs()))
                tickCount += 1
                if tickCount % 15 == 0 {
                    self.persistCheckpoint(synchronous: false)
                }
            }
        }
    }

    private func applyState(_ next: SpeedState) {
        state = next
        if next.alert.vibrations > lastVibrations {
            lastVibrations = next.alert.vibrations
            if !isPreviewOrTest { alertSink.vibrate() }
        }
        if next.alert.chimes > lastChimes {
            lastChimes = next.alert.chimes
            if !isPreviewOrTest { alertSink.chime() }
        }
    }

    private func persistCheckpoint(synchronous: Bool = true) {
        guard !isPreviewOrTest else { return }
        let ckpt: TripCheckpoint? = state.trip.status != .idle
            ? SpeedActions.checkpoint(state, nowMs: nowMs(), nowEpochMs: IosLocationFeed.epochMs())
            : nil
        let stores = self.stores
        if synchronous {
            ioQueue.sync {
                stores.writeActiveCheckpoint(ckpt)
            }
        } else {
            ioQueue.async {
                stores.writeActiveCheckpoint(ckpt)
            }
        }
    }

    private func persistOdometerIfNeeded(force: Bool) {
        guard !isPreviewOrTest else { return }
        if force || abs(state.odometerM - lastSavedOdometerM) >= 25.0 {
            stores.saveOdometer(state.odometerM)
            lastSavedOdometerM = state.odometerM
        }
    }

    private func recoverCheckpoints() {
        let active = stores.readActiveCheckpoint()
        let finished = stores.readFinishedSummary()
        guard active != nil || finished != nil else { return }
        let plan = TripRecovery.plan(
            state: state,
            active: active,
            finished: finished,
            nowMs: IosLocationFeed.uptimeMs(),
            nowEpochMs: IosLocationFeed.epochMs(),
            saveHistory: prefs.saveHistory
        )
        state = plan.state
        if !plan.toHistory.isEmpty {
            for summary in plan.toHistory {
                stores.saveTrip(summary)
            }
            trips = stores.loadTrips()
        }
        if let reopen = plan.finished {
            activeSummary = reopen
        } else {
            stores.writeFinishedSummary(nil)
        }
        if plan.state.trip.status == .idle {
            stores.writeActiveCheckpoint(nil)
        }
    }

    private func updateIdleTimer() {
        guard !isPreviewOrTest, isForeground else { return }
        UIApplication.shared.isIdleTimerDisabled = prefs.keepScreenOn
    }

    // MARK: - UI Test Support

    public static func forLaunchArguments(_ args: [String] = ProcessInfo.processInfo.arguments) -> SpeedStore {
        #if DEBUG
        guard args.contains("--uitest") else {
            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {
                return SpeedStore(isPreviewOrTest: true)
            }
            return SpeedStore()
        }
        let pid = ProcessInfo.processInfo.processIdentifier
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("speedometer-uitest-\(pid)", isDirectory: true)
        try? FileManager.default.removeItem(at: dir)
        let suite = "app.plainoss.speedometer.uitest.\(pid)"
        let defaults = UserDefaults(suiteName: suite) ?? .standard
        defaults.removePersistentDomain(forName: suite)
        let stores = SpeedStores(baseDir: dir, defaults: defaults)

        var unit: SpeedUnit = .kmh
        if let arg = args.first(where: { $0.hasPrefix("--uitest-unit=") }) {
            let val = String(arg.dropFirst("--uitest-unit=".count))
            switch val {
            case "mph": unit = .mph
            case "knots", "kn": unit = .knots
            default: unit = .kmh
            }
        }

        var gaugeStyle: GaugeStyle = .numeral
        if let arg = args.first(where: { $0.hasPrefix("--uitest-style=") }) {
            let val = String(arg.dropFirst("--uitest-style=".count)).lowercased()
            switch val {
            case "dial": gaugeStyle = .dial
            case "tape": gaugeStyle = .tape
            case "ambient": gaugeStyle = .ambient
            default: gaugeStyle = .numeral
            }
        }

        let prefs = AppPreferences(
            gaugeStyle: gaugeStyle,
            speedOnly: args.contains("--uitest-speed-only"),
            trueBlack: !args.contains("--uitest-dark-grey"),
            keepScreenOn: true,
            hudBoost: true,
            saveHistory: !args.contains("--uitest-history-off"),
            hudHintSeen: false,
            locationAsked: args.contains("--uitest-denied") || args.contains("--uitest-approx")
        )

        let seeded = args.contains("--uitest-seeded")
        let overLimit = args.contains("--uitest-over-limit")
        let access: LocationAccess
        let canAsk: Bool
        if args.contains("--uitest-approx") {
            access = .approximate
            canAsk = false
        } else if args.contains("--uitest-denied") {
            access = .none
            canAsk = false
        } else if seeded || args.contains("--uitest-precise") {
            access = .precise
            canAsk = false
        } else {
            access = .none
            canAsk = true
        }
        let servicesEnabled = !args.contains("--uitest-services-off")

        let initialState: SpeedState?
        let initialTrips: [StoredTrip]?
        if seeded {
            let limitMps: Double? = overLimit ? 80.0 / 3.6 : 120.0 / 3.6
            var s = SpeedState.initial(
                settings: SpeedSettings(unit: unit, limitMps: limitMps, alertVibrate: true, alertChime: false, autoTrip: true, autoPause: true),
                odometerM: 12_450.0
            )
            let targetMps = overLimit ? 92.0 / 3.6 : 86.0 / 3.6
            let baseMs: Int64 = 10_000
            for i in 0..<14 {
                let t = baseMs + Int64(i * 1_000)
                s = SpeedActions.onSample(
                    s,
                    sample: LocationSample(
                        elapsedMs: t,
                        lat: 48.1374 + Double(i) * 0.00022,
                        lon: 11.5755,
                        hAccM: 4.0,
                        speedMps: targetMps,
                        speedAccMps: 0.4,
                        bearingDeg: 42.0,
                        bearingAccDeg: 4.0,
                        altMslM: 520.0,
                        vAccM: 3.0
                    )
                )
            }
            initialState = s
            let trip1 = uiTestTrip(startOffsetSec: -7_200, overLimit: true)
            let trip2 = uiTestTrip(startOffsetSec: -86_400, overLimit: false)
            let id1 = stores.saveTrip(trip1)
            let id2 = stores.saveTrip(trip2)
            initialTrips = [StoredTrip(id: id1, summary: trip1), StoredTrip(id: id2, summary: trip2)]
        } else {
            initialState = SpeedState.initial(
                settings: SpeedSettings(unit: unit),
                odometerM: 0.0
            )
            initialTrips = []
        }

        let openScreen = args.first(where: { $0.hasPrefix("--uitest-open=") })
            .map { String($0.dropFirst("--uitest-open=".count)).lowercased() }

        let store = SpeedStore(
            stores: stores,
            initialState: initialState,
            initialPrefs: prefs,
            initialTrips: initialTrips,
            locationAccess: access,
            servicesEnabled: servicesEnabled,
            isPreviewOrTest: true,
            isUITest: true,
            uiTestCanAsk: canAsk,
            uiTestDenyOnAllow: args.contains("--uitest-deny-on-allow"),
            uiTestOpenScreen: openScreen
        )
        if openScreen == "summary" {
            store.activeSummary = uiTestTrip(startOffsetSec: -420, overLimit: true)
        }
        return store
        #else
        return SpeedStore()
        #endif
    }

    #if DEBUG
    private static func uiTestTrip(startOffsetSec: TimeInterval, overLimit: Bool) -> TripSummary {
        var series: [SeriesPoint] = []
        var maxMps = 0.0
        var maxAtOffsetMs: Int64 = 0
        for i in 0..<24 {
            let base = 14.0 + 6.0 * (1.0 + sin(Double(i) / 3.8))
            let boost = (overLimit && i >= 9 && i <= 15) ? 9.0 * sin(Double(i - 9) / 6.0 * .pi) : 0.0
            let mps = max(2.0, base + boost)
            let offset = Int64(i * 15_000)
            if mps > maxMps {
                maxMps = mps
                maxAtOffsetMs = offset
            }
            series.append(SeriesPoint(offsetMs: offset, minMps: mps * 0.9, maxMps: mps, meanMps: mps * 0.95))
        }
        let endEpoch = Int64((Date().timeIntervalSince1970 + startOffsetSec) * 1000.0)
        return TripSummary(
            startEpochMs: endEpoch - 360_000,
            endEpochMs: endEpoch,
            durationMs: 360_000,
            movingMs: 335_000,
            distanceM: overLimit ? 7_420.0 : 5_180.0,
            maxMps: maxMps,
            maxAtOffsetMs: maxAtOffsetMs,
            altMinM: 510.0,
            altMaxM: 548.0,
            limitMps: 80.0 / 3.6,
            series: series,
            overLimit: overLimit ? [OverLimitSegment(startOffsetMs: 135_000, endOffsetMs: 225_000)] : []
        )
    }
    #endif
}
