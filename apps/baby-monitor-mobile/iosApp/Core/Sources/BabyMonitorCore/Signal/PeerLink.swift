import Foundation

/// End-to-end sealed peer messaging state machine matching Android `PeerLink.kt` 1:1.
///
/// Freshness: for each peer this phone picks a random 16-byte receive nonce (`myRx`) whenever it
/// opens that peer's channel and sends it in a `hello`. Every non-`hello` message to that peer is
/// bound to `peerRx`, and within a channel each sender's messages carry a strictly increasing
/// counter within a random per-link `epoch`. Only a `hello` that acknowledges this phone's current
/// `myRx` opens the channel.
public final class PeerLink: @unchecked Sendable {
    public static let noRx = Data(count: Box.rxBytes)
    private static let helloType = "hello"

    public struct SealedFrame: Equatable, Sendable {
        public let type: String
        public let to: String
        public let box: String

        public init(type: String, to: String, box: String) {
            self.type = type
            self.to = to
            self.box = box
        }
    }

    public enum ReceiveResult: Sendable {
        case message(type: String, plaintext: Data)
        case hello(reply: SealedFrame?, didOpenChannel: Bool)
        case rejected(from: String)
        case dropped
    }

    private final class PeerState {
        let send: BoxKeys
        let receive: BoxKeys
        let myRx: Data
        var peerRx: Data?
        var ackedRx: Data?
        var peerEpoch: Data?
        var peerCounter: Int64 = -1
        var seenEpochs: Set<Data> = []

        init(send: BoxKeys, receive: BoxKeys) {
            self.send = send
            self.receive = receive
            self.myRx = DeviceCrypto.randomBytes(Box.rxBytes)
        }
    }

    private let sendDirection: Direction
    private let receiveDirection: Direction
    private let pairKeyProvider: @Sendable (String) -> Data?
    private let lock = NSLock()
    private var peers: [String: PeerState] = [:]
    private let epoch: Data
    private var counter: UInt32 = 0

    public init(
        role: DeviceRole,
        pairKey: @escaping @Sendable (String) -> Data?
    ) {
        self.sendDirection = (role == .baby) ? .babyToParent : .parentToBaby
        self.receiveDirection = (role == .baby) ? .parentToBaby : .babyToParent
        self.pairKeyProvider = pairKey
        self.epoch = DeviceCrypto.randomBytes(Box.epochBytes)
    }

    public func isReady(peerId: String) -> Bool {
        lock.withLock { peers[peerId]?.peerRx != nil }
    }

    public var readyPeers: [String] {
        lock.withLock { peers.filter { $0.value.peerRx != nil }.map(\.key) }
    }

    /// Creates or resets a peer channel with a fresh `myRx` and returns a sealed `hello` (`rx = myRx, ack = nil`).
    public func startPeer(id peerId: String) -> SealedFrame? {
        lock.withLock {
            peers.removeValue(forKey: peerId)
            guard let peer = ensurePeerLocked(peerId) else { return nil }
            return makeHelloLocked(to: peerId, peer: peer, ack: nil)
        }
    }

    /// Seals a non-`hello` payload for `peerId` using its acknowledged `peerRx`. Returns `nil` if the channel is not open.
    public func seal(type: String, to peerId: String, plaintext: Data) -> SealedFrame? {
        lock.withLock {
            guard let peer = peers[peerId], let rx = peer.peerRx else { return nil }
            return sealLocked(type: type, to: peerId, peer: peer, rx: rx, plaintext: plaintext)
        }
    }

    /// Convenience wrapper sealing a typed `PeerMessage`.
    public func seal(_ message: PeerMessage, to peerId: String) -> SealedFrame? {
        guard let data = try? message.encode() else { return nil }
        return seal(type: message.typeName, to: peerId, plaintext: data)
    }

    /// Opens and authenticates an incoming relayed envelope, enforcing `rx`, replay protection, and the 3-step `hello`/`ack` handshake.
    public func receive(type: String, from peerId: String, box: String) -> ReceiveResult {
        lock.withLock {
            guard let parsed = Box.parse(box),
                  let peer = ensurePeerLocked(peerId) else {
                return .dropped
            }
            let isHello = (type == Self.helloType)
            let expectedRx = isHello ? Self.noRx : peer.myRx
            guard Base64Url.constantTimeEquals(parsed.rx, expectedRx) else {
                return .dropped
            }
            guard let plaintext = Box.open(keys: peer.receive, type: type, parsed: parsed) else {
                return .rejected(from: peerId)
            }
            guard let obj = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
                  let embeddedType = obj["t"] as? String,
                  embeddedType == type else {
                return .dropped
            }
            if isHello {
                guard let hello = try? JSONDecoder().decode(HelloMsg.self, from: plaintext) else {
                    return .dropped
                }
                return handleHelloLocked(from: peerId, peer: peer, parsed: parsed, hello: hello)
            }
            guard peer.peerRx != nil, inOrderLocked(peer: peer, parsed: parsed) else {
                return .dropped
            }
            return .message(type: type, plaintext: plaintext)
        }
    }

    public func forget(peerId: String) {
        lock.withLock {
            _ = peers.removeValue(forKey: peerId)
        }
    }

    /// Clears all open peer channels while preserving `epoch` and monotonic `counter` so nonces never repeat.
    public func reset() {
        lock.withLock {
            peers.removeAll()
        }
    }

    private func ensurePeerLocked(_ peerId: String) -> PeerState? {
        if let existing = peers[peerId] {
            return existing
        }
        guard let key = pairKeyProvider(peerId) else { return nil }
        let state = PeerState(
            send: BoxKeys.derive(pairKey: key, direction: sendDirection),
            receive: BoxKeys.derive(pairKey: key, direction: receiveDirection)
        )
        peers[peerId] = state
        return state
    }

    private func makeHelloLocked(to peerId: String, peer: PeerState, ack: Data?) -> SealedFrame? {
        peer.ackedRx = ack
        let msg = HelloMsg(
            rx: Base64Url.encode(peer.myRx),
            ack: ack.map { Base64Url.encode($0) }
        )
        guard let plaintext = try? JSONEncoder().encode(msg) else { return nil }
        return sealLocked(type: Self.helloType, to: peerId, peer: peer, rx: Self.noRx, plaintext: plaintext)
    }

    private func sealLocked(type: String, to peerId: String, peer: PeerState, rx: Data, plaintext: Data) -> SealedFrame? {
        guard counter < UInt32.max else { return nil }
        counter &+= 1
        let sealed = Box.seal(
            keys: peer.send,
            type: type,
            rx: rx,
            epoch: epoch,
            counter: counter,
            plaintext: plaintext
        )
        return SealedFrame(type: type, to: peerId, box: sealed)
    }

    private func handleHelloLocked(from peerId: String, peer: PeerState, parsed: Box.Parsed, hello: HelloMsg) -> ReceiveResult {
        guard let rx = Base64Url.decode(hello.rx), rx.count == Box.rxBytes else {
            return .dropped
        }
        let current: Bool
        if let ackStr = hello.ack, let ackData = Base64Url.decode(ackStr) {
            current = Base64Url.constantTimeEquals(ackData, peer.myRx)
        } else {
            current = false
        }
        if current && !inOrderLocked(peer: peer, parsed: parsed) {
            return .dropped
        }
        let didOpen = current && (peer.peerRx != rx)
        if current {
            peer.peerRx = rx
        }
        var reply: SealedFrame?
        if !current || peer.ackedRx != rx {
            reply = makeHelloLocked(to: peerId, peer: peer, ack: rx)
        }
        return .hello(reply: reply, didOpenChannel: didOpen)
    }

    private func inOrderLocked(peer: PeerState, parsed: Box.Parsed) -> Bool {
        if let currentEpoch = peer.peerEpoch, currentEpoch == parsed.epoch {
            if Int64(parsed.counter) <= peer.peerCounter {
                return false
            }
        } else {
            if peer.seenEpochs.contains(parsed.epoch) {
                return false
            }
            peer.seenEpochs.insert(parsed.epoch)
            peer.peerEpoch = parsed.epoch
        }
        peer.peerCounter = Int64(parsed.counter)
        return true
    }
}
