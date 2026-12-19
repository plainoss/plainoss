import Foundation

public enum SignalApiError: Error, Sendable, Equatable {
    case invalidURL
    case httpStatus(Int, String)
    case decodingFailed
}

/// Abstract contract for `apps/baby-monitor-signal` HTTP API so app logic can be tested deterministically.
public protocol SignalApiServing: Sendable {
    func createRoom(
        roomId: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        claimToken: String,
        nowMs: Int64
    ) async throws -> CreateRoomResponse

    func issueCode(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        secret: String,
        nowMs: Int64
    ) async throws -> IssueCodeResponse

    func claimCode(code: String) async throws -> ClaimCodeResponse

    func joinRoom(
        roomId: String,
        claimToken: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        proof: String,
        nowMs: Int64
    ) async throws -> JoinResponse

    func approveDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        targetPub: String,
        nowMs: Int64
    ) async throws -> DevicesResponse

    func removeDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        nowMs: Int64
    ) async throws

    func listDevices(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64
    ) async throws -> DevicesResponse

    func registerPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        tokenHex: String,
        sandbox: Bool,
        nowMs: Int64
    ) async throws

    func clearPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64
    ) async throws
}

public extension SignalApiServing {
    func createRoom(
        roomId: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        claimToken: String
    ) async throws -> CreateRoomResponse {
        try await createRoom(
            roomId: roomId,
            deviceId: deviceId,
            deviceName: deviceName,
            key: key,
            claimToken: claimToken,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func issueCode(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        secret: String
    ) async throws -> IssueCodeResponse {
        try await issueCode(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            secret: secret,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func joinRoom(
        roomId: String,
        claimToken: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        proof: String
    ) async throws -> JoinResponse {
        try await joinRoom(
            roomId: roomId,
            claimToken: claimToken,
            deviceId: deviceId,
            deviceName: deviceName,
            key: key,
            proof: proof,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func approveDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        targetPub: String
    ) async throws -> DevicesResponse {
        try await approveDevice(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            targetId: targetId,
            targetPub: targetPub,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func removeDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String
    ) async throws {
        try await removeDevice(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            targetId: targetId,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func listDevices(
        roomId: String,
        deviceId: String,
        key: DeviceKey
    ) async throws -> DevicesResponse {
        try await listDevices(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func registerPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        tokenHex: String,
        sandbox: Bool
    ) async throws {
        try await registerPushToken(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            tokenHex: tokenHex,
            sandbox: sandbox,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func clearPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey
    ) async throws {
        try await clearPushToken(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            nowMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }
}

/// Pure Foundation async/await client for `apps/baby-monitor-signal` including pairing codes and APNs push token sync.
public final class SignalApiClient: SignalApiServing, Sendable {
    public let baseURL: URL
    private let session: URLSession
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    public init(baseURL: URL, session: URLSession = .shared) {
        self.baseURL = baseURL
        self.session = session
    }

    public func createRoom(
        roomId: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        claimToken: String,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws -> CreateRoomResponse {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.createString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce, claimToken: claimToken)
        let sig = try key.sign(msg)
        let body = CreateRoomRequest(
            roomId: roomId,
            device: DeviceInfo(id: deviceId, pub: key.publicKey, name: deviceName),
            claimToken: claimToken,
            ts: nowMs,
            nonce: nonce,
            sig: sig
        )
        let data = try await send(path: "/v1/rooms", method: "POST", body: try encoder.encode(body))
        return try decode(CreateRoomResponse.self, from: data)
    }

    /// Requests a live 6-digit pairing code for an open invite on the baby phone.
    public func issueCode(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        secret: String,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws -> IssueCodeResponse {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.codeString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce, secret: secret)
        let sig = try key.sign(msg)
        let body = IssueCodeRequest(
            roomId: roomId,
            secret: secret,
            deviceId: deviceId,
            ts: nowMs,
            nonce: nonce,
            sig: sig
        )
        let data = try await send(path: "/v1/codes", method: "POST", body: try encoder.encode(body))
        return try decode(IssueCodeResponse.self, from: data)
    }

    /// Claims a 6-digit pairing code once on the parent phone, returning `{ roomId, secret }`.
    public func claimCode(code: String) async throws -> ClaimCodeResponse {
        let body = ClaimCodeRequest(code: Pairing.normaliseCode(code))
        let data = try await send(path: "/v1/codes/claim", method: "POST", body: try encoder.encode(body))
        return try decode(ClaimCodeResponse.self, from: data)
    }

    /// Requests to join a room as a parent phone using an invite's claimToken and HMAC proof.
    public func joinRoom(
        roomId: String,
        claimToken: String,
        deviceId: String,
        deviceName: String,
        key: DeviceKey,
        proof: String,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws -> JoinResponse {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.joinString(
            roomId: roomId,
            deviceId: deviceId,
            ts: nowMs,
            nonce: nonce,
            claimToken: claimToken,
            proof: proof
        )
        let sig = try key.sign(msg)
        let body = JoinRequest(
            claimToken: claimToken,
            device: DeviceInfo(id: deviceId, pub: key.publicKey, name: deviceName),
            proof: proof,
            ts: nowMs,
            nonce: nonce,
            sig: sig
        )
        let safeRoomId = try Self.validatePathSegment(roomId)
        let data = try await send(path: "/v1/rooms/\(safeRoomId)/join", method: "POST", body: try encoder.encode(body))
        return try decode(JoinResponse.self, from: data)
    }

    /// Approves a pending parent device (called by the baby phone).
    public func approveDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        targetPub: String,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws -> DevicesResponse {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.approveString(
            roomId: roomId,
            deviceId: deviceId,
            ts: nowMs,
            nonce: nonce,
            targetId: targetId,
            targetPub: targetPub
        )
        let sig = try key.sign(msg)
        let body = ApproveDeviceRequest(
            pub: targetPub,
            deviceId: deviceId,
            ts: nowMs,
            nonce: nonce,
            sig: sig
        )
        let safeRoomId = try Self.validatePathSegment(roomId)
        let safeTargetId = try Self.validatePathSegment(targetId)
        let data = try await send(
            path: "/v1/rooms/\(safeRoomId)/devices/\(safeTargetId)/approve",
            method: "POST",
            body: try encoder.encode(body)
        )
        return try decode(DevicesResponse.self, from: data)
    }

    /// Removes a device (or denies a pending parent, or deletes the room if baby removes itself).
    public func removeDevice(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        targetId: String,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.deleteString(
            roomId: roomId,
            signerId: deviceId,
            ts: nowMs,
            nonce: nonce,
            targetId: targetId
        )
        let sig = try key.sign(msg)
        let headers = [
            "x-bm-device": deviceId,
            "x-bm-ts": String(nowMs),
            "x-bm-nonce": nonce,
            "x-bm-sig": sig,
        ]
        let safeRoomId = try Self.validatePathSegment(roomId)
        let safeTargetId = try Self.validatePathSegment(targetId)
        _ = try await send(path: "/v1/rooms/\(safeRoomId)/devices/\(safeTargetId)", method: "DELETE", headers: headers)
    }

    public func listDevices(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws -> DevicesResponse {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.devicesString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce)
        let sig = try key.sign(msg)
        let headers = [
            "x-bm-device": deviceId,
            "x-bm-ts": String(nowMs),
            "x-bm-nonce": nonce,
            "x-bm-sig": sig,
        ]
        let safeRoomId = try Self.validatePathSegment(roomId)
        let data = try await send(path: "/v1/rooms/\(safeRoomId)/devices", method: "GET", headers: headers)
        return try decode(DevicesResponse.self, from: data)
    }

    /// Registers or refreshes an APNs push token for an approved parent device.
    public func registerPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        tokenHex: String,
        sandbox: Bool,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.pushString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce, token: tokenHex)
        let sig = try key.sign(msg)
        let body = PushTokenRequest(
            deviceId: deviceId,
            token: tokenHex.lowercased(),
            sandbox: sandbox,
            ts: nowMs,
            nonce: nonce,
            sig: sig
        )
        let safeRoomId = try Self.validatePathSegment(roomId)
        _ = try await send(path: "/v1/rooms/\(safeRoomId)/push-token", method: "POST", body: try encoder.encode(body))
    }

    /// Clears a device's registered APNs push token.
    public func clearPushToken(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1_000)
    ) async throws {
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.pushString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce, token: nil)
        let sig = try key.sign(msg)
        let headers = [
            "x-bm-device": deviceId,
            "x-bm-ts": String(nowMs),
            "x-bm-nonce": nonce,
            "x-bm-sig": sig,
        ]
        let safeRoomId = try Self.validatePathSegment(roomId)
        _ = try await send(path: "/v1/rooms/\(safeRoomId)/push-token", method: "DELETE", headers: headers)
    }

    private static func validatePathSegment(_ value: String) throws -> String {
        guard !value.isEmpty, value.utf8.allSatisfy({ byte in
            (byte >= 0x41 && byte <= 0x5A) // A-Z
                || (byte >= 0x61 && byte <= 0x7A) // a-z
                || (byte >= 0x30 && byte <= 0x39) // 0-9
                || byte == 0x2D // -
                || byte == 0x5F // _
        }) else {
            throw SignalApiError.invalidURL
        }
        return value
    }

    private func decode<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw SignalApiError.decodingFailed
        }
    }

    private func send(
        path: String,
        method: String,
        headers: [String: String] = [:],
        body: Data? = nil
    ) async throws -> Data {
        guard let url = URL(string: path, relativeTo: baseURL)?.absoluteURL else {
            throw SignalApiError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 15
        if body != nil {
            request.setValue("application/json", forHTTPHeaderField: "content-type")
            request.httpBody = body
        }
        for (k, v) in headers {
            request.setValue(v, forHTTPHeaderField: k)
        }
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw SignalApiError.httpStatus(0, "no http response")
        }
        guard (200..<300).contains(http.statusCode) else {
            throw SignalApiError.httpStatus(http.statusCode, String(data: data, encoding: .utf8) ?? "")
        }
        return data
    }
}
