@file:JvmName("CryptoPlatform")

package app.plainoss.babymonitor.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val random = SecureRandom()

actual object Crypto {
    actual fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    actual fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)
}
