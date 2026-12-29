#if DEBUG
import Foundation
import os
import TunerCore

struct UiTestLaunchConfig: Sendable {
    let micAccess: MicAccess
    let initialProblem: InputProblem
    let seeded: SeededConfig?

    struct SeededConfig: Sendable {
        let tuningId: String?
        let style: DisplayStyle?
        let theme: ThemeChoice?
        let mode: DetectMode?
        let a4: Int?
        let cents: Double
        let targetIndex: Int
        let done: [Bool]?
        let screen: TunerRoute?
    }

    static let current: UiTestLaunchConfig? = parse(ProcessInfo.processInfo.arguments)

    static func parse(_ args: [String]) -> UiTestLaunchConfig? {
        guard args.contains("--uitest") else { return nil }

        let initialProblem: InputProblem = args.contains("--uitest-mic-unavailable") ? .micUnavailable : .none
        let seededEnabled = args.contains("--uitest-seeded")

        let micAccess: MicAccess
        if args.contains("--uitest-mic-blocked") {
            micAccess = .blocked
        } else if args.contains("--uitest-mic-granted") || seededEnabled || initialProblem == .micUnavailable {
            micAccess = .granted
        } else {
            micAccess = .canAsk
        }

        let seeded: SeededConfig?
        if seededEnabled {
            func value(for prefix: String) -> String? {
                args.first(where: { $0.hasPrefix(prefix) }).map { String($0.dropFirst(prefix.count)) }
            }

            let style: DisplayStyle? = switch value(for: "--uitest-style=") {
            case "dial": .dial
            case "strobe": .strobe
            case "field": .field
            case "trace": .trace
            default: nil
            }

            let theme: ThemeChoice? = switch value(for: "--uitest-theme=") {
            case "system": .system
            case "light": .light
            case "dark": .dark
            case "black": .black
            default: nil
            }

            let mode: DetectMode? = switch value(for: "--uitest-mode=") {
            case "auto": .auto
            case "pick": .pick
            case "chromatic": .chromatic
            default: nil
            }

            let screen: TunerRoute? = switch value(for: "--uitest-screen=") {
            case "tuner": .tuner
            case "settings": .settings
            case "reference": .reference
            default: nil
            }

            let done: [Bool]? = value(for: "--uitest-done=").map { raw in
                raw.split(separator: ",").map { $0 == "1" || $0 == "true" }
            }

            seeded = SeededConfig(
                tuningId: value(for: "--uitest-tuning="),
                style: style,
                theme: theme,
                mode: mode,
                a4: value(for: "--uitest-a4=").flatMap(Int.init),
                cents: value(for: "--uitest-cents=").flatMap(Double.init) ?? -6.2,
                targetIndex: value(for: "--uitest-note-index=").flatMap(Int.init) ?? 2,
                done: done,
                screen: screen
            )
        } else {
            seeded = nil
        }

        return UiTestLaunchConfig(
            micAccess: micAccess,
            initialProblem: initialProblem,
            seeded: seeded
        )
    }

    static func makeEphemeralDefaults() -> UserDefaults {
        let suiteName = "app.plainoss.tuner.uitest"
        let defaults = UserDefaults(suiteName: suiteName) ?? .standard
        defaults.removePersistentDomain(forName: suiteName)
        return defaults
    }

    @MainActor
    static func applySeededState(_ seeded: SeededConfig, to store: TunerStore) {
        if let tuningId = seeded.tuningId {
            store.selectTuning(tuningId)
        }
        if let style = seeded.style {
            store.setDisplayStyle(style)
        }
        if let theme = seeded.theme {
            store.setTheme(theme)
        }
        if let mode = seeded.mode {
            store.setMode(mode)
        }
        if let a4 = seeded.a4 {
            store.setA4(a4)
        }

        let tuning = store.tuning
        let safeIndex = min(max(seeded.targetIndex, 0), max(0, tuning.notes.count - 1))
        let midi = tuning.notes[safeIndex]
        let a4 = Double(store.settings.a4)
        let targetHz = Pitches.hz(midi, a4: a4)
        let hz = targetHz * pow(2.0, seeded.cents / 1200.0)
        let tol = Double(store.settings.toleranceCents)
        let pState: PitchState = abs(seeded.cents) <= tol ? .inTune : (seeded.cents < 0 ? .flat : .sharp)

        let reading = TunerReading(
            hasSignal: true,
            levelDb: -24,
            targetIndex: store.settings.mode == .chromatic ? nil : safeIndex,
            noteMidi: midi,
            cents: seeded.cents,
            hz: hz,
            heardMidi: midi,
            state: pState,
            unmatched: false,
            otherString: nil,
            noisy: false
        )

        var doneFlags = Array(repeating: false, count: tuning.strings)
        if let customDone = seeded.done {
            for i in 0..<min(doneFlags.count, customDone.count) {
                doneFlags[i] = customDone[i]
            }
        } else {
            for i in 0..<min(safeIndex, doneFlags.count) {
                doneFlags[i] = true
            }
        }

        let history: [Float] = (0..<190).map { i in
            let progress = Float(i) / 190.0
            let start = Float(seeded.cents) * 2.4
            let target = Float(seeded.cents)
            let drift = start * (1.0 - progress) + target * progress
            return drift + sin(Float(i) * 0.22) * (1.8 - progress * 1.1)
        }

        store.seedReadingAndProgressForTesting(
            reading,
            done: doneFlags,
            selected: safeIndex,
            history: history
        )

        if let screen = seeded.screen, screen != .tuner {
            store.navigate(to: screen)
        }
    }
}

final class StubAudioInput: AudioCapturing, @unchecked Sendable {
    let sampleRate: Int = 48_000
    private let shouldFail: Bool
    private let lock = OSAllocatedUnfairLock<AsyncThrowingStream<[Float], Error>.Continuation?>(initialState: nil)

    init(shouldFail: Bool = false) {
        self.shouldFail = shouldFail
    }

    func samples(chunkSize: Int) -> AsyncThrowingStream<[Float], Error> {
        AsyncThrowingStream { continuation in
            if shouldFail {
                continuation.finish(throwing: AudioInputError.unavailable)
                return
            }
            lock.withLockUnchecked { $0 = continuation }
        }
    }

    func stop() {
        let cont = lock.withLockUnchecked { cur -> AsyncThrowingStream<[Float], Error>.Continuation? in
            let old = cur
            cur = nil
            return old
        }
        cont?.finish()
    }
}

final class StubTonePlayer: TonePlaying, @unchecked Sendable {
    let sampleRate: Int = 48_000
    func play(_ samples: [Float]) {}
    func stop() {}
}
#endif
