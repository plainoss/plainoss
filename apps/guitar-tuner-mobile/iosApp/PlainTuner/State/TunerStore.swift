import Dispatch
import Foundation
import Observation
import os
import TunerCore
import UIKit

struct TunerUiState: Equatable, Sendable {
    var tuning: Tuning
    var reading: TunerReading
    var done: [Bool]
    var selected: Int
    var lockCount: Int
    var history: [Float]
    var settings: TunerSettings
    var customTunings: [Tuning]
    var loaded: Bool
    var problem: InputProblem
    var screen: TunerRoute

    var allDone: Bool { !done.isEmpty && done.allSatisfy { $0 } }

    static func initial() -> TunerUiState {
        TunerUiState(
            tuning: Tunings.default,
            reading: TunerReading(),
            done: Array(repeating: false, count: Tunings.default.strings),
            selected: 0,
            lockCount: 0,
            history: [],
            settings: TunerSettings(),
            customTunings: [],
            loaded: false,
            problem: .none,
            screen: .tuner
        )
    }
}

private struct CaptureConfig: Equatable, Sendable {
    let tuning: Tuning
    let a4: Int
    let mode: DetectMode

    var targetsHz: [Double]? {
        if mode == .chromatic { return nil }
        var seen = Set<Int>()
        var uniq: [Int] = []
        for note in tuning.notes where seen.insert(note).inserted {
            uniq.append(note)
        }
        return uniq.map { Pitches.hz($0, a4: Double(a4)) }
    }
}

@MainActor
@Observable
final class TunerStore {
    nonisolated static let chunkSize = 1024
    nonisolated static let toneEchoMs: Int64 = 350
    nonisolated static let restartDelayMs: UInt64 = 500
    nonisolated static let maxAudioRestarts = 3
    nonisolated static let staleProgressMs: Int64 = 120_000

    private(set) var state: TunerUiState = .initial()

    private let audio: any AudioCapturing
    private let tones: any TonePlaying
    private let settingsStore: any SettingsStoring
    private let nowMs: @Sendable () -> Int64
    private let hapticOnLock: @MainActor () -> Void
    private let enableEchoMute: Bool

    private let engine = TunerEngine()
    private let captureConfigLock: OSAllocatedUnfairLock<CaptureConfig>
    private let mutedUntilLock = OSAllocatedUnfairLock<Int64>(initialState: 0)

    private var customTunings: [Tuning] = []
    private var settings: TunerSettings = TunerSettings()
    private var listenTask: Task<Void, Never>?
    private var stoppedAtMs: Int64?

    init(
        audio: any AudioCapturing = IosAudioInput(),
        tones: any TonePlaying = IosTonePlayer(),
        settingsStore: any SettingsStoring = UserDefaultsSettingsStore(),
        nowMs: @escaping @Sendable () -> Int64 = {
            Int64(DispatchTime.now().uptimeNanoseconds / 1_000_000)
        },
        hapticOnLock: @escaping @MainActor () -> Void = {
            let gen = UINotificationFeedbackGenerator()
            gen.notificationOccurred(.success)
        },
        enableEchoMute: Bool = true,
        loadImmediately: Bool = true
    ) {
        self.audio = audio
        self.tones = tones
        self.settingsStore = settingsStore
        self.nowMs = nowMs
        self.hapticOnLock = hapticOnLock
        self.enableEchoMute = enableEchoMute
        self.captureConfigLock = OSAllocatedUnfairLock(
            initialState: CaptureConfig(tuning: Tunings.default, a4: Int(Pitches.defaultA4), mode: .auto)
        )
        if loadImmediately {
            loadInitialState()
        }
    }

    func loadInitialState() {
        customTunings = settingsStore.loadCustomTunings()
        let saved = settingsStore.loadSettings()
        applySettings(saved, persist: false, markLoaded: true)
    }

    // MARK: - Listening Lifecycle

    func startListening() {
        guard listenTask == nil else { return }
        if let stopped = stoppedAtMs, nowMs() - stopped > Self.staleProgressMs {
            tuneAgain()
        }
        state.problem = .none

        let audio = self.audio
        let configLock = self.captureConfigLock
        let muteLock = self.mutedUntilLock
        let clock = self.nowMs

        listenTask = Task.detached(priority: .userInitiated) { [weak self] in
            var instrument: Instrument?
            var tracker: PitchTracker?
            var appliedConfig: CaptureConfig?
            var targetsHz: [Double]?
            var wasMuted = false
            var restarts = 0

            while !Task.isCancelled {
                do {
                    for try await chunk in audio.samples(chunkSize: Self.chunkSize) {
                        if Task.isCancelled { return }
                        restarts = 0

                        let cfg = configLock.withLock { $0 }
                        if tracker == nil || instrument != cfg.tuning.instrument {
                            instrument = cfg.tuning.instrument
                            tracker = PitchTracker(
                                sampleRate: audio.sampleRate,
                                windowSize: cfg.tuning.instrument.needsLongWindow ? 8192 : 4096,
                                options: .stringLed
                            )
                            appliedConfig = nil
                        }
                        guard let t = tracker else { continue }
                        if cfg != appliedConfig {
                            appliedConfig = cfg
                            targetsHz = cfg.targetsHz
                        }
                        t.targetsHz = targetsHz

                        guard var reading = t.process(chunk) else { continue }
                        let now = clock()
                        let mutedUntil = muteLock.withLock { $0 }
                        if now < mutedUntil {
                            wasMuted = true
                            reading = PitchReading(hz: nil, clarity: reading.clarity, levelDb: reading.levelDb, noisy: reading.noisy)
                        } else if wasMuted {
                            wasMuted = false
                            t.reset()
                            reading = PitchReading(hz: nil, clarity: reading.clarity, levelDb: reading.levelDb, noisy: reading.noisy)
                        }

                        await MainActor.run { [weak self] in
                            guard let self, self.listenTask != nil, !Task.isCancelled else { return }
                            self.receiveReading(reading, at: now)
                        }
                    }
                    return
                } catch is CancellationError {
                    return
                } catch {
                    if restarts >= Self.maxAudioRestarts {
                        await MainActor.run { [weak self] in
                            guard let self, self.listenTask != nil, !Task.isCancelled else { return }
                            self.markMicUnavailable()
                        }
                        return
                    }
                    restarts += 1
                    tracker = nil
                    appliedConfig = nil
                    try? await Task.sleep(for: .milliseconds(Self.restartDelayMs))
                }
            }
        }
    }

    func stopListening() {
        if listenTask != nil {
            stoppedAtMs = nowMs()
        }
        listenTask?.cancel()
        listenTask = nil
        audio.stop()
        tones.stop()
    }

    func stopTone() {
        tones.stop()
    }

    // MARK: - Actions

    func selectTuning(_ id: String) {
        updateSettings { $0.tuningId = id }
    }

    func setMode(_ mode: DetectMode) {
        updateSettings { $0.mode = mode }
    }

    func setA4(_ a4: Int) {
        let clamped = min(max(a4, Pitches.minA4), Pitches.maxA4)
        updateSettings { $0.a4 = clamped }
    }

    func setDisplayStyle(_ style: DisplayStyle) {
        updateSettings { $0.style = style }
    }

    func setTolerance(_ toleranceCents: Int) {
        guard TunerSettings.tolerances.contains(toleranceCents) else { return }
        updateSettings { $0.toleranceCents = toleranceCents }
    }

    func setAutoAdvance(_ enabled: Bool) {
        updateSettings { $0.autoAdvance = enabled }
    }

    func setHaptics(_ enabled: Bool) {
        updateSettings { $0.haptics = enabled }
    }

    func setLockSound(_ enabled: Bool) {
        updateSettings { $0.lockSound = enabled }
    }

    func setKeepScreenOn(_ enabled: Bool) {
        updateSettings { $0.keepScreenOn = enabled }
    }

    func setToneKind(_ tone: ToneKind) {
        updateSettings { $0.tone = tone }
    }

    func setNoteNaming(_ naming: NoteNaming) {
        updateSettings { $0.naming = naming }
    }

    func setLeftHanded(_ enabled: Bool) {
        updateSettings { $0.leftHanded = enabled }
    }

    func setTheme(_ theme: ThemeChoice) {
        updateSettings { $0.theme = theme }
    }

    /// Ephemeral Pick mode on string peg tap: not persisted to disk so next launch restores saved mode.
    func selectString(_ index: Int) {
        if settings.mode != .pick {
            settings.mode = .pick
            state.settings = settings
            engine.updateSettings(settings)
        }
        engine.select(index)
        syncConfigLock()
        publishEngineState(previousLock: state.lockCount)
    }

    func tuneAgain() {
        engine.clearProgress()
        publishEngineState(previousLock: state.lockCount)
    }

    func playReference(_ index: Int) {
        let notes = engine.tuning.notes
        guard (0..<notes.count).contains(index) else { return }
        playNote(notes[index])
    }

    func playNote(_ midi: Int) {
        let hz = Pitches.hz(midi, a4: Double(settings.a4))
        let kind = settings.tone
        let rate = tones.sampleRate
        let seconds = (kind == .pluck) ? 3.0 : 2.5
        let samples: [Float] = switch kind {
        case .pluck: ToneSynth.pluck(hz: hz, sampleRate: rate, seconds: seconds)
        case .sine: ToneSynth.sine(hz: hz, sampleRate: rate, seconds: seconds)
        }
        playMuted(samples, seconds: seconds)
    }

    func saveCustomTuning(_ tuning: Tuning) {
        let clean = TunerDisplayMath.sanitizeCustomTuningName(tuning.name)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let finalName = clean.isEmpty ? "My tuning" : clean
        let saved = Tuning(id: tuning.id, name: finalName, instrument: tuning.instrument, notes: tuning.notes, custom: true)
        customTunings = customTunings.filter { $0.id != saved.id } + [saved]
        settingsStore.saveCustomTunings(customTunings)
        updateSettings { $0.tuningId = saved.id }
    }

    func deleteCustomTuning(_ id: String) {
        customTunings = customTunings.filter { $0.id != id }
        settingsStore.saveCustomTunings(customTunings)
        if settings.tuningId == id {
            updateSettings { $0.tuningId = Tunings.default.id }
        } else {
            state.customTunings = customTunings
        }
    }

    func restoreCustomTuning(_ tuning: Tuning, select: Bool) {
        let restored = Tuning(id: tuning.id, name: tuning.name, instrument: tuning.instrument, notes: tuning.notes, custom: true)
        customTunings = customTunings.filter { $0.id != restored.id } + [restored]
        settingsStore.saveCustomTunings(customTunings)
        if select {
            updateSettings { $0.tuningId = restored.id }
        } else {
            state.customTunings = customTunings
        }
    }

    func navigate(to route: TunerRoute) {
        if state.screen != route {
            state.screen = route
        }
    }

    func navigateBack() {
        if state.screen == .reference {
            tones.stop()
        }
        if state.screen != .tuner {
            state.screen = .tuner
        }
    }

    /// Test hook allowing deterministic reading injection without hardware audio capture.
    func injectReadingForTesting(_ reading: PitchReading, at timeMs: Int64) {
        receiveReading(reading, at: timeMs)
    }

    // MARK: - Internal Helpers

    private func updateSettings(_ transform: (inout TunerSettings) -> Void) {
        var next = settings
        transform(&next)
        applySettings(next, persist: true, markLoaded: state.loaded)
    }

    private func applySettings(_ proposed: TunerSettings, persist: Bool, markLoaded: Bool) {
        let old = settings
        let tuning = Tunings.find(proposed.tuningId, custom: customTunings) ?? Tunings.default
        var fixed = proposed
        if tuning.id != proposed.tuningId {
            fixed.tuningId = tuning.id
        }
        if fixed.tuningId != old.tuningId && state.loaded {
            let merged = ([old.tuningId] + old.recentTunings).filter { $0 != fixed.tuningId }
            var unique: [String] = []
            for id in merged where !unique.contains(id) {
                unique.append(id)
                if unique.count >= TunerSettings.recentCount { break }
            }
            fixed.recentTunings = unique
        }

        engine.setTuning(tuning)
        engine.updateSettings(fixed)
        settings = fixed
        syncConfigLock()

        let es = engine.state
        state = TunerUiState(
            tuning: es.tuning,
            reading: es.reading,
            done: es.done,
            selected: es.selected,
            lockCount: es.lockCount,
            history: es.history,
            settings: fixed,
            customTunings: customTunings,
            loaded: markLoaded || state.loaded,
            problem: state.problem,
            screen: state.screen
        )
        if persist && fixed != old {
            settingsStore.saveSettings(fixed)
        }
    }

    private func syncConfigLock() {
        let cfg = CaptureConfig(tuning: engine.tuning, a4: settings.a4, mode: settings.mode)
        captureConfigLock.withLock { $0 = cfg }
    }

    private func receiveReading(_ reading: PitchReading, at timeMs: Int64) {
        let prevLock = state.lockCount
        _ = engine.onReading(reading, nowMs: timeMs)
        publishEngineState(previousLock: prevLock)
    }

    private func publishEngineState(previousLock: Int) {
        let es = engine.state
        state.tuning = es.tuning
        state.reading = es.reading
        state.done = es.done
        state.selected = es.selected
        state.lockCount = es.lockCount
        state.history = es.history

        if es.lockCount > previousLock {
            if settings.haptics {
                hapticOnLock()
            }
            if settings.lockSound {
                let blip = ToneSynth.sine(hz: 1760.0, sampleRate: tones.sampleRate, seconds: 0.09)
                playMuted(blip, seconds: 0.09)
            }
        }
    }

    private func markMicUnavailable() {
        listenTask = nil
        state.problem = .micUnavailable
    }

    private func playMuted(_ samples: [Float], seconds: Double) {
        if enableEchoMute {
            let until = nowMs() + Int64(seconds * 1000.0) + Self.toneEchoMs
            mutedUntilLock.withLock { $0 = until }
        }
        tones.play(samples)
    }
}
