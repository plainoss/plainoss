import Foundation

public enum AlertMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case crying = "CRYING"
    case babySounds = "BABY_SOUNDS"
    case anySound = "ANY_SOUND"

    public var id: String { rawValue }
}

public enum SessionState: String, Codable, Sendable {
    case quiet = "QUIET"
    case stirring = "STIRRING"
    case alert = "ALERT"
}

public enum Heard: String, Codable, CaseIterable, Sendable {
    case quiet = "QUIET"
    case crying = "CRYING"
    case baby = "BABY"
    case talking = "TALKING"
    case music = "MUSIC"
    case breathing = "BREATHING"
    case coughing = "COUGHING"
    case noise = "NOISE"
}

public struct HeardSound: Codable, Equatable, Sendable {
    public static let topCount = 5
    public let i: Int
    public let s: Float

    public init(i: Int, s: Float) {
        self.i = i
        self.s = s
    }
}

public enum NurseryProblem: String, Codable, Sendable {
    case microphone = "MICROPHONE"
    case detection = "DETECTION"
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
    public let online: Bool
    public let listening: Bool?
    public let lastSeen: Int64?
    public let bye: Bool?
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

public struct StatusPayload: Codable, Equatable, Sendable {
    public let state: SessionState
    public let heard: Heard
    public let top: [HeardSound]?
    public let battery: Int?
    public let charging: Bool?
    public let camera: Bool?
    public let nightLight: Bool?
    public let alertMode: AlertMode?
    public let problems: [NurseryProblem]?
    public let ts: Int64

    public init(
        state: SessionState,
        heard: Heard = .quiet,
        top: [HeardSound]? = nil,
        battery: Int? = nil,
        charging: Bool? = nil,
        camera: Bool? = nil,
        nightLight: Bool? = nil,
        alertMode: AlertMode? = nil,
        problems: [NurseryProblem]? = nil,
        ts: Int64
    ) {
        self.state = state
        self.heard = heard
        self.top = top
        self.battery = battery
        self.charging = charging
        self.camera = camera
        self.nightLight = nightLight
        self.alertMode = alertMode
        self.problems = problems
        self.ts = ts
    }
}

public struct AlertPayload: Codable, Equatable, Sendable {
    public let id: String
    public let kind: String
    public let ts: Int64

    public init(id: String, kind: String, ts: Int64) {
        self.id = id
        self.kind = kind
        self.ts = ts
    }
}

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
