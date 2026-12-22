import Foundation

public enum AlertMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case crying = "crying"
    case babySounds = "baby"
    case anySound = "sound"

    public var id: String { rawValue }
}

public enum SessionState: String, Codable, Sendable {
    case quiet = "quiet"
    case stirring = "stirring"
    case alert = "alert"
}

public enum Heard: String, Codable, CaseIterable, Sendable {
    case quiet = "quiet"
    case crying = "crying"
    case baby = "baby"
    case talking = "talking"
    case music = "music"
    case breathing = "breathing"
    case coughing = "coughing"
    case noise = "noise"
}

public struct HeardSound: Codable, Equatable, Sendable {
    public static let topCount = 3
    public let i: Int
    public let s: Float

    public init(i: Int, s: Float) {
        self.i = i
        self.s = s
    }
}

public enum NurseryProblem: String, Codable, Sendable {
    case microphone = "microphone"
    case detection = "detection"
}

public enum DeviceRole: String, Codable, Sendable {
    case baby
    case parent
}

public struct DeviceInfo: Codable, Equatable, Sendable {
    public let id: String
    public let pub: String
    public let name: String

    public init(id: String, pub: String, name: String) {
        self.id = id
        self.pub = pub
        self.name = name
    }
}

public struct RoomDevice: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let role: DeviceRole
    public let name: String
    public let pairedAt: Int64?
    public let online: Bool
    public let listening: Bool?
    public let lastSeen: Int64?
    public let stopped: Bool?
    /// Legacy alias for `stopped` during rolling upgrades.
    public let bye: Bool?

    public var didStop: Bool { stopped ?? bye ?? false }

    public init(
        id: String,
        role: DeviceRole,
        name: String,
        pairedAt: Int64? = nil,
        online: Bool,
        listening: Bool? = nil,
        lastSeen: Int64? = nil,
        stopped: Bool? = nil,
        bye: Bool? = nil
    ) {
        self.id = id
        self.role = role
        self.name = name
        self.pairedAt = pairedAt
        self.online = online
        self.listening = listening
        self.lastSeen = lastSeen
        self.stopped = stopped
        self.bye = bye
    }
}

public struct PendingDevice: Codable, Equatable, Identifiable, Sendable {
    public let id: String
    public let name: String
    public let pub: String
    public let proof: String
    public let expiresAt: Int64
}

public struct IceServer: Codable, Equatable, Sendable {
    public let urls: [String]
    public let username: String?
    public let credential: String?

    public init(urls: [String], username: String? = nil, credential: String? = nil) {
        self.urls = urls
        self.username = username
        self.credential = credential
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        if let arr = try? c.decode([String].self, forKey: .urls) {
            self.urls = arr
        } else {
            self.urls = [try c.decode(String.self, forKey: .urls)]
        }
        self.username = try c.decodeIfPresent(String.self, forKey: .username)
        self.credential = try c.decodeIfPresent(String.self, forKey: .credential)
    }
}

// MARK: - Sealed Peer Messages (exact Android Messages.kt wire contract)

public struct HelloMsg: Codable, Equatable, Sendable {
    public let t: String
    public let rx: String
    public let ack: String?

    public init(rx: String, ack: String? = nil) {
        self.t = "hello"
        self.rx = rx
        self.ack = ack
    }
}

public struct OfferMsg: Codable, Equatable, Sendable {
    public let t: String
    public let sdp: String
    public let session: String

    public init(sdp: String, session: String) {
        self.t = "offer"
        self.sdp = sdp
        self.session = session
    }
}

public struct AnswerMsg: Codable, Equatable, Sendable {
    public let t: String
    public let sdp: String
    public let session: String

    public init(sdp: String, session: String) {
        self.t = "answer"
        self.sdp = sdp
        self.session = session
    }
}

public struct IceMsg: Codable, Equatable, Sendable {
    public let t: String
    public let session: String
    public let candidate: String
    public let sdpMid: String?
    public let sdpMLineIndex: Int

    public init(session: String, candidate: String, sdpMid: String? = nil, sdpMLineIndex: Int = 0) {
        self.t = "ice"
        self.session = session
        self.candidate = candidate
        self.sdpMid = sdpMid
        self.sdpMLineIndex = sdpMLineIndex
    }
}

public struct HangupMsg: Codable, Equatable, Sendable {
    public let t: String
    public let session: String

    public init(session: String) {
        self.t = "hangup"
        self.session = session
    }
}

public struct StatusMsg: Codable, Equatable, Sendable {
    public let t: String
    public let level: Float
    public let state: SessionState
    public let battery: Int
    public let charging: Bool
    public let camera: Bool
    public let talk: Bool
    public let since: Int64
    public let glowLevel: Float
    public let torch: Bool
    public let front: Bool
    public let canFlip: Bool
    public let hasTorch: Bool
    public let torchLeftS: Int
    public let problem: NurseryProblem?
    public let hears: Heard?
    public let top: [HeardSound]?

    public init(
        level: Float = 0,
        state: SessionState = .quiet,
        battery: Int = -1,
        charging: Bool = false,
        camera: Bool = false,
        talk: Bool = false,
        since: Int64 = 0,
        glowLevel: Float = 0,
        torch: Bool = false,
        front: Bool = false,
        canFlip: Bool = false,
        hasTorch: Bool = false,
        torchLeftS: Int = 0,
        problem: NurseryProblem? = nil,
        hears: Heard? = nil,
        top: [HeardSound]? = nil
    ) {
        self.t = "status"
        self.level = level
        self.state = state
        self.battery = battery
        self.charging = charging
        self.camera = camera
        self.talk = talk
        self.since = since
        self.glowLevel = glowLevel
        self.torch = torch
        self.front = front
        self.canFlip = canFlip
        self.hasTorch = hasTorch
        self.torchLeftS = torchLeftS
        self.problem = problem
        self.hears = hears
        self.top = top
    }
}

public struct AlertMsg: Codable, Equatable, Sendable {
    public let t: String
    public let mode: AlertMode
    public let test: Bool
    public let level: Float
    public let startedAt: Int64

    public init(mode: AlertMode = .crying, test: Bool = false, level: Float = 0, startedAt: Int64) {
        self.t = "alert"
        self.mode = mode
        self.test = test
        self.level = level
        self.startedAt = startedAt
    }
}

public struct AlertEndMsg: Codable, Equatable, Sendable {
    public let t: String
    public let startedAt: Int64
    public let endedAt: Int64
    public let mode: AlertMode
    public let test: Bool
    public let held: Bool
    public let missed: Bool

    public init(
        startedAt: Int64,
        endedAt: Int64,
        mode: AlertMode = .crying,
        test: Bool = false,
        held: Bool = false,
        missed: Bool = false
    ) {
        self.t = "alert_end"
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.mode = mode
        self.test = test
        self.held = held
        self.missed = missed
    }
}

public struct CommandMsg: Codable, Equatable, Sendable {
    public static let video = "video"
    public static let glow = "glow"
    public static let talk = "talk"
    public static let alarm = "alarm"
    public static let camera = "camera"
    public static let hears = "hears"
    public static let screen = "screen"
    public static let stopSession = "stop_session"

    public let t: String
    public let name: String
    public let on: Bool
    public let level: Float?
    public let torch: Bool?
    public let front: Bool?
    public let detail: Bool?

    public init(
        name: String,
        on: Bool,
        level: Float? = nil,
        torch: Bool? = nil,
        front: Bool? = nil,
        detail: Bool? = nil
    ) {
        self.t = "cmd"
        self.name = name
        self.on = on
        self.level = level
        self.torch = torch
        self.front = front
        self.detail = detail
    }
}

public struct SettingsMsg: Codable, Equatable, Sendable {
    public let t: String
    public let alertMode: AlertMode

    public init(alertMode: AlertMode = .crying) {
        self.t = "settings"
        self.alertMode = alertMode
    }
}

public struct ByeMsg: Codable, Equatable, Sendable {
    public let t: String

    public init() {
        self.t = "bye"
    }
}

public enum PeerMessage: Equatable, Sendable {
    case hello(HelloMsg)
    case offer(OfferMsg)
    case answer(AnswerMsg)
    case ice(IceMsg)
    case hangup(HangupMsg)
    case status(StatusMsg)
    case alert(AlertMsg)
    case alertEnd(AlertEndMsg)
    case cmd(CommandMsg)
    case settings(SettingsMsg)
    case bye(ByeMsg)

    public var typeName: String {
        switch self {
        case .hello: return "hello"
        case .offer: return "offer"
        case .answer: return "answer"
        case .ice: return "ice"
        case .hangup: return "hangup"
        case .status: return "status"
        case .alert: return "alert"
        case .alertEnd: return "alert_end"
        case .cmd: return "cmd"
        case .settings: return "settings"
        case .bye: return "bye"
        }
    }

    public func encode() throws -> Data {
        let encoder = JSONEncoder()
        switch self {
        case .hello(let m): return try encoder.encode(m)
        case .offer(let m): return try encoder.encode(m)
        case .answer(let m): return try encoder.encode(m)
        case .ice(let m): return try encoder.encode(m)
        case .hangup(let m): return try encoder.encode(m)
        case .status(let m): return try encoder.encode(m)
        case .alert(let m): return try encoder.encode(m)
        case .alertEnd(let m): return try encoder.encode(m)
        case .cmd(let m): return try encoder.encode(m)
        case .settings(let m): return try encoder.encode(m)
        case .bye(let m): return try encoder.encode(m)
        }
    }

    public static func decode(type: String, data: Data) -> PeerMessage? {
        let decoder = JSONDecoder()
        guard let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              (obj["t"] as? String) == type else {
            return nil
        }
        switch type {
        case "hello": return (try? decoder.decode(HelloMsg.self, from: data)).map(PeerMessage.hello)
        case "offer": return (try? decoder.decode(OfferMsg.self, from: data)).map(PeerMessage.offer)
        case "answer": return (try? decoder.decode(AnswerMsg.self, from: data)).map(PeerMessage.answer)
        case "ice": return (try? decoder.decode(IceMsg.self, from: data)).map(PeerMessage.ice)
        case "hangup": return (try? decoder.decode(HangupMsg.self, from: data)).map(PeerMessage.hangup)
        case "status": return (try? decoder.decode(StatusMsg.self, from: data)).map(PeerMessage.status)
        case "alert": return (try? decoder.decode(AlertMsg.self, from: data)).map(PeerMessage.alert)
        case "alert_end": return (try? decoder.decode(AlertEndMsg.self, from: data)).map(PeerMessage.alertEnd)
        case "cmd": return (try? decoder.decode(CommandMsg.self, from: data)).map(PeerMessage.cmd)
        case "settings": return (try? decoder.decode(SettingsMsg.self, from: data)).map(PeerMessage.settings)
        case "bye": return (try? decoder.decode(ByeMsg.self, from: data)).map(PeerMessage.bye)
        default: return nil
        }
    }
}

// MARK: - HTTP Bodies

public struct CreateRoomRequest: Codable, Sendable {
    public let roomId: String
    public let device: DeviceInfo
    public let claimToken: String
    public let ts: Int64
    public let nonce: String
    public let sig: String

    public init(roomId: String, device: DeviceInfo, claimToken: String, ts: Int64, nonce: String, sig: String) {
        self.roomId = roomId
        self.device = device
        self.claimToken = claimToken
        self.ts = ts
        self.nonce = nonce
        self.sig = sig
    }
}

public struct CreateRoomResponse: Codable, Equatable, Sendable {
    public let roomId: String
    public let expiresAt: Int64

    public init(roomId: String, expiresAt: Int64) {
        self.roomId = roomId
        self.expiresAt = expiresAt
    }
}

public struct IssueCodeRequest: Codable, Sendable {
    public let roomId: String
    public let secret: String
    public let deviceId: String
    public let ts: Int64
    public let nonce: String
    public let sig: String

    public init(roomId: String, secret: String, deviceId: String, ts: Int64, nonce: String, sig: String) {
        self.roomId = roomId
        self.secret = secret
        self.deviceId = deviceId
        self.ts = ts
        self.nonce = nonce
        self.sig = sig
    }
}

public struct IssueCodeResponse: Codable, Equatable, Sendable {
    public let code: String
    public let expiresAt: Int64

    public init(code: String, expiresAt: Int64) {
        self.code = code
        self.expiresAt = expiresAt
    }
}

public struct ClaimCodeRequest: Codable, Sendable {
    public let code: String

    public init(code: String) {
        self.code = code
    }
}

public struct ClaimCodeResponse: Codable, Equatable, Sendable {
    public let roomId: String
    public let secret: String

    public init(roomId: String, secret: String) {
        self.roomId = roomId
        self.secret = secret
    }
}

public struct JoinRequest: Codable, Sendable {
    public let claimToken: String
    public let device: DeviceInfo
    public let proof: String
    public let ts: Int64
    public let nonce: String
    public let sig: String

    public init(claimToken: String, device: DeviceInfo, proof: String, ts: Int64, nonce: String, sig: String) {
        self.claimToken = claimToken
        self.device = device
        self.proof = proof
        self.ts = ts
        self.nonce = nonce
        self.sig = sig
    }
}

public struct JoinResponse: Codable, Equatable, Sendable {
    public let pending: Bool
    public let expiresAt: Int64

    public init(pending: Bool, expiresAt: Int64) {
        self.pending = pending
        self.expiresAt = expiresAt
    }
}

public struct ApproveDeviceRequest: Codable, Sendable {
    public let pub: String
    public let deviceId: String
    public let ts: Int64
    public let nonce: String
    public let sig: String

    public init(pub: String, deviceId: String, ts: Int64, nonce: String, sig: String) {
        self.pub = pub
        self.deviceId = deviceId
        self.ts = ts
        self.nonce = nonce
        self.sig = sig
    }
}

public struct PushTokenRequest: Codable, Sendable {
    public let deviceId: String
    public let token: String
    public let sandbox: Bool
    public let ts: Int64
    public let nonce: String
    public let sig: String

    public init(deviceId: String, token: String, sandbox: Bool, ts: Int64, nonce: String, sig: String) {
        self.deviceId = deviceId
        self.token = token
        self.sandbox = sandbox
        self.ts = ts
        self.nonce = nonce
        self.sig = sig
    }
}

public struct DevicesResponse: Codable, Equatable, Sendable {
    public let devices: [RoomDevice]?
    public let pending: Bool?
    public let expiresAt: Int64?
    public let serverTime: Int64?

    public init(
        devices: [RoomDevice]? = nil,
        pending: Bool? = nil,
        expiresAt: Int64? = nil,
        serverTime: Int64? = nil
    ) {
        self.devices = devices
        self.pending = pending
        self.expiresAt = expiresAt
        self.serverTime = serverTime
    }
}

public struct RelayEnvelope: Codable, Sendable {
    public let t: String
    public let from: String?
    public let to: String?
    public let box: String?
}
