import Foundation

public enum NightEventKind: String, Codable, Sendable {
    case alert
    case alertEnd = "alert_end"
    case linkLost = "link_lost"
    case linkBack = "link_back"
    case lowBattery = "low_battery"
    case sessionStart = "session_start"
    case sessionStop = "session_stop"
}

public struct NightEvent: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let kind: NightEventKind
    public let atMs: Int64
    public let durationMs: Int64?
    public let note: String?

    public init(id: String = UUID().uuidString, kind: NightEventKind, atMs: Int64, durationMs: Int64? = nil, note: String? = nil) {
        self.id = id
        self.kind = kind
        self.atMs = atMs
        self.durationMs = durationMs
        self.note = note
    }
}

public struct NightLog: Sendable {
    public static let retentionMs: Int64 = 7 * 24 * 60 * 60 * 1_000
    public private(set) var events: [NightEvent]

    public init(events: [NightEvent] = []) {
        self.events = events
    }

    public mutating func append(_ event: NightEvent, nowMs: Int64) {
        events.append(event)
        prune(nowMs: nowMs)
    }

    public mutating func prune(nowMs: Int64) {
        let cutoff = nowMs - Self.retentionMs
        events.removeAll { $0.atMs < cutoff }
    }
}
