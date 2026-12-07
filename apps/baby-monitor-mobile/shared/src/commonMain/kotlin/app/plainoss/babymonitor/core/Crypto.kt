package app.plainoss.babymonitor.core

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Platform hashing and randomness. Signing keys live in the app (Android Keystore). */
expect object Crypto {
    fun sha256(data: ByteArray): ByteArray
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
    fun randomBytes(size: Int): ByteArray
}

/** HKDF-SHA256 (RFC 5869). */
fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
    require(length in 1..255 * 32)
    val prk = Crypto.hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
    val out = ByteArray(length)
    var previous = ByteArray(0)
    var offset = 0
    var counter = 1
    while (offset < length) {
        previous = Crypto.hmacSha256(prk, previous + info + byteArrayOf(counter.toByte()))
        val n = minOf(previous.size, length - offset)
        previous.copyInto(out, offset, 0, n)
        offset += n
        counter++
    }
    return out
}

/** Constant-time comparison for tags and tokens. */
fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
    return diff == 0
}

@OptIn(ExperimentalEncodingApi::class)
private val urlSafe = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

/** base64url without padding, as used throughout the protocol. */
@OptIn(ExperimentalEncodingApi::class)
fun ByteArray.b64u(): String = urlSafe.encode(this).trimEnd('=')

/** Decodes base64url with or without padding; null when malformed. */
@OptIn(ExperimentalEncodingApi::class)
fun String.fromB64u(): ByteArray? = try {
    urlSafe.decode(this)
} catch (_: IllegalArgumentException) {
    null
}

fun randomId(bytes: Int = 16): String = Crypto.randomBytes(bytes).b64u()
