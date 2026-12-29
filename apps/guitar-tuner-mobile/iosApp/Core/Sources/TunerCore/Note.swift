import Foundation

/// Twelve-tone equal temperament relative to a reference A4 (MIDI note 69).
public enum Pitches {
    public static let a4Midi: Int = 69
    public static let defaultA4: Double = 440.0
    public static let minA4: Int = 415
    public static let maxA4: Int = 466

    /// Frequency of a (possibly fractional) MIDI note number.
    public static func hz(_ midi: Double, a4: Double = defaultA4) -> Double {
        a4 * pow(2.0, (midi - Double(a4Midi)) / 12.0)
    }

    public static func hz(_ midi: Int, a4: Double = defaultA4) -> Double {
        hz(Double(midi), a4: a4)
    }

    /// Fractional MIDI note number of a frequency.
    public static func midi(_ hz: Double, a4: Double = defaultA4) -> Double {
        Double(a4Midi) + 12.0 * log2(hz / a4)
    }

    /// Signed distance in cents from `targetHz` to `hz`; positive means sharp.
    public static func cents(_ hz: Double, targetHz: Double) -> Double {
        1200.0 * log2(hz / targetHz)
    }

    /// The nearest equal-tempered note to `hz` (Kotlin `roundToInt()` / Java `Math.round` half-up toward +∞).
    public static func nearest(_ hz: Double, a4: Double = defaultA4) -> Int {
        Int(floor(midi(hz, a4: a4) + 0.5))
    }
}

/// Letter (0..11 as pitch class) and octave of a MIDI note, e.g. 40 → E2.
public struct NoteName: Equatable, Hashable, Sendable {
    public let pitchClass: Int
    public let octave: Int

    public init(pitchClass: Int, octave: Int) {
        self.pitchClass = pitchClass
        self.octave = octave
    }

    public var isSharp: Bool {
        Self.sharps.contains(pitchClass)
    }

    private static let sharps: Set<Int> = [1, 3, 6, 8, 10]

    public static func of(_ midi: Int) -> NoteName {
        let pc = ((midi % 12) + 12) % 12
        let oct = Int(floor(Double(midi) / 12.0)) - 1
        return NoteName(pitchClass: pc, octave: oct)
    }
}

/// How note letters are written. German uses H for B and B for B♭; solfège uses Do Re Mi.
public enum NoteNaming: String, CaseIterable, Sendable {
    case english = "English"
    case german = "German"
    case solfege = "Solfege"

    public func letter(_ pitchClass: Int) -> String {
        switch self {
        case .english: return Self.englishTable[pitchClass]
        case .german: return Self.germanTable[pitchClass]
        case .solfege: return Self.solfegeTable[pitchClass]
        }
    }

    public func name(_ midi: Int) -> String {
        let n = NoteName.of(midi)
        return letter(n.pitchClass) + String(n.octave)
    }

    private static let englishTable = ["C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"]
    private static let germanTable = ["C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "B", "H"]
    private static let solfegeTable = ["Do", "Do♯", "Re", "Re♯", "Mi", "Fa", "Fa♯", "Sol", "Sol♯", "La", "La♯", "Si"]
}
