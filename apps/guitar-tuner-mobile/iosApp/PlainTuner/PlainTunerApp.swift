import PlainOssUI
import SwiftUI
import TunerCore
import UIKit

@main
struct PlainTunerApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store: TunerStore
    @State private var mic: MicAccess?
    @State private var requestInFlight = false
    @State private var refreshInFlight = false
    @State private var navPath: [TunerRoute] = []

    #if DEBUG
    private let uiTestConfig: UiTestLaunchConfig?
    #endif

    init() {
        #if DEBUG
        let config = UiTestLaunchConfig.current
        self.uiTestConfig = config
        if let config {
            let testStore = TunerStore(
                audio: StubAudioInput(),
                tones: StubTonePlayer(),
                settingsStore: UserDefaultsSettingsStore(defaults: UiTestLaunchConfig.makeEphemeralDefaults()),
                hapticOnLock: {}
            )
            if config.initialProblem != .none {
                testStore.setProblemForTesting(config.initialProblem)
            }
            if let seeded = config.seeded {
                UiTestLaunchConfig.applySeededState(seeded, to: testStore)
            }
            _store = State(initialValue: testStore)
            _mic = State(initialValue: config.micAccess)
            _navPath = State(initialValue: testStore.screen == .tuner ? [] : [testStore.screen])
            return
        }
        #endif
        _store = State(initialValue: TunerStore())
        _mic = State(initialValue: nil)
    }

    var body: some Scene {
        let isForeground = scenePhase != .background

        WindowGroup {
            TunerRootView(
                tuning: store.tuning,
                done: store.done,
                selected: store.selected,
                lockCount: store.lockCount,
                activeStringIndex: store.activeStringIndex,
                settings: store.settings,
                customTunings: store.customTunings,
                loaded: store.loaded,
                problem: store.problem,
                live: store.live,
                mic: mic,
                navPath: $navPath,
                onAction: dispatch,
                onRequestMic: askMic,
                onOpenSettings: openSystemSettings
            )
            .keepScreenOn(store.settings.keepScreenOn && isForeground)
            .preferredColorScheme(colorScheme(for: store.settings.theme))
            .task {
                #if DEBUG
                if uiTestConfig != nil { return }
                #endif
                refreshMic()
                syncListening(isForeground: isForeground)
            }
            .onChange(of: scenePhase) { _, phase in
                #if DEBUG
                if uiTestConfig != nil { return }
                #endif
                if phase == .background {
                    store.stopListening()
                    IosAudioSession.deactivate()
                } else if phase == .active {
                    refreshMic()
                }
                syncListening(isForeground: phase != .background)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                #if DEBUG
                if uiTestConfig != nil { return }
                #endif
                refreshMic()
            }
            .onChange(of: store.loaded) { _, _ in
                syncListening(isForeground: isForeground)
            }
            .onChange(of: mic) { _, _ in
                syncListening(isForeground: isForeground)
            }
            .onChange(of: store.screen) { _, newScreen in
                let targetPath: [TunerRoute] = (newScreen == .tuner) ? [] : [newScreen]
                if navPath != targetPath {
                    navPath = targetPath
                }
                syncListening(isForeground: isForeground)
            }
            .onChange(of: navPath) { oldPath, newPath in
                if newPath.count < oldPath.count, store.screen != .tuner {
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
        guard !requestInFlight, !refreshInFlight else { return }
        refreshInFlight = true
        Task { @MainActor in
            let access = await IosAudioSession.fetchMicAccess()
            refreshInFlight = false
            if !requestInFlight {
                mic = access
            }
        }
    }

    private func askMic() {
        guard !requestInFlight else { return }
        requestInFlight = true
        Task { @MainActor in
            _ = await IosAudioSession.requestMicPermission()
            let access = await IosAudioSession.fetchMicAccess()
            requestInFlight = false
            mic = access
        }
    }

    private func syncListening(isForeground: Bool) {
        #if DEBUG
        if uiTestConfig != nil { return }
        #endif
        let shouldListen = isForeground &&
            mic == .granted &&
            store.loaded &&
            store.screen == .tuner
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
    let tuning: Tuning
    let done: [Bool]
    let selected: Int
    let lockCount: Int
    let activeStringIndex: Int?
    let settings: TunerSettings
    let customTunings: [Tuning]
    let loaded: Bool
    let problem: InputProblem
    let live: LiveAudioModel
    let mic: MicAccess?
    @Binding var navPath: [TunerRoute]
    let onAction: (TunerAction) -> Void
    let onRequestMic: () -> Void
    let onOpenSettings: () -> Void

    @Environment(\.colorScheme) private var systemScheme

    init(
        tuning: Tuning,
        done: [Bool],
        selected: Int,
        lockCount: Int,
        activeStringIndex: Int?,
        settings: TunerSettings,
        customTunings: [Tuning],
        loaded: Bool,
        problem: InputProblem,
        live: LiveAudioModel,
        mic: MicAccess?,
        navPath: Binding<[TunerRoute]>,
        onAction: @escaping (TunerAction) -> Void,
        onRequestMic: @escaping () -> Void,
        onOpenSettings: @escaping () -> Void
    ) {
        self.tuning = tuning
        self.done = done
        self.selected = selected
        self.lockCount = lockCount
        self.activeStringIndex = activeStringIndex
        self.settings = settings
        self.customTunings = customTunings
        self.loaded = loaded
        self.problem = problem
        self.live = live
        self.mic = mic
        self._navPath = navPath
        self.onAction = onAction
        self.onRequestMic = onRequestMic
        self.onOpenSettings = onOpenSettings
    }

    init(
        state: TunerUiState,
        mic: MicAccess?,
        navPath: Binding<[TunerRoute]>,
        onAction: @escaping (TunerAction) -> Void,
        onRequestMic: @escaping () -> Void,
        onOpenSettings: @escaping () -> Void
    ) {
        self.init(
            tuning: state.tuning,
            done: state.done,
            selected: state.selected,
            lockCount: state.lockCount,
            activeStringIndex: TunerDisplayMath.activeStringIndex(
                reading: state.reading,
                mode: state.settings.mode,
                selected: state.selected
            ),
            settings: state.settings,
            customTunings: state.customTunings,
            loaded: state.loaded,
            problem: state.problem,
            live: LiveAudioModel(reading: state.reading, history: state.history),
            mic: mic,
            navPath: navPath,
            onAction: onAction,
            onRequestMic: onRequestMic,
            onOpenSettings: onOpenSettings
        )
    }

    var body: some View {
        let colors = TunerColors.resolve(settings.theme, systemScheme: systemScheme)
        Group {
            if !loaded {
                colors.background.ignoresSafeArea()
            } else {
                NavigationStack(path: $navPath) {
                    TunerView(
                        tuning: tuning,
                        done: done,
                        selected: selected,
                        lockCount: lockCount,
                        activeStringIndex: activeStringIndex,
                        settings: settings,
                        customTunings: customTunings,
                        problem: problem,
                        live: live,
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
                            SettingsView(settings: settings, onAction: onAction)
                        case .reference:
                            ReferenceView(
                                tuning: tuning,
                                naming: settings.naming,
                                onPlay: { onAction(.playReference(index: $0)) },
                                showUseMic: mic != .granted,
                                onUseMic: { if mic == .blocked { onOpenSettings() } else { onRequestMic() } },
                                onStopTone: { onAction(.stopTone) }
                            )
                        case .customTuning(let instrument):
                            let base = (tuning.instrument == instrument)
                                ? tuning
                                : (Tunings.presets(instrument).first ?? tuning)
                            CustomTuningView(
                                base: base,
                                naming: settings.naming,
                                onPlay: { onAction(.playNote(midi: $0)) },
                                onSave: { newTuning in
                                    onAction(.saveCustomTuning(newTuning))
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
