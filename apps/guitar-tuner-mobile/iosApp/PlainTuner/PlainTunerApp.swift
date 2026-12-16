import PlainOssUI
import PlainTunerShared
import SwiftUI
import UIKit

@main
struct PlainTunerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var observer: StoreObserver<TunerUiState>
    @State private var mic: MicAccess
    @State private var requestInFlight = false
    @State private var navPath: [TunerRoute] = []

    private let store: TunerStore

    init() {
        let store = IosTuner.shared.store
        self.store = store
        _mic = State(initialValue: IosTuner.shared.micAccess())
        _observer = State(
            initialValue: StoreObserver(
                initialState: store.state.value,
                states: store.state,
                effects: store.effects
            ) { effect in
                switch onEnum(of: effect) {
                case .triggerLockFeedback(let fb):
                    if fb.haptics {
                        let gen = UINotificationFeedbackGenerator()
                        gen.notificationOccurred(.success)
                    }
                case .requestMicPermission, .openSystemSettings:
                    break
                }
            }
        )
    }

    var body: some Scene {
        let state = observer.state
        let settings = state.settings
        let isForeground = scenePhase != .background

        WindowGroup {
            TunerRootView(
                state: state,
                mic: mic,
                navPath: $navPath,
                onAction: { store.dispatch(action: $0) },
                onRequestMic: askMic,
                onOpenSettings: openSystemSettings
            )
            .keepScreenOn(settings.keepScreenOn && isForeground)
            .preferredColorScheme(colorScheme(for: settings.theme))
            .onChange(of: scenePhase) { _, phase in
                if phase == .background {
                    IosTuner.shared.stopAndDeactivateAudio()
                } else if phase == .active {
                    refreshMic()
                }
                syncListening(state: state, isForeground: phase != .background)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                refreshMic()
            }
            .onChange(of: state.loaded) { _, _ in
                syncListening(state: state, isForeground: isForeground)
            }
            .onChange(of: mic) { _, _ in
                syncListening(state: state, isForeground: isForeground)
            }
            .onChange(of: state.screen) { _, newScreen in
                let targetPath: [TunerRoute] = (newScreen == .tuner) ? [] : [newScreen]
                if navPath != targetPath {
                    navPath = targetPath
                }
                syncListening(state: state, isForeground: isForeground)
            }
            .onChange(of: navPath) { oldPath, newPath in
                if newPath.count < oldPath.count, state.screen != .tuner {
                    store.dispatch(action: TunerUiActionNavigateBack())
                }
            }
        }
    }

    private func colorScheme(for theme: ThemeChoice) -> ColorScheme? {
        switch theme {
        case .system: return nil
        case .light: return .light
        case .dark, .black: return .dark
        }
    }

    private func refreshMic() {
        guard !requestInFlight else { return }
        mic = IosTuner.shared.micAccess()
    }

    private func askMic() {
        guard !requestInFlight else { return }
        requestInFlight = true
        IosTuner.shared.requestMicPermission { _ in
            requestInFlight = false
            mic = IosTuner.shared.micAccess()
        }
    }

    private func syncListening(state: TunerUiState, isForeground: Bool) {
        let shouldListen = isForeground &&
            mic == .granted &&
            state.loaded &&
            state.screen == .tuner
        store.dispatch(action: shouldListen ? TunerUiActionStartListening() : TunerUiActionStopListening())
    }

    private func openSystemSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }
}

struct TunerRootView: View {
    let state: TunerUiState
    let mic: MicAccess
    @Binding var navPath: [TunerRoute]
    let onAction: (TunerUiAction) -> Void
    let onRequestMic: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.colorScheme) private var systemScheme

    var body: some View {
        let colors = TunerColors.resolve(state.settings.theme, systemScheme: systemScheme)
        Group {
            if !state.loaded {
                colors.background.ignoresSafeArea()
            } else {
                NavigationStack(path: $navPath) {
                    TunerView(
                        state: state,
                        mic: mic,
                        onAction: onAction,
                        onRequestMic: onRequestMic,
                        onOpenSettings: onOpenSettings
                    )
                    .navigationDestination(for: TunerRoute.self) { route in
                        switch route {
                        case .tuner:
                            EmptyView()
                        case .settings:
                            SettingsView(settings: state.settings, onAction: onAction)
                        case .reference:
                            ReferenceView(
                                tuning: state.tuning,
                                naming: state.settings.naming,
                                onPlay: { onAction(TunerUiActionPlayReference(index: $0)) },
                                showUseMic: mic != .granted,
                                onUseMic: { if mic == .blocked { onOpenSettings() } else { onRequestMic() } }
                            )
                        case .customTuning:
                            CustomTuningView(
                                base: state.tuning,
                                naming: state.settings.naming,
                                onPlay: { onAction(TunerUiActionPlayNote(midi: $0)) },
                                onSave: { tuning in
                                    onAction(TunerUiActionSaveCustomTuning(tuning: tuning))
                                    onAction(TunerUiActionNavigateBack())
                                }
                            )
                        }
                    }
                }
            }
        }
        .observeReduceMotion()
        .adaptiveWindowWidthClass()
        .environment(\.tunerColors, colors)
        .tint(colors.tuned)
    }
}
