import Foundation

public enum SignalApiError: Error, Sendable {
    case invalidURL
    case httpStatus(Int, String)
    case decodingFailed
}

/// Pure Foundation async/await client for `apps/baby-monitor-signal` including APNs push token sync.
public final class SignalApiClient: Sendable {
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
        return try decoder.decode(CreateRoomResponse.self, from: data)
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
        let data = try await send(path: "/v1/rooms/\(roomId)/devices", method: "GET", headers: headers)
        return try decoder.decode(DevicesResponse.self, from: data)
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
        _ = try await send(path: "/v1/rooms/\(roomId)/push-token", method: "POST", body: try encoder.encode(body))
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
        _ = try await send(path: "/v1/rooms/\(roomId)/push-token", method: "DELETE", headers: headers)
    }

    private func send(
        path: String,
        method: String,
        headers: [String: String] = [:],
        body: Data? = nil
    ) async throws -> Data {
        guard let url = URL(string: path, relativeTo: baseURL) else {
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
