@testable import BabyMonitorCore
import CryptoKit
import Foundation
import XCTest

private final class StubURLProtocol: URLProtocol, @unchecked Sendable {
    static let lock = NSLock()
    nonisolated(unsafe) static var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        Self.lock.lock()
        let current = Self.handler
        Self.lock.unlock()
        guard let current else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        do {
            let (response, data) = try current(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

private struct TestDeviceKey: DeviceKey {
    let privateKey = P256.Signing.PrivateKey()
    var publicKey: String { Base64Url.encode(privateKey.publicKey.x963Representation) }

    func sign(_ message: String) throws -> String {
        let sig = try privateKey.signature(for: Data(message.utf8))
        return Base64Url.encode(sig.rawRepresentation)
    }
}

private func readBody(_ request: URLRequest) -> Data? {
    if let body = request.httpBody { return body }
    guard let stream = request.httpBodyStream else { return nil }
    stream.open()
    defer { stream.close() }
    var data = Data()
    let bufferSize = 4096
    let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: bufferSize)
    defer { buffer.deallocate() }
    while stream.hasBytesAvailable {
        let read = stream.read(buffer, maxLength: bufferSize)
        if read <= 0 { break }
        data.append(buffer, count: read)
    }
    return data
}

final class SignalApiContractTests: XCTestCase {
    private var session: URLSession!
    private var client: SignalApiClient!
    private let baseURL = URL(string: "https://signal.example.test")!
    private let roomId = Base64Url.encode(Data(repeating: 0x11, count: 16))
    private let deviceId = Base64Url.encode(Data(repeating: 0x22, count: 16))
    private let targetId = Base64Url.encode(Data(repeating: 0x33, count: 16))
    private let secret = Data(repeating: 0x44, count: 32)
    private let key = TestDeviceKey()
    private let targetKey = TestDeviceKey()
    private let nowMs: Int64 = 1_750_000_000_000

    override func setUp() {
        super.setUp()
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [StubURLProtocol.self]
        session = URLSession(configuration: config)
        client = SignalApiClient(baseURL: baseURL, session: session)
    }

    override func tearDown() {
        StubURLProtocol.lock.lock()
        StubURLProtocol.handler = nil
        StubURLProtocol.lock.unlock()
        session = nil
        client = nil
        super.tearDown()
    }

    private func stub(status: Int = 200, json: String, verify: @escaping @Sendable (URLRequest) throws -> Void) {
        StubURLProtocol.lock.lock()
        StubURLProtocol.handler = { req in
            try verify(req)
            let resp = HTTPURLResponse(url: req.url!, statusCode: status, httpVersion: nil, headerFields: nil)!
            return (resp, Data(json.utf8))
        }
        StubURLProtocol.lock.unlock()
    }

    func testCreateRoomContract() async throws {
        let claim = Pairing.claimToken(secret: secret)
        let expectedRoomId = roomId
        let expectedDeviceId = deviceId
        let expectedPub = key.publicKey
        let expectedTs = nowMs
        stub(status: 201, json: #"{"roomId":"\#(roomId)","expiresAt":1750000600000}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/rooms")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["roomId"] as? String, expectedRoomId)
            XCTAssertEqual(obj["claimToken"] as? String, claim)
            XCTAssertEqual(obj["ts"] as? Int64, expectedTs)
            let dev = try XCTUnwrap(obj["device"] as? [String: Any])
            XCTAssertEqual(dev["id"] as? String, expectedDeviceId)
            XCTAssertEqual(dev["pub"] as? String, expectedPub)
            XCTAssertEqual(dev["name"] as? String, "Nursery")
            XCTAssertNotNil(obj["nonce"] as? String)
            XCTAssertNotNil(obj["sig"] as? String)
        }
        let res = try await client.createRoom(
            roomId: roomId,
            deviceId: deviceId,
            deviceName: "Nursery",
            key: key,
            claimToken: claim,
            nowMs: nowMs
        )
        XCTAssertEqual(res.roomId, roomId)
        XCTAssertEqual(res.expiresAt, 1_750_000_600_000)
    }

    func testIssueCodeContract() async throws {
        let secretB64 = Base64Url.encode(secret)
        let expectedRoomId = roomId
        let expectedDeviceId = deviceId
        let expectedTs = nowMs
        stub(status: 201, json: #"{"code":"123456","expiresAt":1750000600000}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/codes")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["roomId"] as? String, expectedRoomId)
            XCTAssertEqual(obj["secret"] as? String, secretB64)
            XCTAssertEqual(obj["deviceId"] as? String, expectedDeviceId)
            XCTAssertEqual(obj["ts"] as? Int64, expectedTs)
        }
        let res = try await client.issueCode(roomId: roomId, deviceId: deviceId, key: key, secret: secretB64, nowMs: nowMs)
        XCTAssertEqual(res.code, "123456")
    }

    func testClaimCodeContract() async throws {
        let secretB64 = Base64Url.encode(secret)
        stub(status: 200, json: #"{"roomId":"\#(roomId)","secret":"\#(secretB64)"}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/codes/claim")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["code"] as? String, "123456")
        }
        let res = try await client.claimCode(code: "123 456")
        XCTAssertEqual(res.roomId, roomId)
        XCTAssertEqual(res.secret, secretB64)
    }

    func testJoinRoomContract() async throws {
        let claim = Pairing.claimToken(secret: secret)
        let pairKey = try XCTUnwrap(Pairing.pairKey(roomId: roomId, secret: secret))
        let proof = Pairing.joinProof(pairKey: pairKey, roomId: roomId, deviceId: deviceId, pub: key.publicKey)
        let expectedRoomId = roomId
        stub(status: 202, json: #"{"pending":true,"expiresAt":1750000600000}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/rooms/\(expectedRoomId)/join")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["claimToken"] as? String, claim)
            XCTAssertEqual(obj["proof"] as? String, proof)
            XCTAssertNotNil(obj["device"] as? [String: Any])
        }
        let res = try await client.joinRoom(
            roomId: roomId,
            claimToken: claim,
            deviceId: deviceId,
            deviceName: "Parent",
            key: key,
            proof: proof,
            nowMs: nowMs
        )
        XCTAssertTrue(res.pending)
    }

    func testApproveAndRemoveDeviceContracts() async throws {
        let expectedRoomId = roomId
        let expectedDeviceId = deviceId
        let expectedTargetId = targetId
        let expectedTargetPub = targetKey.publicKey
        let expectedTs = nowMs
        stub(status: 201, json: #"{"devices":[]}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/rooms/\(expectedRoomId)/devices/\(expectedTargetId)/approve")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["pub"] as? String, expectedTargetPub)
            XCTAssertEqual(obj["deviceId"] as? String, expectedDeviceId)
        }
        _ = try await client.approveDevice(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            targetId: targetId,
            targetPub: targetKey.publicKey,
            nowMs: nowMs
        )

        stub(status: 204, json: "") { req in
            XCTAssertEqual(req.httpMethod, "DELETE")
            XCTAssertEqual(req.url?.path, "/v1/rooms/\(expectedRoomId)/devices/\(expectedTargetId)")
            XCTAssertEqual(req.value(forHTTPHeaderField: "x-bm-device"), expectedDeviceId)
            XCTAssertEqual(req.value(forHTTPHeaderField: "x-bm-ts"), String(expectedTs))
            XCTAssertNotNil(req.value(forHTTPHeaderField: "x-bm-nonce"))
            XCTAssertNotNil(req.value(forHTTPHeaderField: "x-bm-sig"))
        }
        try await client.removeDevice(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            targetId: targetId,
            nowMs: nowMs
        )
    }

    func testPushTokenRegisterAndClearContracts() async throws {
        let token = "0a1b2c3d4e5f"
        let expectedRoomId = roomId
        let expectedDeviceId = deviceId
        stub(status: 200, json: #"{"ok":true}"#) { req in
            XCTAssertEqual(req.httpMethod, "POST")
            XCTAssertEqual(req.url?.path, "/v1/rooms/\(expectedRoomId)/push-token")
            let body = try XCTUnwrap(readBody(req))
            let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
            XCTAssertEqual(obj["token"] as? String, token)
            XCTAssertEqual(obj["sandbox"] as? Bool, true)
            XCTAssertEqual(obj["deviceId"] as? String, expectedDeviceId)
        }
        try await client.registerPushToken(
            roomId: roomId,
            deviceId: deviceId,
            key: key,
            tokenHex: token.uppercased(),
            sandbox: true,
            nowMs: nowMs
        )

        stub(status: 200, json: #"{"ok":true}"#) { req in
            XCTAssertEqual(req.httpMethod, "DELETE")
            XCTAssertEqual(req.url?.path, "/v1/rooms/\(expectedRoomId)/push-token")
            XCTAssertEqual(req.value(forHTTPHeaderField: "x-bm-device"), expectedDeviceId)
            XCTAssertNotNil(req.value(forHTTPHeaderField: "x-bm-sig"))
        }
        try await client.clearPushToken(roomId: roomId, deviceId: deviceId, key: key, nowMs: nowMs)
    }

    func testHttpErrorPropagatesStatusCode() async {
        stub(status: 404, json: #"{"error":"not_found"}"#) { _ in }
        do {
            _ = try await client.claimCode(code: "000000")
            XCTFail("Expected SignalApiError.httpStatus")
        } catch let SignalApiError.httpStatus(code, _) {
            XCTAssertEqual(code, 404)
        } catch {
            XCTFail("Unexpected error: \(error)")
        }
    }
}
