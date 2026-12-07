@file:OptIn(ExperimentalForeignApi::class)

package app.plainoss.babymonitor.platform

import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.fromB64u
import app.plainoss.babymonitor.pairing.derToP1363
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.posix.memcpy

/** Helpers for the Swift device key: the protocol's encodings applied to Security framework output. */
object IosKeys {
    /** base64url without padding of [data]. */
    fun b64u(data: NSData): String = data.toByteArray().b64u()

    /** Decodes base64url (with or without padding); null when malformed. */
    fun fromB64u(text: String): NSData? = text.fromB64u()?.toNSData()

    /** A DER ECDSA P-256 signature (SecKeyCreateSignature) as IEEE P1363 r‖s, base64url. */
    fun p1363B64u(derSignature: NSData): String = derToP1363(derSignature.toByteArray()).b64u()
}

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, size.toULong()) }
    return out
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }
