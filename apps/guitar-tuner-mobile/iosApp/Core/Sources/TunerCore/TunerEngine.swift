import Foundation

public enum PitchState: String, Equatable, Sendable {
    case idle = "Idle"
    case flat = "Flat"
    case sharp = "Sharp"
    case inTune = "InTune"
}

public enum InputProblem: Equatable, Sendable {
    case none
    case micUnavailable
}

public enum TunerRoute: Hashable, Sendable {
    case tuner
    case settings
    case customTuning(Instrument)
    case reference
}

public enum MicAccess: Equatable, Sendable {
    case canAsk
    case granted
    case blocked
}

/// What the display shows for the current moment.
public struct TunerReading: Equatable, Sendable {
    public var hasSignal: Bool
    public var levelDb: Float
    public var targetIndex: Int?
    public var noteMidi: Int?
    public var cents: Double
    public var hz: Double?
    public var heardMidi: Int?
    public var state: PitchState
    public var unmatched: Bool
    public var otherString: Int?
    public var noisy: Bool

    public init(
        hasSignal: Bool = false,
        levelDb: Float = -120,
        targetIndex: Int? = nil,
        noteMidi: Int? = nil,
        cents: Double = 0.0,
        hz: Double? = nil,
        heardMidi: Int? = nil,
        state: PitchState = .idle,
        unmatched: Bool = false,
        otherString: Int? = nil,
        noisy: Bool = false
    ) {
        self.hasSignal = hasSignal
        self.levelDb = levelDb
        self.targetIndex = targetIndex
        self.noteMidi = noteMidi
        self.cents = cents
        self.hz = hz
        self.heardMidi = heardMidi
        self.state = state
        self.unmatched = unmatched
        self.otherString = otherString
        self.noisy = noisy
    }

    public var farOff: Bool { hasSignal && abs(cents) > 50 }
    public var tooHigh: Bool { hasSignal && !unmatched && cents > 90 }
    public var semitonesOff: Int { Int(floor(abs(cents) / 100.0 + 0.5)) }
}

public struct TunerEngineState: Equatable, Sendable {
    public var tuning: Tuning
    public var reading: TunerReading
    public var done: [Bool]
    public var selected: Int
    public var lockCount: Int
    public var history: [Float]

    public var allDone: Bool { !done.isEmpty && done.allSatisfy { $0 } }

    public init(
        tuning: Tuning = Tunings.default,
        reading: TunerReading = TunerReading(),
        done: [Bool]? = nil,
        selected: Int = 0,
        lockCount: Int = 0,
        history: [Float] = []
    ) {
        self.tuning = tuning
        self.reading = reading
        self.done = done ?? Array(repeating: false, count: tuning.strings)
        self.selected = selected
        self.lockCount = lockCount
        self.history = history
    }
}

/// Pure, clock-injected tuner state machine matching Android's `TunerEngine`.
public final class TunerEngine {
    public private(set) var tuning: Tuning
    public private(set) var settings: TunerSettings

    private let historySize: Int
    private var done: [Bool]
    private var selected = 0
    private var lockCount = 0
    private var autoTarget = 0
    private var inTuneSinceMs: Int64?
    private var driftSinceMs: Int64?
    private var timerTarget: Int?
    private var advanceAtMs: Int64?
    private var history: [Float]
    private var historyLen = 0
    private var reading = TunerReading()
    private var lastNoteMidi: Int?

    public init(
        tuning: Tuning = Tunings.default,
        settings: TunerSettings = TunerSettings(),
        historySize: Int = historySizeDefault
    ) {
        self.tuning = tuning
        self.settings = settings
        self.historySize = historySize
        self.done = Array(repeating: false, count: tuning.strings)
        self.history = Array(repeating: Float.nan, count: historySize)
    }

    public var state: TunerEngineState {
        TunerEngineState(
            tuning: tuning,
            reading: reading,
            done: done,
            selected: selected,
            lockCount: lockCount,
            history: Array(history.prefix(historyLen))
        )
    }

    public func updateSettings(_ new: TunerSettings) {
        if new.a4 != settings.a4 { clearProgress() }
        if new.mode != settings.mode || new.toleranceCents != settings.toleranceCents { resetHoldTimers() }
        settings = new
    }

    public func setTuning(_ new: Tuning) {
        if new == tuning { return }
        tuning = new
        lastNoteMidi = nil
        done = Array(repeating: false, count: new.strings)
        selected = 0
        autoTarget = 0
        clearTimers()
    }

    public func select(_ index: Int) {
        if (0..<tuning.strings).contains(index) {
            selected = index
            advanceAtMs = nil
            resetHoldTimers()
        }
    }

    public func clearProgress() {
        done = Array(repeating: false, count: tuning.strings)
        clearTimers()
    }

    @discardableResult
    public func onReading(_ r: PitchReading, nowMs: Int64) -> TunerEngineState {
        if let at = advanceAtMs, nowMs >= at {
            advanceToNextUndone()
        }
        guard let hz = r.hz else {
            let idle = idleTarget()
            reading = TunerReading(
                levelDb: r.levelDb,
                targetIndex: idle,
                noteMidi: idle.map { tuning.notes[$0] } ?? lastNoteMidi,
                noisy: r.noisy
            )
            inTuneSinceMs = nil
            driftSinceMs = nil
            pushHistory(.nan)
            return state
        }
        let a4 = Double(settings.a4)
        let heard = Pitches.nearest(hz, a4: a4)
        let midi = Pitches.midi(hz, a4: a4)
        let unmatched = settings.mode == .auto && !tuning.notes.contains { abs(midi - Double($0)) <= Self.matchSemitones }
        let target: Int?
        let noteMidi: Int
        if settings.mode == .chromatic || unmatched {
            target = nil
            noteMidi = heard
        } else if settings.mode == .pick {
            target = selected
            noteMidi = tuning.notes[selected]
        } else {
            let best = nearestString(hz: hz, a4: a4)
            target = best
            noteMidi = tuning.notes[best]
        }
        let otherString: Int? = if settings.mode == .pick {
            tuning.notes.indices.first {
                $0 != selected && tuning.notes[$0] != tuning.notes[selected] && abs(midi - Double(tuning.notes[$0])) <= 0.3
            }
        } else {
            nil
        }
        let cents = Pitches.cents(hz, targetHz: Pitches.hz(noteMidi, a4: a4))
        let tol = Double(settings.toleranceCents)
        let pState: PitchState = if unmatched {
            .idle
        } else if abs(cents) <= tol {
            .inTune
        } else if cents < 0 {
            .flat
        } else {
            .sharp
        }
        reading = TunerReading(
            hasSignal: true,
            levelDb: r.levelDb,
            targetIndex: target,
            noteMidi: noteMidi,
            cents: cents,
            hz: hz,
            heardMidi: heard,
            state: pState,
            unmatched: unmatched,
            otherString: otherString
        )
        lastNoteMidi = noteMidi
        pushHistory(Float(cents))
        if let target, otherString == nil {
            applyLockRules(target: target, cents: cents, tol: tol, nowMs: nowMs)
        } else {
            resetHoldTimers()
        }
        return state
    }

    private func idleTarget() -> Int? {
        switch settings.mode {
        case .chromatic, .auto: return nil
        case .pick: return selected
        }
    }

    private func nearestString(hz: Double, a4: Double) -> Int {
        let midi = Pitches.midi(hz, a4: a4)
        let best = tuning.notes.indices.min { abs(midi - Double(tuning.notes[$0])) < abs(midi - Double(tuning.notes[$1])) } ?? 0
        let currentNote = (0..<tuning.notes.count).contains(autoTarget) ? tuning.notes[autoTarget] : tuning.notes[best]
        let currentDist = abs(midi - Double(currentNote))
        let bestDist = abs(midi - Double(tuning.notes[best]))
        if best != autoTarget && currentDist - bestDist > 0.3 { autoTarget = best }
        if !(0..<tuning.notes.count).contains(autoTarget) { autoTarget = best }
        return autoTarget
    }

    private func applyLockRules(target: Int, cents: Double, tol: Double, nowMs: Int64) {
        if target != timerTarget {
            resetHoldTimers()
            timerTarget = target
        }
        if abs(cents) <= tol {
            driftSinceMs = nil
            let since = inTuneSinceMs ?? {
                inTuneSinceMs = nowMs
                return nowMs
            }()
            if !done[target] && nowMs - since >= Self.lockHoldMs {
                lock(target: target, nowMs: nowMs)
            }
        } else {
            inTuneSinceMs = nil
            if done[target] && abs(cents) > max(2 * tol, 6.0) {
                let since = driftSinceMs ?? {
                    driftSinceMs = nowMs
                    return nowMs
                }()
                if nowMs - since >= Self.driftMs {
                    setDone(target: target, value: false)
                    driftSinceMs = nil
                }
            }
        }
    }

    private func lock(target: Int, nowMs: Int64) {
        setDone(target: target, value: true)
        lockCount += 1
        inTuneSinceMs = nil
        if settings.mode == .pick && settings.autoAdvance && target == selected && !done.allSatisfy({ $0 }) {
            advanceAtMs = nowMs + Self.advanceDelayMs
        }
    }

    private func setDone(target: Int, value: Bool) {
        if settings.mode == .auto {
            let note = tuning.notes[target]
            for (i, n) in tuning.notes.enumerated() where n == note {
                done[i] = value
            }
        } else {
            done[target] = value
        }
    }

    private func resetHoldTimers() {
        inTuneSinceMs = nil
        driftSinceMs = nil
        timerTarget = nil
    }

    private func advanceToNextUndone() {
        advanceAtMs = nil
        resetHoldTimers()
        let n = tuning.strings
        for k in 1...n {
            let j = (selected + k) % n
            if !done[j] {
                selected = j
                return
            }
        }
    }

    private func clearTimers() {
        resetHoldTimers()
        advanceAtMs = nil
    }

    private func pushHistory(_ v: Float) {
        if historyLen < historySize {
            history[historyLen] = v
            historyLen += 1
        } else {
            for i in 0..<(historySize - 1) { history[i] = history[i + 1] }
            history[historySize - 1] = v
        }
    }

    public static let lockHoldMs: Int64 = 450
    public static let driftMs: Int64 = 400
    public static let advanceDelayMs: Int64 = 700
    public static let historySizeDefault = 240
    public static let matchSemitones = 1.0
}
