import os
import PlainOssSnapshotTesting
import SwiftUI
import TunerCore
import UIKit
import XCTest
@testable import PlainTuner
import AVFoundation

private final class FakeAudioInput: AudioCapturing, @unchecked Sendable {
    let sampleRate: Int
    private let lock = OSAllocatedUnfairLock<(AsyncThrowingStream<[Float], Error>.Continuation?, [Error])>(initialState: (nil, []))
    private let startLock = OSAllocatedUnfairLock<Int>(initialState: 0)

    var startCount: Int {
        startLock.withLockUnchecked { $0 }
    }

    init(sampleRate: Int = 48_000, queuedErrors: [Error] = []) {
        self.sampleRate = sampleRate
        lock.withLockUnchecked { $0.1 = queuedErrors }
    }

    func samples(chunkSize: Int) -> AsyncThrowingStream<[Float], Error> {
        startLock.withLockUnchecked { $0 += 1 }
        return AsyncThrowingStream { continuation in
            let nextError: Error? = lock.withLockUnchecked { state in
                if !state.1.isEmpty {
                    return state.1.removeFirst()
                }
                state.0 = continuation
                return nil
            }
            if let nextError {
                continuation.finish(throwing: nextError)
            }
        }
    }

    func push(_ samples: [Float], chunkSize: Int = 1024) {
        let cont = lock.withLockUnchecked { $0.0 }
        var idx = 0
        while idx + chunkSize <= samples.count {
            cont?.yield(Array(samples[idx..<(idx + chunkSize)]))
            idx += chunkSize
        }
    }

    func finish() {
        let cont = lock.withLockUnchecked { state -> AsyncThrowingStream<[Float], Error>.Continuation? in
            let old = state.0
            state.0 = nil
            return old
        }
        cont?.finish()
    }

    func stop() {
        finish()
    }
}

private final class FakeTonePlayer: TonePlaying, @unchecked Sendable {
    let sampleRate: Int = 48_000
    private let lock = OSAllocatedUnfairLock<([[Float]], Int)>(initialState: ([], 0))

    var playedBuffers: [[Float]] {
        lock.withLockUnchecked { $0.0 }
    }

    var stopCount: Int {
        lock.withLockUnchecked { $0.1 }
    }

    func play(_ samples: [Float]) {
        lock.withLockUnchecked { $0.0.append(samples) }
    }

    func stop() {
        lock.withLockUnchecked { $0.1 += 1 }
    }
}

final class PlainTunerTests: XCTestCase {
    func testUserDefaultsSettingsStoreRoundTripAndCorruptFallback() throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let store = UserDefaultsSettingsStore(defaults: defaults)
        XCTAssertEqual(store.loadSettings(), TunerSettings())
        XCTAssertEqual(store.loadCustomTunings(), [])

        let expectedSettings = TunerSettings(
            a4: 432,
            tuningId: "dropd",
            mode: .pick,
            style: .strobe,
            toleranceCents: 1,
            autoAdvance: false,
            haptics: false,
            lockSound: true,
            keepScreenOn: false,
            tone: .sine,
            theme: .black,
            naming: .german,
            leftHanded: true,
            onboarded: true,
            recentTunings: ["std", "bass4"]
        )
        store.saveSettings(expectedSettings)
        XCTAssertEqual(store.loadSettings(), expectedSettings)

        let custom = [
            Tuning(id: "c1", name: "Open G", instrument: .guitar, notes: [38, 43, 50, 55, 59, 62], custom: true)
        ]
        store.saveCustomTunings(custom)
        XCTAssertEqual(store.loadCustomTunings(), custom)

        // Corrupt values fall back to safe defaults without crashing
        defaults.set(["a4": "999", "mode": "Bogus", "style": "Bogus", "tolerance": "42"], forKey: "tuner_settings_v1")
        let recovered = store.loadSettings()
        XCTAssertEqual(recovered.a4, Int(Pitches.defaultA4))
        XCTAssertEqual(recovered.mode, .auto)
        XCTAssertEqual(recovered.style, .dial)
        XCTAssertEqual(recovered.toleranceCents, 3)
    }

    @MainActor
    func testEphemeralPickDoesNotPersistAndDeleteUndoRestoresCustomTuning() throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let persistence = UserDefaultsSettingsStore(defaults: defaults)
        let store = TunerStore(
            audio: FakeAudioInput(),
            tones: FakeTonePlayer(),
            settingsStore: persistence,
            hapticOnLock: {}
        )

        XCTAssertEqual(store.state.settings.mode, .auto)
        store.selectString(2)
        XCTAssertEqual(store.state.settings.mode, .pick)
        XCTAssertEqual(store.state.selected, 2)
        // Stored preference on disk remains .auto (ephemeral Pick)
        XCTAssertEqual(persistence.loadSettings().mode, .auto)

        // Save, select, delete, then restore custom tuning
        let custom = Tuning(id: "custom-dad", name: "DADGAD Copy", instrument: .guitar, notes: [38, 45, 50, 55, 57, 62], custom: true)
        store.saveCustomTuning(custom)
        XCTAssertEqual(store.state.tuning.id, "custom-dad")
        XCTAssertEqual(store.state.customTunings.count, 1)

        store.deleteCustomTuning("custom-dad")
        XCTAssertEqual(store.state.tuning.id, Tunings.default.id)
        XCTAssertTrue(store.state.customTunings.isEmpty)

        store.restoreCustomTuning(custom, select: true)
        XCTAssertEqual(store.state.tuning.id, "custom-dad")
        XCTAssertEqual(store.state.customTunings.count, 1)
    }

    @MainActor
    func testEchoMuteAndStaleProgressReset() async throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        final class Clock: @unchecked Sendable {
            private let lock = OSAllocatedUnfairLock<Int64>(initialState: 1_000)
            var now: Int64 {
                get { lock.withLockUnchecked { $0 } }
                set { lock.withLockUnchecked { $0 = newValue } }
            }
        }

        let clock = Clock()
        let fakeAudio = FakeAudioInput(sampleRate: 48_000)
        let fakeTones = FakeTonePlayer()
        let store = TunerStore(
            audio: fakeAudio,
            tones: fakeTones,
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            nowMs: { clock.now },
            hapticOnLock: {},
            enableEchoMute: true
        )

        // Lock string 0 directly, then verify stale reset after >120_000 ms
        store.startListening()
        try await Task.sleep(for: .milliseconds(50))
        store.injectReadingForTesting(PitchReading(hz: Pitches.hz(40), clarity: 0.95, levelDb: -20), at: 0)
        store.injectReadingForTesting(PitchReading(hz: Pitches.hz(40), clarity: 0.95, levelDb: -20), at: 500)
        XCTAssertTrue(store.state.done[0])

        store.stopListening()
        clock.now += TunerStore.staleProgressMs + 1
        store.startListening()
        try await Task.sleep(for: .milliseconds(50))
        XCTAssertFalse(store.state.done[0], "Stale progress (>120s) should reset when listening resumes")

        // Trigger a reference tone (mutes incoming readings for toneDuration + 350ms) and feed E2 audio
        let mutedHistoryStart = store.state.history.count
        store.playReference(0)
        for _ in 0..<40 where fakeTones.playedBuffers.isEmpty {
            try await Task.sleep(for: .milliseconds(15))
        }
        XCTAssertEqual(fakeTones.playedBuffers.count, 1)

        var sineE2 = [Float](repeating: 0, count: 24 * 1024)
        let omega = 2.0 * Double.pi * Pitches.hz(40) / 48_000.0
        for i in 0..<sineE2.count {
            sineE2[i] = Float(0.5 * sin(omega * Double(i)))
        }
        // Push 8 chunks (5 hops after 4096-sample window fill) while muted and wait for all 5 hops to finish
        fakeAudio.push(Array(sineE2.prefix(8 * 1024)))
        for _ in 0..<200 where store.state.history.count < mutedHistoryStart + 5 {
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertGreaterThanOrEqual(store.state.history.count, mutedHistoryStart + 5)
        XCTAssertFalse(store.state.reading.hasSignal, "Microphone reading must be suppressed during echo mute window")

        // After echo mute expires, feed a full E2 burst and confirm tracker resets and detects cleanly
        clock.now += 4_000
        fakeAudio.push(sineE2)
        for _ in 0..<200 where !store.state.reading.hasSignal {
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertTrue(store.state.reading.hasSignal, "Microphone reading should resume after echo mute expires")
        XCTAssertEqual(store.state.reading.targetIndex, 0)
        store.stopListening()
    }

    func testStrobePhaseTrackerIsContinuousAndResetsWhenInactive() {
        let tracker = StrobePhaseTracker()
        let t0 = Date(timeIntervalSince1970: 1000)
        let p0 = tracker.advance(to: t0, cents: 20.0, active: true)
        XCTAssertEqual(p0, 0.0, accuracy: 1e-9)

        let t1 = t0.addingTimeInterval(0.016)
        let p1 = tracker.advance(to: t1, cents: 20.0, active: true)
        XCTAssertEqual(p1, 20.0 * 1.1 * 0.016, accuracy: 1e-6)

        // Changing cents later must integrate smoothly from p1 rather than jumping by (t2 - t0) * newCents
        let t2 = t1.addingTimeInterval(0.016)
        let p2 = tracker.advance(to: t2, cents: -10.0, active: true)
        let expectedP2 = p1 + (-10.0 * 1.1 * 0.016)
        XCTAssertEqual(p2, expectedP2, accuracy: 1e-6)

        // Large time gap is clamped to 0.05s per frame
        let t3 = t2.addingTimeInterval(2.0)
        let p3 = tracker.advance(to: t3, cents: 100.0, active: true)
        XCTAssertEqual(p3, expectedP2 + 100.0 * 1.1 * 0.05, accuracy: 1e-6)

        // Pausing resets phase cleanly
        XCTAssertEqual(tracker.advance(to: t3, cents: 100.0, active: false), 0.0, accuracy: 1e-9)
    }

    func testAnimatableShapesMath() {
        var needle = DialNeedleShape(angleDegrees: -15)
        XCTAssertEqual(needle.animatableData, -15, accuracy: 1e-9)
        needle.animatableData = 30
        XCTAssertEqual(needle.angleDegrees, 30, accuracy: 1e-9)
        XCTAssertFalse(needle.path(in: CGRect(x: 0, y: 0, width: 300, height: 176)).isEmpty)
        XCTAssertTrue(needle.path(in: CGRect(x: 0, y: 0, width: 40, height: 40)).isEmpty)

        var field = FieldLevelShape(levelOffset: -20)
        XCTAssertEqual(field.animatableData, -20, accuracy: 1e-9)
        field.animatableData = 45
        XCTAssertEqual(field.levelOffset, 45, accuracy: 1e-9)
        XCTAssertFalse(field.path(in: CGRect(x: 0, y: 0, width: 280, height: 280)).isEmpty)
    }

    func testLocalizedPluralStringsResolveCleanly() {
        let high1 = TunerStrings.plural("hint_too_high", count: 1)
        let high3 = TunerStrings.plural("hint_too_high", count: 3)
        XCTAssertFalse(high1.contains("%"))
        XCTAssertFalse(high3.contains("%"))
        XCTAssertTrue(high1.contains("1"))
        XCTAssertTrue(high3.contains("3"))
        XCTAssertNotEqual(high1, high3)

        let low1 = TunerStrings.plural("hint_far_low", count: 1)
        let low4 = TunerStrings.plural("hint_far_low", count: 4)
        XCTAssertFalse(low1.contains("%"))
        XCTAssertFalse(low4.contains("%"))
        XCTAssertTrue(low1.contains("1"))
        XCTAssertTrue(low4.contains("4"))

        let done6 = TunerStrings.doneTitle(stringsCount: 6)
        XCTAssertFalse(done6.contains("%"))
        XCTAssertTrue(done6.contains("6"))

        for tuning in Tunings.all {
            let name = TunerStrings.tuningName(tuning)
            XCTAssertFalse(name.isEmpty, "Empty localized name for \(tuning.id)")
            XCTAssertFalse(name.contains("%"), "Unresolved format in \(tuning.id)")
        }
    }

    @MainActor
    func testNavigateBackFromReferenceStopsToneAndCustomTuningSanitizesName() throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let fakeTones = FakeTonePlayer()
        let store = TunerStore(
            audio: FakeAudioInput(),
            tones: fakeTones,
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )

        store.navigate(to: .reference)
        store.playReference(0)
        let stopsBefore = fakeTones.stopCount
        store.navigateBack()
        XCTAssertEqual(store.state.screen, .tuner)
        XCTAssertGreaterThan(fakeTones.stopCount, stopsBefore)

        let dirty = Tuning(
            id: "dirty1",
            name: "Open|G\nLine2\rExtraVeryLongNameBeyondThirtyTwoChars",
            instrument: .guitar,
            notes: [38, 43, 50, 55, 59, 62],
            custom: true
        )
        store.saveCustomTuning(dirty)
        let saved = try XCTUnwrap(store.state.customTunings.first)
        XCTAssertFalse(saved.name.contains("|"))
        XCTAssertFalse(saved.name.contains("\n"))
        XCTAssertFalse(saved.name.contains("\r"))
        XCTAssertLessThanOrEqual(saved.name.count, TunerDisplayMath.maxCustomTuningNameLength)

        let blank = Tuning(id: "blank1", name: "  \n|  ", instrument: .ukulele, notes: [67, 60, 64, 69], custom: true)
        store.saveCustomTuning(blank)
        XCTAssertEqual(store.state.customTunings.last?.name, "My tuning")
    }

    func testRealAudioSessionAndTonePlayerLifecycle() async throws {
        try await Task.detached {
            _ = try IosAudioSession.configure()
        }.value
        let player = IosTonePlayer()
        player.play(ToneSynth.sine(hz: 440.0, sampleRate: player.sampleRate, seconds: 0.1))
        try await Task.sleep(for: .milliseconds(50))
        // Simulate hardware route change invalidating the cached AVAudioEngine, then play again.
        NotificationCenter.default.post(name: .AVAudioEngineConfigurationChange, object: nil)
        player.play(ToneSynth.pluck(hz: 110.0, sampleRate: player.sampleRate, seconds: 0.1))
        try await Task.sleep(for: .milliseconds(100))
        player.stop()
        IosAudioSession.deactivate()
        try await Task.sleep(for: .milliseconds(50))
    }

    @MainActor
    func testAudioRestartRecoveryAndMicUnavailableRetry() async throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        // 3 consecutive transient errors auto-recover on the 4th attempt (restarts 0,1,2 -> 3rd retry succeeds)
        let recoveringAudio = FakeAudioInput(queuedErrors: [
            AudioInputError.routeChanged,
            AudioInputError.routeChanged,
            AudioInputError.routeChanged,
        ])
        let store1 = TunerStore(
            audio: recoveringAudio,
            tones: FakeTonePlayer(),
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )
        store1.startListening()
        for _ in 0..<60 where recoveringAudio.startCount < 4 {
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertEqual(recoveringAudio.startCount, 4)
        XCTAssertEqual(store1.state.problem, .none)
        store1.stopListening()

        // 4 consecutive errors exhaust maxAudioRestarts (3) and surface .micUnavailable
        let failingAudio = FakeAudioInput(queuedErrors: [
            AudioInputError.unavailable,
            AudioInputError.unavailable,
            AudioInputError.unavailable,
            AudioInputError.unavailable,
        ])
        let store2 = TunerStore(
            audio: failingAudio,
            tones: FakeTonePlayer(),
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )
        store2.startListening()
        for _ in 0..<80 where store2.state.problem == .none {
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertEqual(store2.state.problem, .micUnavailable)

        // Manual retry clears .micUnavailable and resumes listening
        store2.startListening()
        for _ in 0..<40 where failingAudio.startCount < 5 {
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertEqual(store2.state.problem, .none)
        XCTAssertEqual(failingAudio.startCount, 5)
        store2.stopListening()
    }

    func testAllHintsStrobeAndA11yStringsResolveCleanly() {
        let hints: [TunerHint] = [
            .tooNoisy,
            .chromaticIdle,
            .allDone,
            .playString(stringNumber: 6, noteName: "E2"),
            .playAny,
            .notAString(heardNoteName: "C4"),
            .otherString(stringNumber: 5, noteName: "A2"),
            .tooHigh(semitones: 2),
            .farLow(semitones: 3),
            .inTune,
            .hold,
            .tuneUp,
            .tuneDown,
        ]
        for hint in hints {
            let text = TunerStrings.hintText(hint)
            XCTAssertFalse(text.isEmpty)
            XCTAssertFalse(text.contains("%"), "Unresolved format in hint \(hint): \(text)")
        }

        let strobeHints: [StrobeHint] = [.still, .driftLeft, .driftRight, .base(.hold)]
        for sh in strobeHints {
            let text = TunerStrings.strobeHintText(sh)
            XCTAssertFalse(text.isEmpty)
            XCTAssertFalse(text.contains("%"), "Unresolved format in strobeHint \(sh): \(text)")
        }

        let a11yCases: [ReadingA11y] = [
            .noSignal,
            .tooNoisy,
            .unmatched(noteName: "C4"),
            .otherString(noteName: "A2"),
            .tooHigh(noteName: "E2", semitones: 2),
            .inTune(noteName: "E2"),
            .flat(noteName: "E2", roundedCents: 15),
            .sharp(noteName: "E2", roundedCents: 20),
        ]
        for a11y in a11yCases {
            let text = TunerStrings.readingA11yText(a11y, hint: .otherString(stringNumber: 5, noteName: "A2"))
            XCTAssertFalse(text.isEmpty)
            XCTAssertFalse(text.contains("%"), "Unresolved format in a11y \(a11y): \(text)")
        }

        XCTAssertFalse(TunerStrings.stringA11y(number: 6, noteName: "E2", done: false).contains("%"))
        XCTAssertFalse(TunerStrings.stringA11y(number: 6, noteName: "E2", done: true).contains("%"))
        XCTAssertFalse(TunerStrings.doneSubtitle(tuning: Tunings.default, a4: 440).contains("%"))
    }

    func testRealAudioInputStopIsIdempotentAndSafe() async {
        let input = IosAudioInput()
        XCTAssertGreaterThan(input.sampleRate, 0)
        input.stop()

        let task = Task {
            do {
                for try await chunk in input.samples(chunkSize: 1024) {
                    XCTAssertFalse(chunk.isEmpty)
                    break
                }
            } catch {
                // Simulator or un-permissioned test runner may throw AudioInputError; must not crash.
            }
        }
        try? await Task.sleep(for: .milliseconds(150))
        input.stop()
        task.cancel()
        _ = await task.result
        IosAudioSession.deactivate()
    }

    @MainActor
    func testZeroDocsSnapshotMatrixRendersCleanly() throws {
        let bass5 = try XCTUnwrap(Tunings.find("bass5"))
        let settings = TunerSettings(
            a4: 432,
            tuningId: bass5.id,
            mode: .pick,
            style: .dial,
            toleranceCents: 3,
            naming: .english
        )
        let state = TunerUiState(
            tuning: bass5,
            reading: TunerReading(
                hasSignal: false,
                levelDb: -120,
                targetIndex: 0,
                noteMidi: bass5.notes[0],
                cents: 0.0,
                state: .idle
            ),
            done: [true, false, true, false, false],
            selected: 0,
            lockCount: 2,
            history: [],
            settings: settings,
            customTunings: [],
            loaded: true,
            problem: .none,
            screen: .tuner
        )
        let lightURL = try SnapshotHarness.capture(name: "tuner-light", device: .iphone69, preset: .light, testCase: self) {
            TunerRootView(
                state: state,
                mic: .canAsk,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
        }
        let rtURL = try SnapshotHarness.capture(name: "tuner-rt", device: .iphone69, preset: .reduceTransparency, testCase: self) {
            TunerRootView(
                state: state,
                mic: .canAsk,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
        }
        XCTAssertNotEqual(try Data(contentsOf: lightURL), try Data(contentsOf: rtURL))

        let settingsLightURL = try SnapshotHarness.capture(name: "settings-light", device: .iphone69, preset: .light, testCase: self) {
            NavigationStack {
                SettingsView(settings: settings, onAction: { _ in })
            }
            .environment(\.tunerColors, .light)
        }
        XCTAssertGreaterThan(try Data(contentsOf: settingsLightURL).count, 1024)
    }

    @MainActor
    func testLiveAudioUpdatesDoNotInvalidateLowFrequencyStoreProperties() throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let store = TunerStore(
            audio: FakeAudioInput(),
            tones: FakeTonePlayer(),
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )

        let lowFrequencyInvalidated = OSAllocatedUnfairLock(initialState: false)
        let liveAudioInvalidated = OSAllocatedUnfairLock(initialState: false)

        withObservationTracking {
            _ = store.tuning
            _ = store.done
            _ = store.selected
            _ = store.lockCount
            _ = store.activeStringIndex
            _ = store.settings
            _ = store.customTunings
            _ = store.loaded
            _ = store.problem
            _ = store.screen
        } onChange: {
            lowFrequencyInvalidated.withLockUnchecked { $0 = true }
        }

        withObservationTracking {
            _ = store.live.reading
            _ = store.live.history
        } onChange: {
            liveAudioInvalidated.withLockUnchecked { $0 = true }
        }

        // Inject idle room-noise frames with changing levelDb — must notify `live`, NOT low-frequency properties.
        store.injectReadingForTesting(PitchReading(hz: nil, clarity: 0, levelDb: -54.2, noisy: false), at: 100)
        store.injectReadingForTesting(PitchReading(hz: nil, clarity: 0, levelDb: -49.8, noisy: false), at: 121)

        XCTAssertTrue(liveAudioInvalidated.withLockUnchecked { $0 }, "LiveAudioModel must fire when live reading/history updates")
        XCTAssertFalse(
            lowFrequencyInvalidated.withLockUnchecked { $0 },
            "47 Hz live audio fluctuations must not invalidate TunerView/TuningsSheet root properties"
        )
    }

    @MainActor
    func testAsyncMicAccessAndToneCancellationDoNotBlockMainThread() async throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let fakeTones = FakeTonePlayer()
        let store = TunerStore(
            audio: FakeAudioInput(),
            tones: fakeTones,
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )

        let access = await IosAudioSession.fetchMicAccess()
        XCTAssertTrue([.canAsk, .granted, .blocked].contains(access))

        let stopsBefore = fakeTones.stopCount
        store.playReference(0)
        store.stopTone()
        XCTAssertGreaterThan(fakeTones.stopCount, stopsBefore)
    }

    @MainActor
    func testIPad13StudioDualViewRendersLandscapeAndPortrait() throws {
        let std = Tunings.default
        let dropD = Tunings.find("dropd") ?? Tunings.default
        let bass5 = Tunings.find("bass5") ?? Tunings.default
        let history: [Float] = (0..<190).map { i in
            let progress = Float(i) / 190.0
            let drift = (-28.0 as Float) * (1.0 - progress) + (-8.0 as Float) * progress
            return drift + sin(Float(i) * 0.22) * (1.6 - progress * 0.8)
        }

        let stdState = TunerUiState(
            tuning: std,
            reading: TunerReading(
                hasSignal: true,
                levelDb: -28,
                targetIndex: 3,
                noteMidi: std.notes[3],
                cents: -8.0,
                hz: 195.1,
                heardMidi: std.notes[3],
                state: .flat
            ),
            done: [true, true, false, false, false, false],
            selected: 3,
            lockCount: 2,
            history: history,
            settings: TunerSettings(theme: .dark, onboarded: true),
            customTunings: [],
            loaded: true,
            problem: .none,
            screen: .tuner
        )

        let portraitDark = try SnapshotHarness.capture(
            name: "ipad-studio-portrait",
            device: .ipad13,
            preset: .dark,
            testCase: self
        ) {
            TunerRootView(
                state: stdState,
                mic: .granted,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
        }
        XCTAssertGreaterThan(try Data(contentsOf: portraitDark).count, 4096)

        let landDarkURL = try renderLandscapeSnapshot(name: "ipad-studio-landscape-dark", size: CGSize(width: 1376, height: 1032), colorScheme: .dark) {
            TunerRootView(
                state: stdState,
                mic: .granted,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
            .environment(\.colorScheme, .dark)
        }
        XCTAssertGreaterThan(try Data(contentsOf: landDarkURL).count, 4096)

        let landLightURL = try renderLandscapeSnapshot(name: "ipad-studio-landscape-light", size: CGSize(width: 1376, height: 1032), colorScheme: .light) {
            TunerRootView(
                state: TunerUiState(
                    tuning: bass5,
                    reading: TunerReading(
                        hasSignal: true,
                        levelDb: -24,
                        targetIndex: 1,
                        noteMidi: bass5.notes[1],
                        cents: 1.5,
                        hz: 41.2,
                        heardMidi: bass5.notes[1],
                        state: .inTune
                    ),
                    done: [true, true, false, false, false],
                    selected: 1,
                    lockCount: 2,
                    history: history.map { $0 * 0.18 },
                    settings: TunerSettings(theme: .light, onboarded: true),
                    customTunings: [],
                    loaded: true,
                    problem: .none,
                    screen: .tuner
                ),
                mic: .granted,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
            .environment(\.colorScheme, .light)
        }
        XCTAssertGreaterThan(try Data(contentsOf: landLightURL).count, 4096)

        let strobeURL = try renderLandscapeSnapshot(name: "ipad-studio-strobe-dark", size: CGSize(width: 1376, height: 1032), colorScheme: .dark) {
            TunerRootView(
                state: TunerUiState(
                    tuning: dropD,
                    reading: TunerReading(
                        hasSignal: true,
                        levelDb: -25,
                        targetIndex: 0,
                        noteMidi: dropD.notes[0],
                        cents: 6.4,
                        hz: 73.7,
                        heardMidi: dropD.notes[0],
                        state: .sharp
                    ),
                    done: [false, true, true, false, false, false],
                    selected: 0,
                    lockCount: 2,
                    history: history.map { -$0 * 0.6 },
                    settings: TunerSettings(tuningId: dropD.id, mode: .pick, style: .strobe, theme: .dark, onboarded: true),
                    customTunings: [],
                    loaded: true,
                    problem: .none,
                    screen: .tuner
                ),
                mic: .granted,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
            .environment(\.colorScheme, .dark)
        }
        XCTAssertGreaterThan(try Data(contentsOf: strobeURL).count, 4096)

        let fieldURL = try renderLandscapeSnapshot(name: "ipad-studio-field-dark", size: CGSize(width: 1376, height: 1032), colorScheme: .dark) {
            TunerRootView(
                state: TunerUiState(
                    tuning: std,
                    reading: TunerReading(
                        hasSignal: true,
                        levelDb: -22,
                        targetIndex: 4,
                        noteMidi: std.notes[4],
                        cents: -1.2,
                        hz: 246.7,
                        heardMidi: std.notes[4],
                        state: .inTune
                    ),
                    done: [true, true, true, true, true, false],
                    selected: 4,
                    lockCount: 5,
                    history: history.map { $0 * 0.14 },
                    settings: TunerSettings(style: .field, theme: .dark, onboarded: true),
                    customTunings: [],
                    loaded: true,
                    problem: .none,
                    screen: .tuner
                ),
                mic: .granted,
                navPath: .constant([]),
                onAction: { _ in },
                onRequestMic: {},
                onOpenSettings: {}
            )
            .environment(\.colorScheme, .dark)
        }
        XCTAssertGreaterThan(try Data(contentsOf: fieldURL).count, 4096)
    }

    @MainActor
    private func renderLandscapeSnapshot<Content: View>(
        name: String,
        size: CGSize,
        colorScheme: ColorScheme,
        @ViewBuilder content: () -> Content
    ) throws -> URL {
        let dir = SnapshotHarness.defaultOutputDirectory().appendingPathComponent("ipad-13", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        let bounds = CGRect(origin: .zero, size: size)
        let host = UIHostingController(rootView: content())
        host.view.frame = bounds
        host.overrideUserInterfaceStyle = (colorScheme == .dark) ? .dark : .light
        host.view.backgroundColor = .systemBackground

        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let window = scene.map { UIWindow(windowScene: $0) } ?? UIWindow(frame: bounds)
        window.frame = bounds
        window.overrideUserInterfaceStyle = (colorScheme == .dark) ? .dark : .light
        window.rootViewController = host
        window.isHidden = false
        window.setNeedsLayout()
        window.layoutIfNeeded()
        host.view.setNeedsLayout()
        host.view.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.08))

        let format = UIGraphicsImageRendererFormat()
        format.scale = 2.0
        format.opaque = true
        let image = UIGraphicsImageRenderer(bounds: bounds, format: format).image { ctx in
            if scene == nil || !window.drawHierarchy(in: bounds, afterScreenUpdates: true) {
                window.layer.render(in: ctx.cgContext)
            }
        }
        window.isHidden = true
        window.rootViewController = nil

        let data = try XCTUnwrap(image.pngData())
        let url = dir.appendingPathComponent("\(name).png")
        try data.write(to: url, options: .atomic)
        return url
    }

    func testAudioSessionCalibratesBuiltInMicSensitivity() async throws {
        let multiplier = try IosAudioSession.configure()
        let session = AVAudioSession.sharedInstance()
        XCTAssertEqual(session.category, .playAndRecord)
        XCTAssertEqual(session.mode, .measurement)
        XCTAssertTrue([Float(1.0), IosAudioSession.fixedBuiltInMicGainMultiplier].contains(multiplier))

        #if !targetEnvironment(simulator)
        let input = IosAudioInput()
        var captured: [Float] = []
        captured.reserveCapacity(16_384)
        for try await chunk in input.samples(chunkSize: 1024) {
            captured.append(contentsOf: chunk)
            if captured.count >= 16_384 {
                input.stop()
                break
            }
        }
        XCTAssertGreaterThanOrEqual(captured.count, 16_384)
        XCTAssertTrue(captured.allSatisfy(\.isFinite))
        var sumSq = 0.0
        for s in captured { sumSq += Double(s) * Double(s) }
        let rms = sqrt(sumSq / Double(captured.count))
        let db = 20.0 * log10(max(rms, 1e-6))
        let model = await UIDevice.current.model
        print("CAL_VERIFY: model=\(model) gain=\(String(format: "%.3f", session.inputGain)) mult=\(multiplier) dbfs=\(String(format: "%.1f", db))")
        XCTAssertGreaterThan(db, -68.0, "Calibrated built-in mic floor must not sit under the gate: \(db) dBFS")
        XCTAssertLessThan(db, -35.0, "Calibrated built-in mic ambient floor must not clip/trigger noisyDb: \(db) dBFS")
        #endif
    }

    @MainActor
    func testNavigateBackFromCustomTuningStopsToneAndUiTestLaunchConfigParses() throws {
        let suiteName = "app.plainoss.tuner.tests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let fakeTones = FakeTonePlayer()
        let store = TunerStore(
            audio: FakeAudioInput(),
            tones: fakeTones,
            settingsStore: UserDefaultsSettingsStore(defaults: defaults),
            hapticOnLock: {}
        )

        store.navigate(to: .customTuning(.bass))
        store.playNote(40)
        let stopsBefore = fakeTones.stopCount
        store.navigateBack()
        XCTAssertEqual(store.state.screen, .tuner)
        XCTAssertGreaterThan(fakeTones.stopCount, stopsBefore)

        XCTAssertNil(UiTestLaunchConfig.parse(["PlainTuner"]))
        let cfg = try XCTUnwrap(UiTestLaunchConfig.parse([
            "PlainTuner",
            "--uitest",
            "--uitest-seeded",
            "--uitest-style=strobe",
            "--uitest-tuning=dropd",
            "--uitest-theme=light",
            "--uitest-a4=432",
            "--uitest-cents=-4.5",
            "--uitest-note-index=1",
        ]))
        XCTAssertEqual(cfg.micAccess, .granted)
        XCTAssertEqual(cfg.seeded?.style, .strobe)
        XCTAssertEqual(cfg.seeded?.tuningId, "dropd")
        XCTAssertEqual(cfg.seeded?.theme, .light)
        XCTAssertEqual(cfg.seeded?.a4, 432)
        XCTAssertEqual(cfg.seeded?.cents, -4.5)
        XCTAssertEqual(cfg.seeded?.targetIndex, 1)
    }
}
