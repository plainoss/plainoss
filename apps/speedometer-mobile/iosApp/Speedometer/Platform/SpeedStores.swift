import Foundation
import SpeedometerCore

public struct AppPreferences: Sendable, Equatable, Codable {
    public var gaugeStyle: GaugeStyle
    public var speedOnly: Bool
    public var trueBlack: Bool
    public var keepScreenOn: Bool
    public var hudBoost: Bool
    public var saveHistory: Bool
    public var hudHintSeen: Bool
    public var locationAsked: Bool

    public init(
        gaugeStyle: GaugeStyle = .numeral,
        speedOnly: Bool = false,
        trueBlack: Bool = true,
        keepScreenOn: Bool = true,
        hudBoost: Bool = true,
        saveHistory: Bool = true,
        hudHintSeen: Bool = false,
        locationAsked: Bool = false
    ) {
        self.gaugeStyle = gaugeStyle
        self.speedOnly = speedOnly
        self.trueBlack = trueBlack
        self.keepScreenOn = keepScreenOn
        self.hudBoost = hudBoost
        self.saveHistory = saveHistory
        self.hudHintSeen = hudHintSeen
        self.locationAsked = locationAsked
    }
}

public struct StoredTrip: Identifiable, Sendable, Equatable {
    public let id: String
    public let summary: TripSummary

    public init(id: String, summary: TripSummary) {
        self.id = id
        self.summary = summary
    }
}

/// Private, iCloud-backup-excluded persistence matching the Android wire formats (`TripCodec`, `TripCheckpointCodec`).
public final class SpeedStores: @unchecked Sendable {
    public static let maxTrips = 50
    private static let activeFileName = "active.txt"
    private static let finishedFileName = "finished.txt"

    private let baseDir: URL
    private let tripsDir: URL
    private let checkpointDir: URL
    private let defaults: UserDefaults

    private enum Keys {
        static let unit = "speedometer.unit"
        static let limitMps = "speedometer.limit_mps"
        static let alertVibrate = "speedometer.alert_vibrate"
        static let alertChime = "speedometer.alert_chime"
        static let autoTrip = "speedometer.auto_trip"
        static let autoPause = "speedometer.auto_pause"
        static let odometerM = "speedometer.odometer_m"
        static let appPrefs = "speedometer.app_prefs"
    }

    public init(baseDir: URL? = nil, defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let root = baseDir ?? Self.defaultDirectory()
        self.baseDir = root
        self.tripsDir = root.appendingPathComponent("trips", isDirectory: true)
        self.checkpointDir = root.appendingPathComponent("checkpoint", isDirectory: true)
        Self.ensureExcludedDirectory(root)
        Self.ensureExcludedDirectory(tripsDir)
        Self.ensureExcludedDirectory(checkpointDir)
    }

    private static func defaultDirectory() -> URL {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        return appSupport.appendingPathComponent("Speedometer", isDirectory: true)
    }

    private static func ensureExcludedDirectory(_ url: URL) {
        var dir = url
        guard !FileManager.default.fileExists(atPath: dir.path) else { return }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? dir.setResourceValues(values)
    }

    public func loadSpeedSettings() -> SpeedSettings {
        let regionCode = Locale.current.region?.identifier
        let unit = defaults.string(forKey: Keys.unit).flatMap(SpeedUnit.init(rawValue:))
            ?? defaultSpeedUnit(countryCode: regionCode)
        let limit: Double?
        if defaults.object(forKey: Keys.limitMps) != nil {
            let v = defaults.double(forKey: Keys.limitMps)
            limit = (v.isFinite && v > 0) ? v : nil
        } else {
            limit = nil
        }
        return SpeedSettings(
            unit: unit,
            limitMps: limit,
            alertVibrate: defaults.object(forKey: Keys.alertVibrate) as? Bool ?? true,
            alertChime: defaults.object(forKey: Keys.alertChime) as? Bool ?? false,
            autoTrip: defaults.object(forKey: Keys.autoTrip) as? Bool ?? true,
            autoPause: defaults.object(forKey: Keys.autoPause) as? Bool ?? true
        )
    }

    public func saveSpeedSettings(_ s: SpeedSettings) {
        defaults.set(s.unit.rawValue, forKey: Keys.unit)
        if let limit = s.limitMps, limit.isFinite, limit > 0 {
            defaults.set(limit, forKey: Keys.limitMps)
        } else {
            defaults.removeObject(forKey: Keys.limitMps)
        }
        defaults.set(s.alertVibrate, forKey: Keys.alertVibrate)
        defaults.set(s.alertChime, forKey: Keys.alertChime)
        defaults.set(s.autoTrip, forKey: Keys.autoTrip)
        defaults.set(s.autoPause, forKey: Keys.autoPause)
    }

    public func loadAppPreferences() -> AppPreferences {
        guard let data = defaults.data(forKey: Keys.appPrefs),
              let prefs = try? JSONDecoder().decode(AppPreferences.self, from: data) else {
            return AppPreferences()
        }
        return prefs
    }

    public func saveAppPreferences(_ prefs: AppPreferences) {
        if let data = try? JSONEncoder().encode(prefs) {
            defaults.set(data, forKey: Keys.appPrefs)
        }
    }

    public func loadOdometer() -> Double {
        let v = defaults.double(forKey: Keys.odometerM)
        return (v.isFinite && v >= 0) ? v : 0.0
    }

    public func saveOdometer(_ meters: Double) {
        guard meters.isFinite, meters >= 0 else { return }
        defaults.set(meters, forKey: Keys.odometerM)
    }

    // MARK: - Trips

    public func loadTrips() -> [StoredTrip] {
        let files = (try? FileManager.default.contentsOfDirectory(at: tripsDir, includingPropertiesForKeys: nil)) ?? []
        var items: [(Int64, URL)] = []
        for url in files {
            let name = url.lastPathComponent
            guard name.hasPrefix("trip-"), name.hasSuffix(".txt") else { continue }
            let idStr = String(name.dropFirst(5).dropLast(4))
            guard let idNum = Int64(idStr) else { continue }
            items.append((idNum, url))
        }
        items.sort { $0.0 > $1.0 }
        return items.compactMap { key, url in
            guard let text = try? String(contentsOf: url, encoding: .utf8),
                  let summary = TripCodec.decode(text) else { return nil }
            return StoredTrip(id: String(key), summary: summary)
        }
    }

    @discardableResult
    public func saveTrip(_ summary: TripSummary) -> String {
        Self.ensureExcludedDirectory(tripsDir)
        var key = max(0, summary.startEpochMs)
        while FileManager.default.fileExists(atPath: tripsDir.appendingPathComponent("trip-\(key).txt").path) {
            key += 1
        }
        let url = tripsDir.appendingPathComponent("trip-\(key).txt")
        let encoded = TripCodec.encode(summary)
        try? Data(encoded.utf8).write(to: url, options: .atomic)
        pruneTrips()
        return String(key)
    }

    public func deleteTrip(id: String) {
        guard !id.isEmpty, id.allSatisfy(\.isNumber) else { return }
        try? FileManager.default.removeItem(at: tripsDir.appendingPathComponent("trip-\(id).txt"))
    }

    public func deleteAllTrips() {
        let files = (try? FileManager.default.contentsOfDirectory(at: tripsDir, includingPropertiesForKeys: nil)) ?? []
        for url in files {
            try? FileManager.default.removeItem(at: url)
        }
    }

    private func pruneTrips() {
        let files = (try? FileManager.default.contentsOfDirectory(at: tripsDir, includingPropertiesForKeys: nil)) ?? []
        var items: [(Int64, URL)] = []
        for url in files {
            let name = url.lastPathComponent
            guard name.hasPrefix("trip-"), name.hasSuffix(".txt"),
                  let idNum = Int64(name.dropFirst(5).dropLast(4)) else { continue }
            items.append((idNum, url))
        }
        items.sort { $0.0 > $1.0 }
        for (_, url) in items.dropFirst(Self.maxTrips) {
            try? FileManager.default.removeItem(at: url)
        }
    }

    // MARK: - Checkpoints

    public func readActiveCheckpoint() -> TripCheckpoint? {
        let url = checkpointDir.appendingPathComponent(Self.activeFileName)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return nil }
        return TripCheckpointCodec.decode(text)
    }

    public func writeActiveCheckpoint(_ checkpoint: TripCheckpoint?) {
        let url = checkpointDir.appendingPathComponent(Self.activeFileName)
        if let checkpoint {
            Self.ensureExcludedDirectory(checkpointDir)
            try? Data(TripCheckpointCodec.encode(checkpoint).utf8).write(to: url, options: .atomic)
        } else {
            try? FileManager.default.removeItem(at: url)
        }
    }

    public func readFinishedSummary() -> TripSummary? {
        let url = checkpointDir.appendingPathComponent(Self.finishedFileName)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return nil }
        return TripCodec.decode(text)
    }

    public func writeFinishedSummary(_ summary: TripSummary?) {
        let url = checkpointDir.appendingPathComponent(Self.finishedFileName)
        if let summary {
            Self.ensureExcludedDirectory(checkpointDir)
            try? Data(TripCodec.encode(summary).utf8).write(to: url, options: .atomic)
        } else {
            try? FileManager.default.removeItem(at: url)
        }
    }
}
