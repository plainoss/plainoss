import PlainOssUI
import SpeedometerShared
import SwiftUI
import UIKit

enum SpeedRoute: Hashable {
    case history
    case settings
    case tripDetail(String)
}

@main
struct SpeedometerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var observer: StoreObserver<SpeedUiState>
    @State private var navPath: [SpeedRoute] = []
    @State private var hudOpen = false
    @State private var canRequestTempFullAccuracy = false

    private let store: SpeedController

    init() {
        IosSpeedometer.shared.configureRegion(regionCode: Locale.current.region?.identifier)
        let store = IosSpeedometer.shared.store
        self.store = store
        _canRequestTempFullAccuracy = State(initialValue: IosSpeedometer.shared.locationFeed.canRequestTemporaryFullAccuracy)
        _observer = State(
            initialValue: StoreObserver(
                initialState: store.state.value,
                states: store.state,
                effects: store.effects
            ) { effect in
                switch onEnum(of: effect) {
                case .tripStarted:
                    let gen = UIImpactFeedbackGenerator(style: .light)
                    gen.impactOccurred()
                }
            }
        )
    }

    var body: some Scene {
        let ui = observer.state
        let isForeground = scenePhase != .background

        WindowGroup {
            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {
                Color.black.ignoresSafeArea()
            } else {
                SpeedometerRootView(
                    ui: ui,
                    navPath: $navPath,
                    hudOpen: $hudOpen,
                    canRequestTemporaryFullAccuracy: canRequestTempFullAccuracy,
                    onAction: { store.dispatch(action: $0) },
                    onRequestLocation: requestLocation,
                    onRequestTemporaryFullAccuracy: requestTemporaryFullAccuracy,
                    onOpenAppSettings: openAppSettings,
                    onOpenLocationSettings: openLocationSettings
                )
                .keepScreenOn(ui.app.keepScreenOn && isForeground)
                .preferredColorScheme(.dark)
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        IosSpeedometer.shared.startSession()
                        canRequestTempFullAccuracy = IosSpeedometer.shared.locationFeed.canRequestTemporaryFullAccuracy
                        store.dispatch(action: SpeedUiActionRefreshLocation())
                    } else if phase == .background {
                        IosSpeedometer.shared.brightnessManager.setBrightness(level: nil)
                        IosSpeedometer.shared.stopSessionAndFlushInBackground()
                    }
                }
                .onChange(of: ui.location) { _, _ in
                    canRequestTempFullAccuracy = IosSpeedometer.shared.locationFeed.canRequestTemporaryFullAccuracy
                }
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.willTerminateNotification)) { _ in
                    IosSpeedometer.shared.brightnessManager.setBrightness(level: nil)
                }
            }
        }
    }

    private func requestLocation() {
        let feed = IosSpeedometer.shared.locationFeed
        if feed.canAsk {
            feed.requestPermission()
        } else {
            openAppSettings()
        }
    }

    private func requestTemporaryFullAccuracy() {
        IosSpeedometer.shared.locationFeed.requestTemporaryFullAccuracy(purposeKey: "SpeedMeasurement") {
            canRequestTempFullAccuracy = IosSpeedometer.shared.locationFeed.canRequestTemporaryFullAccuracy
            store.dispatch(action: SpeedUiActionRefreshLocation())
        }
    }

    private func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    private func openLocationSettings() {
        openAppSettings()
    }
}

struct SpeedometerRootView: View {
    let ui: SpeedUiState
    @Binding var navPath: [SpeedRoute]
    @Binding var hudOpen: Bool
    let canRequestTemporaryFullAccuracy: Bool
    let onAction: (SpeedUiAction) -> Void
    let onRequestLocation: () -> Void
    let onRequestTemporaryFullAccuracy: () -> Void
    let onOpenAppSettings: () -> Void
    let onOpenLocationSettings: () -> Void

    var body: some View {
        let colors = SpeedColors.resolve(trueBlack: ui.app.trueBlack)

        Group {
            if !ui.ready {
                colors.background.ignoresSafeArea()
            } else if let finished = ui.finished {
                NavigationStack {
                    TripSummaryView(
                        finished: finished,
                        unit: ui.speed.settings.unit,
                        saveHistory: ui.app.saveHistory,
                        onSave: { onAction(SpeedUiActionSaveFinishedTrip()) },
                        onDiscard: { onAction(SpeedUiActionDiscardFinishedTrip()) },
                        onDone: { onAction(SpeedUiActionDismissFinishedTrip()) }
                    )
                }
            } else {
                NavigationStack(path: $navPath) {
                    LiveView(
                        ui: ui,
                        canRequestTemporaryFullAccuracy: canRequestTemporaryFullAccuracy,
                        onAction: onAction,
                        onHud: { hudOpen = true },
                        onHistory: { navPath.append(.history) },
                        onSettings: { navPath.append(.settings) },
                        onRequestLocation: onRequestLocation,
                        onRequestTemporaryFullAccuracy: onRequestTemporaryFullAccuracy,
                        onOpenAppSettings: onOpenAppSettings,
                        onOpenLocationSettings: onOpenLocationSettings
                    )
                    .navigationDestination(for: SpeedRoute.self) { route in
                        switch route {
                        case .history:
                            HistoryView(
                                trips: ui.trips,
                                unit: ui.speed.settings.unit,
                                saveHistory: ui.app.saveHistory,
                                onRefresh: { onAction(SpeedUiActionRefreshTrips()) },
                                onOpen: { navPath.append(.tripDetail($0)) },
                                onDeleteAll: { onAction(SpeedUiActionDeleteAllTrips()) }
                            )
                        case .settings:
                            SettingsView(ui: ui, onAction: onAction)
                        case .tripDetail(let id):
                            TripDetailView(
                                tripId: id,
                                trips: ui.trips,
                                unit: ui.speed.settings.unit,
                                onRefresh: { onAction(SpeedUiActionRefreshTrips()) },
                                onDelete: { onAction(SpeedUiActionDeleteTrip(id: $0)) },
                                onBack: {
                                    if !navPath.isEmpty { navPath.removeLast() }
                                }
                            )
                        }
                    }
                }
            }
        }
        .environment(\.speedColors, colors)
        .environment(\.colorScheme, .dark)
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .tint(colors.amber)
        .fullScreenCover(isPresented: $hudOpen) {
            HudView(
                state: ui.speed,
                boost: ui.app.hudBoost,
                showHint: !ui.app.hudHintSeen,
                onHintShown: { onAction(SpeedUiActionMarkHudHintSeen()) },
                onExit: { hudOpen = false }
            )
            .environment(\.speedColors, colors)
            .observeReduceMotion()
            .preferredColorScheme(.dark)
        }
    }
}
