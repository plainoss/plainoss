import Foundation

public enum Instrument: String, CaseIterable, Sendable {
    case guitar = "Guitar"
    case bass = "Bass"
    case ukulele = "Ukulele"

    public var minStrings: Int {
        switch self {
        case .guitar: return 6
        case .bass: return 4
        case .ukulele: return 4
        }
    }

    public var maxStrings: Int {
        switch self {
        case .guitar: return 12
        case .bass: return 6
        case .ukulele: return 4
        }
    }

    /// Lowest note this instrument's presets reach, used to size the analysis window.
    public var needsLongWindow: Bool { self == .bass }
}

/// A tuning: MIDI notes listed from the lowest-sounding string position (string 6 on a guitar)
/// to the highest position. Ukulele high-G tunings are re-entrant, so notes need not ascend.
public struct Tuning: Equatable, Hashable, Identifiable, Sendable {
    public let id: String
    public let name: String
    public let instrument: Instrument
    public let notes: [Int]
    public let custom: Bool

    public init(id: String, name: String, instrument: Instrument, notes: [Int], custom: Bool = false) {
        precondition(!notes.isEmpty, "A tuning needs at least one string")
        precondition(notes.allSatisfy { (12...108).contains($0) }, "Notes must be MIDI 12..108")
        self.id = id
        self.name = name
        self.instrument = instrument
        self.notes = notes
        self.custom = custom
    }

    public var strings: Int { notes.count }

    /// String number as players count it: the highest string position is string 1.
    public func stringNumber(_ index: Int) -> Int {
        strings - index
    }
}

/// Built-in tunings. Names are proper nouns shared across languages.
public enum Tunings {
    public static let guitar: [Tuning] = [
        Tuning(id: "std", name: "Standard", instrument: .guitar, notes: [40, 45, 50, 55, 59, 64]),
        Tuning(id: "dropd", name: "Drop D", instrument: .guitar, notes: [38, 45, 50, 55, 59, 64]),
        Tuning(id: "half", name: "Half step down", instrument: .guitar, notes: [39, 44, 49, 54, 58, 63]),
        Tuning(id: "dstd", name: "D Standard", instrument: .guitar, notes: [38, 43, 48, 53, 57, 62]),
        Tuning(id: "dropc", name: "Drop C", instrument: .guitar, notes: [36, 43, 48, 53, 57, 62]),
        Tuning(id: "dadgad", name: "DADGAD", instrument: .guitar, notes: [38, 45, 50, 55, 57, 62]),
        Tuning(id: "openg", name: "Open G", instrument: .guitar, notes: [38, 43, 50, 55, 59, 62]),
        Tuning(id: "opend", name: "Open D", instrument: .guitar, notes: [38, 45, 50, 54, 57, 62]),
        Tuning(id: "opene", name: "Open E", instrument: .guitar, notes: [40, 47, 52, 56, 59, 64]),
        Tuning(id: "openc", name: "Open C", instrument: .guitar, notes: [36, 43, 48, 55, 60, 64]),
        Tuning(id: "std7", name: "7-string standard", instrument: .guitar, notes: [35, 40, 45, 50, 55, 59, 64]),
    ]

    public static let bass: [Tuning] = [
        Tuning(id: "bass4", name: "Standard 4-string", instrument: .bass, notes: [28, 33, 38, 43]),
        Tuning(id: "bass5", name: "Standard 5-string", instrument: .bass, notes: [23, 28, 33, 38, 43]),
        Tuning(id: "bass6", name: "Standard 6-string", instrument: .bass, notes: [23, 28, 33, 38, 43, 48]),
        Tuning(id: "bassdropd", name: "Drop D", instrument: .bass, notes: [26, 33, 38, 43]),
        Tuning(id: "basshalf", name: "Half step down", instrument: .bass, notes: [27, 32, 37, 42]),
    ]

    public static let ukulele: [Tuning] = [
        Tuning(id: "uke", name: "Standard (high G)", instrument: .ukulele, notes: [67, 60, 64, 69]),
        Tuning(id: "ukelow", name: "Low G", instrument: .ukulele, notes: [55, 60, 64, 69]),
        Tuning(id: "ukeD", name: "D tuning", instrument: .ukulele, notes: [69, 62, 66, 71]),
        Tuning(id: "ukebari", name: "Baritone", instrument: .ukulele, notes: [50, 55, 59, 64]),
    ]

    public static let all: [Tuning] = guitar + bass + ukulele
    public static let `default`: Tuning = guitar[0]

    public static func presets(_ instrument: Instrument) -> [Tuning] {
        all.filter { $0.instrument == instrument }
    }

    public static func find(_ id: String, custom: [Tuning] = []) -> Tuning? {
        all.first { $0.id == id } ?? custom.first { $0.id == id }
    }
}

/// Line-based text codec for custom tunings: `id|instrument|notes,comma,separated|name`.
public enum TuningCodec {
    public static func encode(_ tunings: [Tuning]) -> String {
        tunings.map { t in
            let notes = t.notes.map(String.init).joined(separator: ",")
            let cleanName = t.name.replacingOccurrences(of: "\n", with: " ").replacingOccurrences(of: "\r", with: " ")
            return "\(t.id)|\(t.instrument.rawValue)|\(notes)|\(cleanName)"
        }.joined(separator: "\n")
    }

    public static func decode(_ text: String) -> [Tuning] {
        text.components(separatedBy: .newlines).compactMap { line in
            let parts = line.split(separator: "|", maxSplits: 3, omittingEmptySubsequences: false)
            guard parts.count == 4 else { return nil }
            let id = String(parts[0])
            guard !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
            guard let instrument = Instrument(rawValue: String(parts[1])) else { return nil }
            let noteTokens = parts[2].split(separator: ",", omittingEmptySubsequences: false)
            var notes: [Int] = []
            for tok in noteTokens {
                if let n = Int(tok.trimmingCharacters(in: .whitespaces)) {
                    notes.append(n)
                }
            }
            guard !notes.isEmpty, notes.allSatisfy({ (12...108).contains($0) }) else { return nil }
            return Tuning(id: id, name: String(parts[3]), instrument: instrument, notes: notes, custom: true)
        }
    }
}
