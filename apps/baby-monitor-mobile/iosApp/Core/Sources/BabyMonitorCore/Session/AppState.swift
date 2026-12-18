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

public struct AppSettings: Codable, Equatable, Sendable {
    public var alertMode: AlertMode
    public var gentleChime: Bool
    public var linkAlarmEnabled: Bool
    public var lowBatteryAlert: Bool
    public var hearEverything: Bool
    public var nightLightOn: Bool
    public var dimNurseryScreen: Bool

    public init(
        alertMode: AlertMode = .crying,
        gentleChime: Bool = false,
        linkAlarmEnabled: Bool = true,
        lowBatteryAlert: Bool = true,
        hearEverything: Bool = false,
        nightLightOn: Bool = false,
        dimNurseryScreen: Bool = true
    ) {
        self.alertMode = alertMode
        self.gentleChime = gentleChime
        self.linkAlarmEnabled = linkAlarmEnabled
        self.lowBatteryAlert = lowBatteryAlert
        self.hearEverything = hearEverything
        self.nightLightOn = nightLightOn
        self.dimNurseryScreen = dimNurseryScreen
    }
}
