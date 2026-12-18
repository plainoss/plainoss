import CryptoKit
import Foundation

public enum DeviceCrypto {
    public static func sha256(_ data: Data) -> Data {
        Data(SHA256.hash(data: data))
    }

    public static func hmacSha256(key: Data, data: Data) -> Data {
        let mac = HMAC<SHA256>.authenticationCode(for: data, using: SymmetricKey(data: key))
        return Data(mac)
    }

    public static func hkdfSha256(ikm: Data, salt: Data, info: Data, length: Int) -> Data {
        let derived = HKDF<SHA256>.deriveKey(
            inputKeyMaterial: SymmetricKey(data: ikm),
            salt: salt,
            info: info,
            outputByteCount: length
        )
        return derived.withUnsafeBytes { Data($0) }
    }

    public static func randomBytes(_ count: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        let status = SecRandomCopyBytes(kSecRandomDefault, count, &bytes)
        precondition(status == errSecSuccess, "SecRandomCopyBytes failed: \(status)")
        return Data(bytes)
    }
}

public protocol DeviceKey: Sendable {
    /// 65-byte uncompressed P-256 public key encoded as base64url.
    var publicKey: String { get }
    /// Signs UTF-8 message bytes with ECDSA P-256 SHA-256 and returns IEEE P1363 r||s (64 bytes, base64url).
    func sign(_ message: String) throws -> String
}

public struct PairingInvite: Equatable, Sendable {
    public static let prefix = "bm1:"
    public static let linkBase = "https://babymonitor.plainoss.app/p"
    public static let roomIdBytes = 16
    public static let secretBytes = 32

    public let roomId: String
    public let secret: Data

    public init?(roomId: String, secret: Data) {
        guard let roomData = Base64Url.decode(roomId),
              roomData.count == Self.roomIdBytes,
              secret.count == Self.secretBytes else {
            return nil
        }
        self.roomId = Base64Url.encode(roomData)
        self.secret = secret
    }

    public static func create(roomId: String) -> PairingInvite {
        PairingInvite(roomId: roomId, secret: DeviceCrypto.randomBytes(secretBytes))!
    }

    public var payload: String {
        "\(Self.prefix)\(roomId).\(Base64Url.encode(secret))"
    }

    public var link: String {
        "\(Self.linkBase)#\(payload)"
    }

    public var claimToken: String {
        Pairing.claimToken(secret: secret)
    }

    public static func parse(_ text: String) -> PairingInvite? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let payload: String
        if trimmed.hasPrefix(prefix) {
            payload = trimmed
        } else if let hashIndex = trimmed.range(of: "#\(prefix)") {
            payload = String(trimmed[trimmed.index(after: hashIndex.lowerBound)...])
        } else {
            return nil
        }
        let body = String(payload.dropFirst(prefix.count))
        let parts = body.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 2,
              let roomData = Base64Url.decode(String(parts[0])),
              let secretData = Base64Url.decode(String(parts[1])),
              roomData.count == roomIdBytes,
              secretData.count == secretBytes else {
            return nil
        }
        return PairingInvite(roomId: Base64Url.encode(roomData), secret: secretData)
    }
}

public enum PairingVia: String, Codable, Sendable {
    case qr = "QR"
    case code = "CODE"
}

public enum Pairing {
    private static let claimLabel = Data("bm-claim-v1".utf8)
    private static let pairInfo = Data("bm-pair-v1".utf8)
    private static let proofLabel = "bm-join-proof-v1"
    private static let checkLabel = "bm-check-v1"
    public static let codeLength = 6

    public static func claimToken(secret: Data) -> String {
        Base64Url.encode(DeviceCrypto.sha256(claimLabel + secret))
    }

    public static func pairKey(roomId: String, secret: Data) -> Data? {
        guard let salt = Base64Url.decode(roomId) else { return nil }
        return DeviceCrypto.hkdfSha256(ikm: secret, salt: salt, info: pairInfo, length: 32)
    }

    public static func joinProof(pairKey: Data, roomId: String, deviceId: String, pub: String) -> String {
        let msg = Data("\(proofLabel)|\(roomId)|\(deviceId)|\(pub)".utf8)
        return Base64Url.encode(DeviceCrypto.hmacSha256(key: pairKey, data: msg))
    }

    public static func verifyJoinProof(pairKey: Data, roomId: String, deviceId: String, pub: String, proof: String) -> Bool {
        guard let given = Base64Url.decode(proof),
              let expected = Base64Url.decode(joinProof(pairKey: pairKey, roomId: roomId, deviceId: deviceId, pub: pub)) else {
            return false
        }
        return Base64Url.constantTimeEquals(given, expected)
    }

    public static func checkNumber(proof: String) -> String {
        let h = [UInt8](DeviceCrypto.sha256(Data("\(checkLabel)|\(proof)".utf8)))
        let n = (UInt32(h[0]) << 24) | (UInt32(h[1]) << 16) | (UInt32(h[2]) << 8) | UInt32(h[3])
        return String(format: "%04u", n % 10_000)
    }

    public static func normaliseCode(_ input: String) -> String {
        String(input.filter(\.isNumber).prefix(codeLength))
    }

    public static func formatCode(_ code: String) -> String {
        guard code.count == codeLength else { return code }
        let idx = code.index(code.startIndex, offsetBy: 3)
        return "\(code[..<idx]) \(code[idx...])"
    }

    public static func createString(roomId: String, deviceId: String, ts: Int64, nonce: String, claimToken: String) -> String {
        "bm-create-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(claimToken)"
    }

    public static func codeString(roomId: String, deviceId: String, ts: Int64, nonce: String, secret: String) -> String {
        "bm-code-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(secret)"
    }

    public static func joinString(roomId: String, deviceId: String, ts: Int64, nonce: String, claimToken: String, proof: String) -> String {
        "bm-join-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(claimToken)|\(proof)"
    }

    public static func approveString(roomId: String, deviceId: String, ts: Int64, nonce: String, targetId: String, targetPub: String) -> String {
        "bm-approve-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(targetId)|\(targetPub)"
    }

    public static func deleteString(roomId: String, signerId: String, ts: Int64, nonce: String, targetId: String) -> String {
        "bm-delete-v1|\(roomId)|\(signerId)|\(ts)|\(nonce)|\(targetId)"
    }

    public static func devicesString(roomId: String, deviceId: String, ts: Int64, nonce: String) -> String {
        "bm-devices-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)"
    }

    public static func wsString(roomId: String, deviceId: String, ts: Int64, nonce: String, listening: Bool) -> String {
        "bm-ws-v2|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(listening ? 1 : 0)"
    }

    public static func pushString(roomId: String, deviceId: String, ts: Int64, nonce: String, token: String?) -> String {
        let hash: String
        if let token, !token.isEmpty {
            hash = Base64Url.encode(DeviceCrypto.sha256(Data(token.lowercased().utf8)))
        } else {
            hash = ""
        }
        return "bm-push-v1|\(roomId)|\(deviceId)|\(ts)|\(nonce)|\(hash)"
    }
}
