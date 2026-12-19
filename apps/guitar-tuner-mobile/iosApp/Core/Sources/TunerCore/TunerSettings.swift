import Foundation

public enum DetectMode: String, CaseIterable, Sendable {
    case auto = "Auto"
    case pick = "Pick"
    case chromatic = "Chromatic"
}

public enum DisplayStyle: String, CaseIterable, Sendable {
    case dial = "Dial"
    case strobe = "Strobe"
    case field = "Field"
    case trace = "Trace"
}

public enum ToneKind: String, CaseIterable, Sendable {
    case pluck = "Pluck"
    case sine = "Sine"
}

public enum ThemeChoice: String, CaseIterable, Sendable {
    case system = "System"
    case light = "Light"
    case dark = "Dark"
    case black = "Black"
}

public struct TunerSettings: Equatable, Hashable, Sendable {
    public var a4: Int
    public var tuningId: String
    public var mode: DetectMode
    public var style: DisplayStyle
    public var toleranceCents: Int
    public var autoAdvance: Bool
    public var haptics: Bool
    public var lockSound: Bool
    public var keepScreenOn: Bool
    public var tone: ToneKind
    public var theme: ThemeChoice
    public var naming: NoteNaming
    public var leftHanded: Bool
    public var onboarded: Bool
    public var recentTunings: [String]

    public static let tolerances = [1, 3, 5]
    public static let recentCount = 3

    public init(
        a4: Int = Int(Pitches.defaultA4),
        tuningId: String = "std",
        mode: DetectMode = .auto,
        style: DisplayStyle = .dial,
        toleranceCents: Int = 3,
        autoAdvance: Bool = true,
        haptics: Bool = true,
        lockSound: Bool = false,
        keepScreenOn: Bool = true,
        tone: ToneKind = .pluck,
        theme: ThemeChoice = .system,
        naming: NoteNaming = .english,
        leftHanded: Bool = false,
        onboarded: Bool = false,
        recentTunings: [String] = []
    ) {
        self.a4 = a4
        self.tuningId = tuningId
        self.mode = mode
        self.style = style
        self.toleranceCents = toleranceCents
        self.autoAdvance = autoAdvance
        self.haptics = haptics
        self.lockSound = lockSound
        self.keepScreenOn = keepScreenOn
        self.tone = tone
        self.theme = theme
        self.naming = naming
        self.leftHanded = leftHanded
        self.onboarded = onboarded
        self.recentTunings = recentTunings
    }
}

/// Flat string map for key-value storage (`UserDefaults`). Unknown or malformed values fall back to defaults.
public enum SettingsCodec {
    public static func encode(_ s: TunerSettings) -> [String: String] {
        [
            "a4": String(s.a4),
            "tuning": s.tuningId,
            "mode": s.mode.rawValue,
            "style": s.style.rawValue,
            "tolerance": String(s.toleranceCents),
            "autoAdvance": s.autoAdvance ? "true" : "false",
            "haptics": s.haptics ? "true" : "false",
            "lockSound": s.lockSound ? "true" : "false",
            "keepScreenOn": s.keepScreenOn ? "true" : "false",
            "tone": s.tone.rawValue,
            "theme": s.theme.rawValue,
            "naming": s.naming.rawValue,
            "leftHanded": s.leftHanded ? "true" : "false",
            "onboarded": s.onboarded ? "true" : "false",
            "recent": s.recentTunings.joined(separator: ","),
        ]
    }

    public static func decode(_ map: [String: String]) -> TunerSettings {
        let d = TunerSettings()
        func parseBool(_ key: String, _ fallback: Bool) -> Bool {
            switch map[key] {
            case "true": return true
            case "false": return false
            default: return fallback
            }
        }
        let a4 = map["a4"].flatMap(Int.init).flatMap { (Pitches.minA4...Pitches.maxA4).contains($0) ? $0 : nil } ?? d.a4
        let tuningId = map["tuning"].flatMap { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0 } ?? d.tuningId
        let mode = map["mode"].flatMap(DetectMode.init(rawValue:)) ?? d.mode
        let style = map["style"].flatMap(DisplayStyle.init(rawValue:)) ?? d.style
        let tol = map["tolerance"].flatMap(Int.init).flatMap { TunerSettings.tolerances.contains($0) ? $0 : nil } ?? d.toleranceCents
        let tone = map["tone"].flatMap(ToneKind.init(rawValue:)) ?? d.tone
        let theme = map["theme"].flatMap(ThemeChoice.init(rawValue:)) ?? d.theme
        let naming = map["naming"].flatMap(NoteNaming.init(rawValue:)) ?? d.naming
        let recent = (map["recent"] ?? "")
            .split(separator: ",")
            .map(String.init)
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        return TunerSettings(
            a4: a4,
            tuningId: tuningId,
            mode: mode,
            style: style,
            toleranceCents: tol,
            autoAdvance: parseBool("autoAdvance", d.autoAdvance),
            haptics: parseBool("haptics", d.haptics),
            lockSound: parseBool("lockSound", d.lockSound),
            keepScreenOn: parseBool("keepScreenOn", d.keepScreenOn),
            tone: tone,
            theme: theme,
            naming: naming,
            leftHanded: parseBool("leftHanded", d.leftHanded),
            onboarded: parseBool("onboarded", d.onboarded),
            recentTunings: Array(recent.prefix(TunerSettings.recentCount))
        )
    }
}
