import Foundation

/// RFC 8439 ChaCha20 stream cipher matching Android `ChaCha20.kt` byte-for-byte.
public enum ChaCha20 {
    public static let keyBytes = 32
    public static let nonceBytes = 12

    public static func xor(
        key: Data,
        nonce: Data,
        data: Data,
        counter: UInt32 = 1
    ) -> Data {
        precondition(key.count == keyBytes, "key must be 32 bytes")
        precondition(nonce.count == nonceBytes, "nonce must be 12 bytes")

        let keyBytesArr = [UInt8](key)
        let nonceBytesArr = [UInt8](nonce)
        let inBytes = [UInt8](data)

        var state = [UInt32](repeating: 0, count: 16)
        state[0] = 0x6170_7865
        state[1] = 0x3320_646E
        state[2] = 0x7962_2D32
        state[3] = 0x6B20_6574
        for i in 0..<8 {
            state[4 + i] = le32(keyBytesArr, i * 4)
        }
        state[13] = le32(nonceBytesArr, 0)
        state[14] = le32(nonceBytesArr, 4)
        state[15] = le32(nonceBytesArr, 8)

        var out = [UInt8](repeating: 0, count: inBytes.count)
        var block = [UInt8](repeating: 0, count: 64)
        var offset = 0
        var ctr = counter

        while offset < inBytes.count {
            state[12] = ctr
            ctr &+= 1
            computeBlock(state: state, out: &block)
            let len = min(64, inBytes.count - offset)
            for i in 0..<len {
                out[offset + i] = inBytes[offset + i] ^ block[i]
            }
            offset += len
        }
        return Data(out)
    }

    private static func computeBlock(state: [UInt32], out: inout [UInt8]) {
        var x = state
        for _ in 0..<10 {
            quarter(&x, 0, 4, 8, 12); quarter(&x, 1, 5, 9, 13); quarter(&x, 2, 6, 10, 14); quarter(&x, 3, 7, 11, 15)
            quarter(&x, 0, 5, 10, 15); quarter(&x, 1, 6, 11, 12); quarter(&x, 2, 7, 8, 13); quarter(&x, 3, 4, 9, 14)
        }
        for i in 0..<16 {
            let v = x[i] &+ state[i]
            out[i * 4] = UInt8(truncatingIfNeeded: v)
            out[i * 4 + 1] = UInt8(truncatingIfNeeded: v >> 8)
            out[i * 4 + 2] = UInt8(truncatingIfNeeded: v >> 16)
            out[i * 4 + 3] = UInt8(truncatingIfNeeded: v >> 24)
        }
    }

    private static func quarter(_ x: inout [UInt32], _ a: Int, _ b: Int, _ c: Int, _ d: Int) {
        x[a] &+= x[b]; x[d] = rotl(x[d] ^ x[a], 16)
        x[c] &+= x[d]; x[b] = rotl(x[b] ^ x[c], 12)
        x[a] &+= x[b]; x[d] = rotl(x[d] ^ x[a], 8)
        x[c] &+= x[d]; x[b] = rotl(x[b] ^ x[c], 7)
    }

    private static func rotl(_ v: UInt32, _ n: UInt32) -> UInt32 {
        (v << n) | (v >> (32 - n))
    }

    private static func le32(_ b: [UInt8], _ i: Int) -> UInt32 {
        UInt32(b[i])
            | (UInt32(b[i + 1]) << 8)
            | (UInt32(b[i + 2]) << 16)
            | (UInt32(b[i + 3]) << 24)
    }
}
