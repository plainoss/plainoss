import PlainOssUI
import SwiftUI
import TunerCore
import UIKit

@main
struct PlainTunerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = TunerStore()
    @State private var mic: MicAccess = IosAudioSession.micAccess()
    @State private var requestInFlight = false
    @State private var navPath: [TunerRoute] = []

    var body: some Scene {
        let state = store.state
        let settings = state.settings
        let isForeground = scenePhase != .background

        WindowGroup {
            TunerRootView(
                state: state,
                mic: mic,
                navPath: $navPath,
                onAction: dispatch,
                onRequestMic: askMic,
                onOpenSettings: openSystemSettings
            )
            .keepScreenOn(settings.keepScreenOn && isForeground)
            .preferredColorScheme(colorScheme(for: settings.theme))
            .onAppear {
                refreshMic()
                syncListening(state: state, isForeground: isForeground)
            }
            .onChange(of: scenePhase) { _, phase in
                if phase == .background {
                    store.stopListening()
                    IosAudioSession.deactivate()
                } else if phase == .active {
                    refreshMic()
                }
                syncListening(state: store.state, isForeground: phase != .background)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                refreshMic()
            }
            .onChange(of: state.loaded) { _, _ in
                syncListening(state: store.state, isForeground: isForeground)
            }
            .onChange(of: mic) { _, _ in
                syncListening(state: store.state, isForeground: isForeground)
            }
            .onChange(of: state.screen) { _, newScreen in
                let targetPath: [TunerRoute] = (newScreen == .tuner) ? [] : [newScreen]
                if navPath != targetPath {
                    navPath = targetPath
                }
                syncListening(state: store.state, isForeground: isForeground)
            }
            .onChange(of: navPath) { oldPath, newPath in
                if newPath.count < oldPath.count, store.state.screen != .tuner {
                    store.navigateBack()
                }
            }
        }
    }

    private func dispatch(_ action: TunerAction) {
        switch action {
        case .startListening: store.startListening()
        case .stopListening: store.stopListening()
        case .stopTone: store.stopTone()
        case .selectTuning(let id): store.selectTuning(id)
        case .setMode(let mode): store.setMode(mode)
        case .selectString(let index): store.selectString(index)
        case .tuneAgain: store.tuneAgain()
        case .playReference(let index): store.playReference(index)
        case .playNote(let midi): store.playNote(midi)
        case .saveCustomTuning(let tuning): store.saveCustomTuning(tuning)
        case .deleteCustomTuning(let id): store.deleteCustomTuning(id)
        case .restoreCustomTuning(let tuning, let select): store.restoreCustomTuning(tuning, select: select)
        case .setA4(let a4): store.setA4(a4)
        case .setDisplayStyle(let style): store.setDisplayStyle(style)
        case .setTolerance(let tol): store.setTolerance(tol)
        case .setAutoAdvance(let enabled): store.setAutoAdvance(enabled)
        case .setHaptics(let enabled): store.setHaptics(enabled)
        case .setLockSound(let enabled): store.setLockSound(enabled)
        case .setKeepScreenOn(let enabled): store.setKeepScreenOn(enabled)
        case .setToneKind(let tone): store.setToneKind(tone)
        case .setNoteNaming(let naming): store.setNoteNaming(naming)
        case .setLeftHanded(let enabled): store.setLeftHanded(enabled)
        case .setTheme(let theme): store.setTheme(theme)
        case .navigate(let route): store.navigate(to: route)
        case .navigateBack: store.navigateBack()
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
        mic = IosAudioSession.micAccess()
    }

    private func askMic() {
        guard !requestInFlight else { return }
        requestInFlight = true
        Task { @MainActor in
            _ = await IosAudioSession.requestMicPermission()
            requestInFlight = false
            mic = IosAudioSession.micAccess()
        }
    }

    private func syncListening(state: TunerUiState, isForeground: Bool) {
        let shouldListen = isForeground &&
            mic == .granted &&
            state.loaded &&
            state.screen == .tuner
        if shouldListen {
            store.startListening()
        } else {
            store.stopListening()
        }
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
    let onAction: (TunerAction) -> Void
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
                                onPlay: { onAction(.playReference(index: $0)) },
                                showUseMic: mic != .granted,
                                onUseMic: { if mic == .blocked { onOpenSettings() } else { onRequestMic() } }
                            )
                        case .customTuning:
                            CustomTuningView(
                                base: state.tuning,
                                naming: state.settings.naming,
                                onPlay: { onAction(.playNote(midi: $0)) },
                                onSave: { tuning in
                                    onAction(.saveCustomTuning(tuning))
                                    onAction(.navigateBack)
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
