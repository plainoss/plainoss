import Foundation
import TunerCore

enum TunerStrings {
    static func localized(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .main)
    }

    static func formatted(_ key: String, _ args: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args)
    }

    static func plural(_ key: String, count: Int, _ extraArgs: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        if extraArgs.isEmpty {
            return String.localizedStringWithFormat(format, Int64(count))
        }
        return withVaList([Int64(count)] + extraArgs) { ptr in
            NSString(format: format, locale: Locale.current, arguments: ptr) as String
        }
    }

    static func tuningName(_ tuning: Tuning) -> String {
        if tuning.custom { return tuning.name }
        switch tuning.id {
        case "std": return localized("tuning_std")
        case "dropd": return localized("tuning_dropd")
        case "half": return localized("tuning_half")
        case "dstd": return localized("tuning_dstd")
        case "dropc": return localized("tuning_dropc")
        case "dadgad": return localized("tuning_dadgad")
        case "openg": return localized("tuning_openg")
        case "opend": return localized("tuning_opend")
        case "opene": return localized("tuning_opene")
        case "openc": return localized("tuning_openc")
        case "std7": return localized("tuning_std7")
        case "bass4": return localized("tuning_bass4")
        case "bass5": return localized("tuning_bass5")
        case "bass6": return localized("tuning_bass6")
        case "bassdropd": return localized("tuning_bassdropd")
        case "basshalf": return localized("tuning_basshalf")
        case "uke": return localized("tuning_uke")
        case "ukelow": return localized("tuning_ukelow")
        case "ukeD": return localized("tuning_ukeD")
        case "ukebari": return localized("tuning_ukebari")
        default: return tuning.name
        }
    }

    static func instrumentName(_ instrument: Instrument) -> String {
        switch instrument {
        case .guitar: return localized("instrument_guitar")
        case .bass: return localized("instrument_bass")
        case .ukulele: return localized("instrument_ukulele")
        }
    }

    static func hintText(_ hint: TunerHint) -> String {
        switch hint {
        case .tooNoisy:
            return localized("hint_too_noisy")
        case .chromaticIdle:
            return localized("hint_chromatic")
        case .allDone:
            return localized("hint_all_done")
        case .playString(let number, let noteName):
            return formatted("hint_play_string", Int64(number), noteName)
        case .playAny:
            return localized("hint_play_any")
        case .notAString(let heardNoteName):
            return formatted("hint_not_a_string", heardNoteName)
        case .otherString(let number, let noteName):
            return formatted("hint_other_string", Int64(number), noteName)
        case .tooHigh(let semitones):
            return plural("hint_too_high", count: semitones)
        case .farLow(let semitones):
            return plural("hint_far_low", count: semitones)
        case .inTune:
            return localized("hint_in_tune")
        case .hold:
            return localized("hint_hold")
        case .tuneUp:
            return localized("hint_tune_up") + " ↑"
        case .tuneDown:
            return localized("hint_tune_down") + " ↓"
        }
    }

    static func strobeHintText(_ hint: StrobeHint) -> String {
        switch hint {
        case .still: return localized("strobe_still")
        case .driftLeft: return localized("strobe_left")
        case .driftRight: return localized("strobe_right")
        case .base(let base): return hintText(base)
        }
    }

    static func readingA11yText(_ a11y: ReadingA11y, hint: TunerHint) -> String {
        switch a11y {
        case .noSignal:
            return localized("a11y_no_signal")
        case .tooNoisy:
            return localized("hint_too_noisy")
        case .unmatched(let noteName):
            return formatted("hint_not_a_string", noteName)
        case .otherString(let noteName):
            if case .otherString(let number, let targetNote) = hint {
                return formatted("hint_other_string", Int64(number), targetNote)
            }
            return noteName
        case .tooHigh(let noteName, let semitones):
            return "\(noteName), \(plural("hint_too_high", count: semitones))"
        case .inTune(let noteName):
            return formatted("a11y_in_tune", noteName)
        case .flat(let noteName, let roundedCents):
            return formatted("a11y_flat", noteName, Int64(roundedCents))
        case .sharp(let noteName, let roundedCents):
            return formatted("a11y_sharp", noteName, Int64(roundedCents))
        }
    }

    static func stringA11y(number: Int, noteName: String, done: Bool) -> String {
        if done {
            return formatted("a11y_string_done", Int64(number), noteName)
        }
        return formatted("a11y_string", Int64(number), noteName)
    }

    static func doneTitle(stringsCount: Int) -> String {
        plural("done_title", count: stringsCount)
    }

    static func doneSubtitle(tuning: Tuning, a4: Int) -> String {
        formatted("done_subtitle", tuningName(tuning), Int64(a4))
    }
}
