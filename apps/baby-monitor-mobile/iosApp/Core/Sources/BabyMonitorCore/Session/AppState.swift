import Foundation

public enum AppRole: String, Codable, Sendable {
    case baby
    case parent
}

public enum BabyPhoneStatusKind: String, Codable, Sendable {
    case checking
    case listening
    case notListening
    case unreachable
    case unknown
    case offline
}

public struct BabyPhoneEntry: Equatable, Identifiable, Sendable {
    public let roomId: String
    public var name: String
    public var status: BabyPhoneStatusKind
    public var lastSeenMs: Int64?
    public var pairKey: Data

    public var id: String { roomId }

    public init(roomId: String, name: String, status: BabyPhoneStatusKind = .checking, lastSeenMs: Int64? = nil, pairKey: Data) {
        self.roomId = roomId
        self.name = name
        self.status = status
        self.lastSeenMs = lastSeenMs
        self.pairKey = pairKey
    }
}

public enum NightMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case auto
    case on
    case off

    public var id: String { rawValue }
}

public struct AppSettings: Codable, Equatable, Sendable {
    public var alertMode: AlertMode
    public var gentleChime: Bool
    public var linkAlarmEnabled: Bool
    public var lowBatteryAlert: Bool
    public var hearEverything: Bool
    public var nightLightOn: Bool
    public var nightLightLevel: Double
    public var nightLightTorch: Bool
    public var dimNurseryScreen: Bool
    public var nightMode: NightMode
    public var videoAutoStopMinutes: Int
    public var showHears: Bool

    public init(
        alertMode: AlertMode = .crying,
        gentleChime: Bool = false,
        linkAlarmEnabled: Bool = true,
        lowBatteryAlert: Bool = true,
        hearEverything: Bool = false,
        nightLightOn: Bool = false,
        nightLightLevel: Double = 0.25,
        nightLightTorch: Bool = false,
        dimNurseryScreen: Bool = true,
        nightMode: NightMode = .auto,
        videoAutoStopMinutes: Int = 10,
        showHears: Bool = true
    ) {
        self.alertMode = alertMode
        self.gentleChime = gentleChime
        self.linkAlarmEnabled = linkAlarmEnabled
        self.lowBatteryAlert = lowBatteryAlert
        self.hearEverything = hearEverything
        self.nightLightOn = nightLightOn
        self.nightLightLevel = nightLightLevel
        self.nightLightTorch = nightLightTorch
        self.dimNurseryScreen = dimNurseryScreen
        self.nightMode = nightMode
        self.videoAutoStopMinutes = videoAutoStopMinutes
        self.showHears = showHears
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        if let rawMode = try container.decodeIfPresent(String.self, forKey: .alertMode) {
            if let mode = AlertMode(rawValue: rawMode) {
                self.alertMode = mode
            } else {
                // Accept legacy uppercase persisted values.
                switch rawMode {
                case "CRYING": self.alertMode = .crying
                case "BABY_SOUNDS": self.alertMode = .babySounds
                case "ANY_SOUND": self.alertMode = .anySound
                default: self.alertMode = .crying
                }
            }
        } else {
            self.alertMode = .crying
        }
        self.gentleChime = try container.decodeIfPresent(Bool.self, forKey: .gentleChime) ?? false
        self.linkAlarmEnabled = try container.decodeIfPresent(Bool.self, forKey: .linkAlarmEnabled) ?? true
        self.lowBatteryAlert = try container.decodeIfPresent(Bool.self, forKey: .lowBatteryAlert) ?? true
        self.hearEverything = try container.decodeIfPresent(Bool.self, forKey: .hearEverything) ?? false
        self.nightLightOn = try container.decodeIfPresent(Bool.self, forKey: .nightLightOn) ?? false
        self.nightLightLevel = try container.decodeIfPresent(Double.self, forKey: .nightLightLevel) ?? 0.25
        self.nightLightTorch = try container.decodeIfPresent(Bool.self, forKey: .nightLightTorch) ?? false
        self.dimNurseryScreen = try container.decodeIfPresent(Bool.self, forKey: .dimNurseryScreen) ?? true
        self.nightMode = try container.decodeIfPresent(NightMode.self, forKey: .nightMode) ?? .auto
        self.videoAutoStopMinutes = try container.decodeIfPresent(Int.self, forKey: .videoAutoStopMinutes) ?? 10
        self.showHears = try container.decodeIfPresent(Bool.self, forKey: .showHears) ?? true
    }
}
