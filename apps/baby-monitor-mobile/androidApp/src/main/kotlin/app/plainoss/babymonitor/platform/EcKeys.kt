package app.plainoss.babymonitor.platform

import java.math.BigInteger
import java.security.interfaces.ECPublicKey

/** Encodings the signalling protocol uses for P-256 keys (the server verifies with WebCrypto). */
object EcKeys {
    const val COORDINATE_BYTES = 32
    const val UNCOMPRESSED_POINT_BYTES = 1 + 2 * COORDINATE_BYTES

    // DER header of a P-256 SubjectPublicKeyInfo (id-ecPublicKey, prime256v1, BIT STRING of 66 bytes).
    private val P256_SPKI_HEADER = byteArrayOf(
        0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01,
        0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00,
    )

    /** The raw uncompressed point (0x04‖X‖Y, 65 bytes) from an X.509 SubjectPublicKeyInfo of a P-256 key. */
    fun uncompressedPointFromSpki(spki: ByteArray): ByteArray {
        require(spki.size == P256_SPKI_HEADER.size + UNCOMPRESSED_POINT_BYTES) { "not a P-256 public key (${spki.size} bytes)" }
        require(spki.copyOfRange(0, P256_SPKI_HEADER.size).contentEquals(P256_SPKI_HEADER)) { "not a P-256 public key" }
        val point = spki.copyOfRange(P256_SPKI_HEADER.size, spki.size)
        require(point[0].toInt() == 0x04) { "compressed points are not supported" }
        return point
    }

    /** The uncompressed point of [key], built from its affine coordinates. */
    fun uncompressedPoint(key: ECPublicKey): ByteArray =
        byteArrayOf(0x04) + fixed(key.w.affineX) + fixed(key.w.affineY)

    /** An unsigned big-endian integer left-padded to 32 bytes. */
    fun fixed(v: BigInteger): ByteArray {
        val raw = v.toByteArray().dropWhile { it.toInt() == 0 }.toByteArray()
        require(raw.size <= COORDINATE_BYTES) { "coordinate too large" }
        return ByteArray(COORDINATE_BYTES - raw.size) + raw
    }
}
