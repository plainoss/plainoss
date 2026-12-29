package app.plainoss.babymonitor.pairing

import app.plainoss.babymonitor.core.ChaCha20
import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.constantTimeEquals
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.core.hkdfSha256

/** Which way a message goes; each direction of a pairing has its own keys, so the two phones never share a nonce. */
enum class Direction(val label: String) { BABY_TO_PARENT("b2p"), PARENT_TO_BABY("p2b") }

/** Encryption and MAC keys for one direction of one pairing, derived from its pair key. */
class BoxKeys(val enc: ByteArray, val mac: ByteArray) {
    companion object {
        fun derive(pairKey: ByteArray, direction: Direction): BoxKeys {
            val k = hkdfSha256(pairKey, ByteArray(0), "bm-msg-v1|${direction.label}".encodeToByteArray(), 64)
            return BoxKeys(k.copyOfRange(0, 32), k.copyOfRange(32, 64))
        }
    }
}

/**
 * A relayed message's sealed body (`box`): encrypted with ChaCha20 and authenticated with HMAC-SHA256
 * (encrypt-then-MAC) under the pair key, so the signalling server can neither read nor forge it.
 *
 * Layout: `version (1) ‖ rx (16) ‖ epoch (8) ‖ counter (4) ‖ ciphertext ‖ tag (16)`. `rx` is the receiver's
 * current connection nonce (zeros in a `hello`), which makes a message recorded earlier worthless after the receiver
 * reconnects; `epoch ‖ counter` is the ChaCha20 nonce and orders the sender's messages. The tag covers the message
 * type the server sees, the header and the ciphertext.
 */
object Box {
    const val VERSION: Byte = 1
    const val RX_BYTES = 16
    const val EPOCH_BYTES = 8
    const val TAG_BYTES = 16
    const val MAX_COUNTER = 0xffff_ffffL
    private const val HEADER = 1 + RX_BYTES + EPOCH_BYTES + 4
    private val LABEL = "bm-box-v1".encodeToByteArray()

    /** A box's header and contents, before they are checked. */
    class Parsed(val rx: ByteArray, val epoch: ByteArray, val counter: Long, internal val header: ByteArray, internal val ct: ByteArray, internal val tag: ByteArray)

    fun seal(keys: BoxKeys, t: String, rx: ByteArray, epoch: ByteArray, counter: Long, plaintext: ByteArray): String {
        require(rx.size == RX_BYTES && epoch.size == EPOCH_BYTES && counter in 0..MAX_COUNTER)
        val ctr = byteArrayOf((counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte())
        val header = byteArrayOf(VERSION) + rx + epoch + ctr
        val ct = ChaCha20.xor(keys.enc, epoch + ctr, plaintext)
        return (header + ct + tag(keys, t, header, ct)).b64u()
    }

    fun parse(box: String): Parsed? {
        val b = box.fromB64u() ?: return null
        if (b.size < HEADER + TAG_BYTES || b[0] != VERSION) return null
        val header = b.copyOfRange(0, HEADER)
        val counter = header.copyOfRange(HEADER - 4, HEADER).fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xff) }
        return Parsed(
            rx = b.copyOfRange(1, 1 + RX_BYTES),
            epoch = b.copyOfRange(1 + RX_BYTES, 1 + RX_BYTES + EPOCH_BYTES),
            counter = counter,
            header = header,
            ct = b.copyOfRange(HEADER, b.size - TAG_BYTES),
            tag = b.copyOfRange(b.size - TAG_BYTES, b.size),
        )
    }

    /** The plaintext, or null when the tag doesn't match (not sealed with these keys, or changed on the way). */
    fun open(keys: BoxKeys, t: String, parsed: Parsed): ByteArray? {
        if (!constantTimeEquals(tag(keys, t, parsed.header, parsed.ct), parsed.tag)) return null
        return ChaCha20.xor(keys.enc, parsed.epoch + parsed.header.copyOfRange(HEADER - 4, HEADER), parsed.ct)
    }

    private fun tag(keys: BoxKeys, t: String, header: ByteArray, ct: ByteArray): ByteArray {
        val type = t.encodeToByteArray()
        require(type.size < 256)
        return Crypto.hmacSha256(keys.mac, LABEL + byteArrayOf(type.size.toByte()) + type + header + ct).copyOf(TAG_BYTES)
    }
}
