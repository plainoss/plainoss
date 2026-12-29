import Foundation

public enum Direction: String, Sendable {
    case babyToParent = "b2p"
    case parentToBaby = "p2b"
}

public struct BoxKeys: Sendable {
    public let enc: Data
    public let mac: Data

    public init(enc: Data, mac: Data) {
        self.enc = enc
        self.mac = mac
    }

    public static func derive(pairKey: Data, direction: Direction) -> BoxKeys {
        let info = Data("bm-msg-v1|\(direction.rawValue)".utf8)
        let derived = DeviceCrypto.hkdfSha256(ikm: pairKey, salt: Data(), info: info, length: 64)
        return BoxKeys(enc: derived.prefix(32), mac: derived.suffix(32))
    }
}

/// Encrypted & authenticated relay envelope (`version(1) || rx(16) || epoch(8) || counter(4) || ct || tag(16)`).
public enum Box {
    public static let version: UInt8 = 1
    public static let rxBytes = 16
    public static let epochBytes = 8
    public static let tagBytes = 16
    public static let headerBytes = 1 + rxBytes + epochBytes + 4
    private static let label = Data("bm-box-v1".utf8)

    public struct Parsed: Sendable {
        public let rx: Data
        public let epoch: Data
        public let counter: UInt32
        let header: Data
        let ciphertext: Data
        let tag: Data
    }

    public static func seal(
        keys: BoxKeys,
        type: String,
        rx: Data,
        epoch: Data,
        counter: UInt32,
        plaintext: Data
    ) -> String {
        precondition(rx.count == rxBytes, "rx must be 16 bytes")
        precondition(epoch.count == epochBytes, "epoch must be 8 bytes")
        var ctr = Data(count: 4)
        ctr[0] = UInt8(truncatingIfNeeded: counter >> 24)
        ctr[1] = UInt8(truncatingIfNeeded: counter >> 16)
        ctr[2] = UInt8(truncatingIfNeeded: counter >> 8)
        ctr[3] = UInt8(truncatingIfNeeded: counter)

        var header = Data([version])
        header.append(rx)
        header.append(epoch)
        header.append(ctr)

        let ct = ChaCha20.xor(key: keys.enc, nonce: epoch + ctr, data: plaintext, counter: 1)
        let macTag = computeTag(keys: keys, type: type, header: header, ciphertext: ct)
        return Base64Url.encode(header + ct + macTag)
    }

    public static func parse(_ box: String) -> Parsed? {
        guard let raw = Base64Url.decode(box),
              raw.count >= headerBytes + tagBytes,
              raw[raw.startIndex] == version else {
            return nil
        }
        let b = [UInt8](raw)
        let header = Data(b[0..<headerBytes])
        let rx = Data(b[1..<(1 + rxBytes)])
        let epoch = Data(b[(1 + rxBytes)..<(1 + rxBytes + epochBytes)])
        let cOff = headerBytes - 4
        let counter = (UInt32(b[cOff]) << 24)
            | (UInt32(b[cOff + 1]) << 16)
            | (UInt32(b[cOff + 2]) << 8)
            | UInt32(b[cOff + 3])
        let ct = Data(b[headerBytes..<(b.count - tagBytes)])
        let tag = Data(b[(b.count - tagBytes)..<b.count])
        return Parsed(rx: rx, epoch: epoch, counter: counter, header: header, ciphertext: ct, tag: tag)
    }

    public static func open(keys: BoxKeys, type: String, parsed: Parsed) -> Data? {
        let expected = computeTag(keys: keys, type: type, header: parsed.header, ciphertext: parsed.ciphertext)
        guard Base64Url.constantTimeEquals(expected, parsed.tag) else {
            return nil
        }
        let ctr = parsed.header.suffix(4)
        return ChaCha20.xor(key: keys.enc, nonce: parsed.epoch + ctr, data: parsed.ciphertext, counter: 1)
    }

    private static func computeTag(keys: BoxKeys, type: String, header: Data, ciphertext: Data) -> Data {
        let typeData = Data(type.utf8)
        precondition(typeData.count < 256, "message type too long")
        var input = Data()
        input.append(label)
        input.append(UInt8(typeData.count))
        input.append(typeData)
        input.append(header)
        input.append(ciphertext)
        return DeviceCrypto.hmacSha256(key: keys.mac, data: input).prefix(tagBytes)
    }
}
