import BabyMonitorShared
import Foundation

/**
 * Localized string lookups backed by `Localizable.xcstrings`.
 * Note: `generate_strings.py` converts `%1$s` -> `%1$@` and `%1$d` -> `%1$lld` in `.xcstrings`,
 * so string arguments pass `String` (`%@`) and integer arguments pass `Int64` (`%lld`).
 */
enum L10n {
    static func string(_ key: String) -> String {
        NSLocalizedString(key, comment: "")
    }

    static func format(_ key: String, _ text: String) -> String {
        String(format: string(key), locale: .current, text as NSString)
    }

    static func format(_ key: String, _ number: Int) -> String {
        String(format: string(key), locale: .current, Int64(number))
    }

    static func format(_ key: String, _ number: Int32) -> String {
        String(format: string(key), locale: .current, Int64(number))
    }

    static func format2(_ key: String, _ first: Int, _ second: Int) -> String {
        String(format: string(key), locale: .current, Int64(first), Int64(second))
    }

    static func babyDisplayName(_ raw: String?) -> String {
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? string("baby_default") : trimmed
    }

    static func hearsCategory(_ heard: Heard) -> String {
        switch heard {
        case .quiet: return string("hears_quiet")
        case .crying: return string("hears_crying")
        case .baby: return string("hears_baby")
        case .talking: return string("hears_talking")
        case .music: return string("hears_music")
        case .breathing: return string("hears_breathing")
        case .coughing: return string("hears_coughing")
        case .noise: return string("hears_noise")
        }
    }

    static func nightEventTitle(_ event: NightEvent) -> String {
        switch onEnum(of: event) {
        case .alert(let e):
            switch e.mode {
            case .crying: return string(e.missed ? "ev_cry_missed" : "ev_cry")
            case .babySounds: return string(e.missed ? "ev_baby_missed" : "ev_baby")
            case .anySound: return string(e.missed ? "ev_sound_missed" : "ev_sound")
            }
        case .linkLost: return string("ev_lost")
        case .started: return string("started_monitoring")
        case .stopped: return string("stop")
        case .action(let e):
            if e.name == "video" { return string("ev_video") }
            if e.name == "going" { return string("ev_going") }
            return e.name
        }
    }

    static func alertModeLabel(_ mode: AlertMode) -> String {
        switch mode {
        case .crying: return string("am_crying")
        case .babySounds: return string("am_baby")
        case .anySound: return string("am_sound")
        }
    }
}

/**
 * Native Swift implementation of `AlertStrings` for `IosControllerHost`.
 */
final class IosAlertStrings: AlertStrings {
    override func alertTitle(mode: AlertMode, name: String) -> String {
        let display = L10n.babyDisplayName(name)
        switch mode {
        case .crying: return L10n.format("alert_crying", display)
        case .babySounds: return L10n.format("alert_baby", display)
        case .anySound: return L10n.string("alert_sound")
        }
    }

    override var alertBody: String { L10n.string("alert_body") }
    override var testTitle: String { L10n.string("alert_test") }
    override var lostTitle: String { L10n.string("lost_title") }
    override var lostBody: String { L10n.string("lost_body") }
    override var offlineTitle: String { L10n.string("conn_offline_title") }
    override var offlineBody: String { L10n.string("conn_offline_body") }
    override var lowBatteryTitle: String { L10n.string("low_battery_title") }
    override func lowBatteryBody(percent: Int32) -> String { L10n.format("low_battery_body", percent) }
    override var unpairedTitle: String { L10n.string("st_not_monitoring") }
    override var unpairedBody: String { L10n.string("unpaired_body") }
    override var notListeningBody: String { L10n.string("st_off_title") }

    override func missedTitle(mode: AlertMode, name: String) -> String {
        let display = L10n.babyDisplayName(name)
        switch mode {
        case .crying: return L10n.format("cry_missed_title", display)
        case .babySounds: return L10n.format("baby_missed_title", display)
        case .anySound: return L10n.string("sound_missed_title")
        }
    }

    override var missedBody: String { L10n.string("cry_missed_body") }

    override func pairingRequestTitle(name: String) -> String {
        let display = BmFormat.friendlyName(name) ?? L10n.string("approve_someone")
        return L10n.format("approve_title", display)
    }

    override var pairingRequestBody: String { L10n.string("pairing_request_body") }

    override func problemTitle(problem: NurseryProblem) -> String {
        switch problem {
        case .microphone: return L10n.string("problem_mic")
        case .detection: return L10n.string("problem_detection")
        }
    }

    override func problemBody(problem: NurseryProblem) -> String {
        switch problem {
        case .microphone: return L10n.string("problem_mic_body")
        case .detection: return L10n.string("problem_detection_body")
        }
    }
}
