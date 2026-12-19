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
    public private(set) var servicesEnabled: Bool = true
    public private(set) var activeSummary: TripSummary?

    public let stores: SpeedStores
    private let locationFeed: IosLocationFeed
    private let alertSink: IosAlertSink
    private var lastVibrations = 0
    private var lastChimes = 0
    private var lastSavedOdometerM = 0.0
    private var tickTask: Task<Void, Never>?
    private let ioQueue = DispatchQueue(label: "speedometer.io", qos: .utility)
    private var isForeground = false
    private let isPreviewOrTest: Bool

    public init(
        stores: SpeedStores = SpeedStores(),
        initialState: SpeedState? = nil,
        initialPrefs: AppPreferences? = nil,
        initialTrips: [StoredTrip]? = nil,
        locationAccess: LocationAccess? = nil,
        isPreviewOrTest: Bool = false
    ) {
        self.stores = stores
        self.isPreviewOrTest = isPreviewOrTest
        self.locationFeed = IosLocationFeed()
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
        }

        if let locationAccess {
            self.locationAccess = locationAccess
        } else if !isPreviewOrTest {
            self.locationAccess = locationFeed.access
            self.servicesEnabled = locationFeed.servicesEnabled
        } else {
            self.locationAccess = .precise
        }

        if !isPreviewOrTest {
            recoverCheckpoints()
            wireLocationFeed()
        }
    }

    public var canAskLocation: Bool {
        !isPreviewOrTest && locationFeed.canAsk
    }

    public func onForeground() {
        guard !isPreviewOrTest else { return }
        isForeground = true
        locationAccess = locationFeed.access
        servicesEnabled = locationFeed.servicesEnabled
        locationFeed.refreshServicesEnabled()
        updateIdleTimer()
        if locationAccess != .none {
            locationFeed.startUpdating()
        }
        startTickLoop()
    }

    public func onBackground() {
        guard !isPreviewOrTest else { return }
        isForeground = false
        tickTask?.cancel()
        tickTask = nil
        locationFeed.stopUpdating()
        UIApplication.shared.isIdleTimerDisabled = false
        persistCheckpoint(synchronous: true)
        persistOdometerIfNeeded(force: true)
    }

    public func requestLocationPermission() {
        guard !isPreviewOrTest else { return }
        prefs.locationAsked = true
        locationFeed.requestPermission()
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
        isPreviewOrTest ? state.nowMs : IosLocationFeed.uptimeMs()
    }

    private func wireLocationFeed() {
        locationFeed.onFix = { [weak self] sample in
            guard let self else { return }
            self.applyState(SpeedActions.onSample(self.state, sample: sample))
            self.persistOdometerIfNeeded(force: false)
        }
        locationFeed.onAuthorizationChanged = { [weak self] access, _ in
            guard let self else { return }
            self.locationAccess = access
            if access != .none && self.isForeground {
                self.locationFeed.startUpdating()
            } else if access == .none {
                self.locationFeed.stopUpdating()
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
}
