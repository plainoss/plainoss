import Foundation

public struct SignalEvent: Sendable {
    public let type: String
    public let from: String?
    public let to: String?
    public let box: String?
    public let rawText: String

    public init(type: String, from: String? = nil, to: String? = nil, box: String? = nil, rawText: String) {
        self.type = type
        self.from = from
        self.to = to
        self.box = box
        self.rawText = rawText
    }
}

/// Abstract WebSocket signaling seam for deterministic testing.
public protocol SignalSocketServing: Actor {
    var isConnected: Bool { get }
    func connect(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        listening: Bool,
        onEvent: @escaping @Sendable (SignalEvent) -> Void,
        onStateChange: @escaping @Sendable (Bool) -> Void
    ) throws
    func sendSealed(type: String, to peerId: String, box: String) async throws
    func sendCheck() async
    func sendLeave() async
    func disconnect()
}

/// Async WebSocket signaling client compatible with `apps/baby-monitor-signal` (`bm-ws-v2`).
public actor SignalWebSocketClient: SignalSocketServing {
    public let baseURL: URL
    private let session: URLSession
    private var task: URLSessionWebSocketTask?
    private var pingTask: Task<Void, Never>?
    private var receiveTask: Task<Void, Never>?
    private var onEvent: (@Sendable (SignalEvent) -> Void)?
    private var onStateChange: (@Sendable (Bool) -> Void)?

    public private(set) var isConnected = false

    public init(baseURL: URL, session: URLSession = .shared) {
        self.baseURL = baseURL
        self.session = session
    }

    public static func buildWebSocketURL(
        baseURL: URL,
        roomId: String,
        deviceId: String,
        ts: Int64,
        nonce: String,
        sig: String,
        listening: Bool
    ) throws -> URL {
        guard var components = URLComponents(url: baseURL, resolvingAgainstBaseURL: false) else {
            throw SignalApiError.invalidURL
        }
        components.scheme = (components.scheme == "https") ? "wss" : "ws"
        components.path = "/v1/rooms/\(roomId)/ws"
        components.queryItems = [
            URLQueryItem(name: "device", value: deviceId),
            URLQueryItem(name: "ts", value: String(ts)),
            URLQueryItem(name: "nonce", value: nonce),
            URLQueryItem(name: "sig", value: sig),
            URLQueryItem(name: "listening", value: listening ? "1" : "0"),
        ]
        guard let wsURL = components.url else {
            throw SignalApiError.invalidURL
        }
        return wsURL
    }

    public func connect(
        roomId: String,
        deviceId: String,
        key: DeviceKey,
        listening: Bool,
        onEvent: @escaping @Sendable (SignalEvent) -> Void,
        onStateChange: @escaping @Sendable (Bool) -> Void
    ) throws {
        disconnect()
        self.onEvent = onEvent
        self.onStateChange = onStateChange

        let nowMs = Int64(Date().timeIntervalSince1970 * 1_000)
        let nonce = Base64Url.encode(DeviceCrypto.randomBytes(16))
        let msg = Pairing.wsString(roomId: roomId, deviceId: deviceId, ts: nowMs, nonce: nonce, listening: listening)
        let sig = try key.sign(msg)

        let wsURL = try Self.buildWebSocketURL(
            baseURL: baseURL,
            roomId: roomId,
            deviceId: deviceId,
            ts: nowMs,
            nonce: nonce,
            sig: sig,
            listening: listening
        )

        let wsTask = session.webSocketTask(with: wsURL)
        self.task = wsTask
        wsTask.resume()
        isConnected = true
        onStateChange(true)

        pingTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(15))
                guard !Task.isCancelled, let self else { break }
                await self.sendPing()
            }
        }
        receiveTask = Task { [weak self] in
            await self?.receiveLoop(task: wsTask)
        }
    }

    public func sendSealed(type: String, to peerId: String, box: String) async throws {
        guard let task else { return }
        let envelope: [String: String] = ["t": type, "to": peerId, "box": box]
        let data = try JSONSerialization.data(withJSONObject: envelope)
        guard let text = String(data: data, encoding: .utf8) else { return }
        try await task.send(.string(text))
    }

    public func sendCheck() async {
        guard let task else { return }
        try? await task.send(.string(#"{"t":"check"}"#))
    }

    public func sendLeave() async {
        guard let task else { return }
        try? await task.send(.string(#"{"t":"leave"}"#))
    }

    public func disconnect() {
        pingTask?.cancel()
        pingTask = nil
        receiveTask?.cancel()
        receiveTask = nil
        task?.cancel(with: .normalClosure, reason: nil)
        task = nil
        if isConnected {
            isConnected = false
            onStateChange?(false)
        }
    }

    private func sendPing() async {
        guard let task else { return }
        try? await task.send(.string("ping"))
    }

    private func receiveLoop(task: URLSessionWebSocketTask) async {
        while !Task.isCancelled {
            do {
                let message = try await task.receive()
                let text: String
                switch message {
                case .string(let s): text = s
                case .data(let d): text = String(data: d, encoding: .utf8) ?? ""
                @unknown default: continue
                }
                if text == "pong" { continue }
                if let data = text.data(using: .utf8),
                   let env = try? JSONDecoder().decode(RelayEnvelope.self, from: data) {
                    let event = SignalEvent(type: env.t, from: env.from, to: env.to, box: env.box, rawText: text)
                    onEvent?(event)
                }
            } catch {
                break
            }
        }
        isConnected = false
        onStateChange?(false)
    }
}
