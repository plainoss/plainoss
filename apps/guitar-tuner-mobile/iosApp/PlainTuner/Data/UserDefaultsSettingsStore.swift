import Foundation
import TunerCore

protocol SettingsStoring: Sendable {
    func loadSettings() -> TunerSettings
    func saveSettings(_ settings: TunerSettings)
    func loadCustomTunings() -> [Tuning]
    func saveCustomTunings(_ tunings: [Tuning])
}

final class UserDefaultsSettingsStore: SettingsStoring, @unchecked Sendable {
    private static let settingsKey = "tuner_settings_v1"
    private static let customTuningsKey = "tuner_custom_tunings_v1"

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    func loadSettings() -> TunerSettings {
        guard let map = defaults.dictionary(forKey: Self.settingsKey) as? [String: String] else {
            return TunerSettings()
        }
        return SettingsCodec.decode(map)
    }

    func saveSettings(_ settings: TunerSettings) {
        defaults.set(SettingsCodec.encode(settings), forKey: Self.settingsKey)
    }

    func loadCustomTunings() -> [Tuning] {
        guard let encoded = defaults.string(forKey: Self.customTuningsKey) else {
            return []
        }
        return TuningCodec.decode(encoded)
    }

    func saveCustomTunings(_ tunings: [Tuning]) {
        defaults.set(TuningCodec.encode(tunings), forKey: Self.customTuningsKey)
    }
}
