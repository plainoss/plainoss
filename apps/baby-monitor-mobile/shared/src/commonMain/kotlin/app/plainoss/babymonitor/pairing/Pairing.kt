package app.plainoss.babymonitor.pairing

import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.constantTimeEquals
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.core.hkdfSha256

/**
 * A one-off pairing secret for the room: shown as a QR code (it never leaves the two phones), or registered with the
 * server behind a 6-digit code when the user asks for one (then the server briefly knows it too).
 */
data class PairingInvite(val roomId: String, val secret: ByteArray) {
    init {
        require(roomId.fromB64u()?.size == ROOM_ID_BYTES) { "roomId must be 16 bytes" }
        require(secret.size == SECRET_BYTES) { "secret must be 32 bytes" }
    }

    /** `bm1:<roomId>.<secret>` */
    fun payload(): String = "$PREFIX$roomId.${secret.b64u()}"

    /** The payload as a link, so a generic camera app can open the app too. */
    fun link(): String = "$LINK_BASE#${payload()}"

    val claimToken: String get() = Pairing.claimToken(secret)

    override fun equals(other: Any?) = other is PairingInvite && roomId == other.roomId && secret.contentEquals(other.secret)
    override fun hashCode() = roomId.hashCode() * 31 + secret.contentHashCode()

    companion object {
        const val PREFIX = "bm1:"
        const val LINK_BASE = "https://babymonitor.plainoss.app/p"
        const val ROOM_ID_BYTES = 16
        const val SECRET_BYTES = 32

        fun create(roomId: String): PairingInvite = PairingInvite(roomId, Crypto.randomBytes(SECRET_BYTES))

        /** Parses a scanned QR code or link. Returns null for anything else, so random codes are ignored. */
        fun parse(text: String): PairingInvite? {
            val trimmed = text.trim()
            val payload = when {
                trimmed.startsWith(PREFIX) -> trimmed
                trimmed.contains("#$PREFIX") -> trimmed.substringAfter('#')
                else -> return null
            }
            val body = payload.removePrefix(PREFIX)
            val parts = body.split('.')
            if (parts.size != 2) return null
            val room = parts[0].fromB64u() ?: return null
            val secret = parts[1].fromB64u() ?: return null
            if (room.size != ROOM_ID_BYTES || secret.size != SECRET_BYTES) return null
            return PairingInvite(room.b64u(), secret)
        }
    }
}

/** How a parent phone was paired: QR codes never pass the server; a 6-digit code does (see [PairingInvite]). */
enum class PairingVia { QR, CODE }

object Pairing {
    private const val CLAIM_LABEL = "bm-claim-v1"
    private const val PAIR_INFO = "bm-pair-v1"
    private const val PROOF_LABEL = "bm-join-proof-v1"
    private const val CHECK_LABEL = "bm-check-v1"
    const val CODE_LENGTH = 6

    fun claimToken(secret: ByteArray): String = Crypto.sha256(CLAIM_LABEL.encodeToByteArray() + secret).b64u()

    /** The key only the two paired phones know (and the server too, for a code). Seals every relayed message. */
    fun pairKey(roomId: String, secret: ByteArray): ByteArray =
        hkdfSha256(secret, roomId.fromB64u() ?: error("bad roomId"), PAIR_INFO.encodeToByteArray(), 32)

    /**
     * Sent with a join: shows the baby phone that the joining phone holds the invite's pair key and binds it to that
     * phone's id and public key, so the baby phone knows which invite it used and the server can't swap the device.
     */
    fun joinProof(pairKey: ByteArray, roomId: String, deviceId: String, pub: String): String =
        Crypto.hmacSha256(pairKey, "$PROOF_LABEL|$roomId|$deviceId|$pub".encodeToByteArray()).b64u()

    fun verifyJoinProof(pairKey: ByteArray, roomId: String, deviceId: String, pub: String, proof: String): Boolean {
        val given = proof.fromB64u() ?: return false
        return constantTimeEquals(given, joinProof(pairKey, roomId, deviceId, pub).fromB64u()!!)
    }

    /**
     * Four digits both phones show while one waits for the other's Allow, made from the join proof: the person
     * allowing sees that the phone asking is the one in their hand, not another that got hold of the code.
     */
    fun checkNumber(proof: String): String {
        val h = Crypto.sha256("$CHECK_LABEL|$proof".encodeToByteArray())
        val n = ((h[0].toInt() and 0xff) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        return (n.toUInt() % 10_000u).toString().padStart(4, '0')
    }

    /** Normalises what the user typed: digits only, at most six. */
    fun normaliseCode(input: String): String = input.filter(Char::isDigit).take(CODE_LENGTH)

    fun formatCode(code: String): String = if (code.length == CODE_LENGTH) "${code.take(3)} ${code.drop(3)}" else code

    // Signed strings. Each starts with a label so a signature for one purpose can't be replayed for another, and
    // carries a one-off nonce the server remembers for 10 minutes.
    fun createString(roomId: String, deviceId: String, ts: Long, nonce: String, claimToken: String) =
        "bm-create-v1|$roomId|$deviceId|$ts|$nonce|$claimToken"
    fun codeString(roomId: String, deviceId: String, ts: Long, nonce: String, secret: String) =
        "bm-code-v1|$roomId|$deviceId|$ts|$nonce|$secret"
    fun joinString(roomId: String, deviceId: String, ts: Long, nonce: String, claimToken: String, proof: String) =
        "bm-join-v1|$roomId|$deviceId|$ts|$nonce|$claimToken|$proof"
    fun approveString(roomId: String, deviceId: String, ts: Long, nonce: String, targetId: String, targetPub: String) =
        "bm-approve-v1|$roomId|$deviceId|$ts|$nonce|$targetId|$targetPub"
    fun deleteString(roomId: String, signerId: String, ts: Long, nonce: String, targetId: String) =
        "bm-delete-v1|$roomId|$signerId|$ts|$nonce|$targetId"
    fun devicesString(roomId: String, deviceId: String, ts: Long, nonce: String) = "bm-devices-v1|$roomId|$deviceId|$ts|$nonce"
    fun pushRegisterString(roomId: String, deviceId: String, ts: Long, nonce: String, token: String, sandbox: Boolean, armed: Boolean) =
        "bm-push-v1|$roomId|$deviceId|$ts|$nonce|$token|${if (sandbox) 1 else 0}|${if (armed) 1 else 0}"
    fun pushDeleteString(roomId: String, deviceId: String, ts: Long, nonce: String) =
        "bm-push-delete-v1|$roomId|$deviceId|$ts|$nonce"
    fun wsString(roomId: String, deviceId: String, ts: Long, nonce: String, listening: Boolean) =
        "bm-ws-v2|$roomId|$deviceId|$ts|$nonce|${if (listening) 1 else 0}"
}

/** Device signing key. On Android this lives in the Keystore and signs ECDSA P-256 in IEEE P1363 form. */
interface DeviceKey {
    /** Uncompressed point, 65 bytes, base64url. */
    val publicKey: String
    fun sign(message: String): String
}

/**
 * Converts a DER ECDSA signature (what Java/Android produce) to IEEE P1363 r‖s (what WebCrypto verifies).
 */
fun derToP1363(der: ByteArray, size: Int = 32): ByteArray {
    var i = 0
    require(der[i++].toInt() == 0x30) { "not a DER sequence" }
    var len = der[i++].toInt() and 0xff
    if (len and 0x80 != 0) i += len and 0x7f
    fun readInt(): ByteArray {
        require(der[i++].toInt() == 0x02) { "not a DER integer" }
        len = der[i++].toInt() and 0xff
        val v = der.copyOfRange(i, i + len)
        i += len
        val stripped = v.dropWhile { it.toInt() == 0 }.toByteArray()
        require(stripped.size <= size) { "integer too large" }
        return ByteArray(size - stripped.size) + stripped
    }
    return readInt() + readInt()
}
