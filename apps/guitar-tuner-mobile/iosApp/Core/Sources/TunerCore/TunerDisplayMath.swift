import Foundation

public struct NoteParts: Equatable, Sendable {
    public let letter: String
    public let accidental: String
    public let octave: String
}

public enum TunerHint: Equatable, Sendable {
    case tooNoisy
    case chromaticIdle
    case allDone
    case playString(stringNumber: Int, noteName: String)
    case playAny
    case notAString(heardNoteName: String)
    case otherString(stringNumber: Int, noteName: String)
    case tooHigh(semitones: Int)
    case farLow(semitones: Int)
    case inTune
    case hold
    case tuneUp
    case tuneDown
}

public enum StrobeHint: Equatable, Sendable {
    case still
    case driftLeft
    case driftRight
    case base(TunerHint)
}

public enum ReadingA11y: Equatable, Sendable {
    case noSignal
    case tooNoisy
    case unmatched(noteName: String)
    case otherString(noteName: String)
    case tooHigh(noteName: String, semitones: Int)
    case inTune(noteName: String)
    case flat(noteName: String, roundedCents: Int)
    case sharp(noteName: String, roundedCents: Int)
}

public enum TunerDisplayMath {
    public static let minNote = 21
    public static let maxNote = 91
    public static let maxCustomTuningNameLength = 32
    public static let historySize = TunerEngine.historySizeDefault

    public static func dialAngle(cents: Float) -> Float {
        let a = min(abs(cents), 55)
        let deg: Float = a <= 10 ? a * 3 : 30 + (a - 10) * 0.75
        return cents < 0 ? -deg : deg
    }

    public static func listeningDotLevel(levelDb: Float) -> Float {
        min(max((levelDb + 60) / 50, 0), 1)
    }

    public static func fieldMagnitude(cents: Double) -> Float {
        Float(min(max(abs(cents) / 50.0, 0.0), 1.0))
    }

    public static func fieldAccentAlpha(reading: TunerReading) -> Float {
        guard reading.hasSignal else { return 0 }
        if reading.state == .inTune { return 0.55 }
        return 0.25 + 0.5 * fieldMagnitude(cents: reading.cents)
    }

    public static func fieldLevelOffset(reading: TunerReading) -> Float {
        guard reading.hasSignal else { return 0 }
        return Float(min(max(-reading.cents, -60.0), 60.0)) * 2.6
    }

    public static func activeStringIndex(reading: TunerReading, mode: DetectMode, selected: Int) -> Int? {
        switch mode {
        case .chromatic: return nil
        case .pick: return selected
        case .auto: return reading.hasSignal ? reading.targetIndex : nil
        }
    }

    public static func sanitizeCustomTuningName(_ raw: String) -> String {
        let cleaned = raw
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
            .replacingOccurrences(of: "|", with: " ")
        return String(cleaned.prefix(maxCustomTuningNameLength))
    }

    public static func fixed(_ value: Double, decimals: Int) -> String {
        var scale: Int64 = 1
        for _ in 0..<decimals { scale *= 10 }
        let scaled = Int64(floor(abs(value) * Double(scale) + 0.5))
        let whole = scaled / scale
        let frac = scaled % scale
        let sign = (value < 0 && scaled != 0) ? "-" : ""
        if decimals == 0 { return "\(sign)\(whole)" }
        let fracStr = String(frac)
        let padded = String(repeating: "0", count: max(0, decimals - fracStr.count)) + fracStr
        return "\(sign)\(whole).\(padded)"
    }

    public static func centsText(reading: TunerReading, fine: Bool = false) -> String {
        guard reading.hasSignal else { return "—" }
        let c = reading.cents
        let body = (fine && abs(c) < 10) ? fixed(abs(c), decimals: 1) : fixed(abs(c), decimals: 0)
        let sign: String = if body.allSatisfy({ $0 == "0" || $0 == "." }) {
            "±"
        } else if c > 0 {
            "+"
        } else {
            "−"
        }
        return "\(sign)\(body)¢"
    }

    public static func hzText(_ hz: Double) -> String {
        fixed(hz, decimals: 1) + " Hz"
    }

    public static func noteParts(midi: Int, naming: NoteNaming) -> NoteParts {
        let n = NoteName.of(midi)
        let text = naming.letter(n.pitchClass)
        if text.hasSuffix("♯") {
            return NoteParts(letter: String(text.dropLast()), accidental: "♯", octave: String(n.octave))
        }
        return NoteParts(letter: text, accidental: "", octave: String(n.octave))
    }

    public static func resolveHint(
        reading: TunerReading,
        tuning: Tuning,
        mode: DetectMode,
        selected: Int,
        lockedCurrent: Bool,
        allDone: Bool,
        naming: NoteNaming
    ) -> TunerHint {
        if !reading.hasSignal {
            if reading.noisy { return .tooNoisy }
            if mode == .chromatic { return .chromaticIdle }
            if allDone { return .allDone }
            if mode == .pick {
                let safeIndex = min(max(selected, 0), tuning.notes.count - 1)
                return .playString(
                    stringNumber: tuning.stringNumber(safeIndex),
                    noteName: naming.name(tuning.notes[safeIndex])
                )
            }
            return .playAny
        }
        if reading.unmatched {
            return .notAString(heardNoteName: reading.heardMidi.map { naming.name($0) } ?? "")
        }
        if let other = reading.otherString {
            return .otherString(
                stringNumber: tuning.stringNumber(other),
                noteName: naming.name(tuning.notes[other])
            )
        }
        if reading.tooHigh { return .tooHigh(semitones: reading.semitonesOff) }
        if reading.farOff && reading.cents < 0 { return .farLow(semitones: reading.semitonesOff) }
        if reading.state == .inTune {
            return (mode == .chromatic || lockedCurrent) ? .inTune : .hold
        }
        return reading.cents < 0 ? .tuneUp : .tuneDown
    }

    public static func resolveStrobeHint(reading: TunerReading, baseHint: TunerHint) -> StrobeHint {
        if !reading.hasSignal || reading.farOff { return .base(baseHint) }
        if reading.state == .inTune && abs(reading.cents) < 1.0 { return .still }
        if reading.state == .inTune { return .base(baseHint) }
        return reading.cents < 0 ? .driftLeft : .driftRight
    }

    public static func resolveReadingA11y(reading: TunerReading, naming: NoteNaming) -> ReadingA11y {
        guard reading.hasSignal, let midi = reading.noteMidi else {
            return reading.noisy ? .tooNoisy : .noSignal
        }
        let note = naming.name(midi)
        if reading.unmatched || reading.state == .idle {
            return .unmatched(noteName: reading.heardMidi.map { naming.name($0) } ?? note)
        }
        if reading.otherString != nil {
            return .otherString(noteName: reading.heardMidi.map { naming.name($0) } ?? note)
        }
        if reading.tooHigh {
            return .tooHigh(noteName: note, semitones: reading.semitonesOff)
        }
        let rounded = max(5, Int((abs(reading.cents) + 2.5) / 5.0) * 5)
        switch reading.state {
        case .inTune: return .inTune(noteName: note)
        case .flat: return .flat(noteName: note, roundedCents: rounded)
        case .sharp: return .sharp(noteName: note, roundedCents: rounded)
        case .idle: return .unmatched(noteName: note)
        }
    }
}
