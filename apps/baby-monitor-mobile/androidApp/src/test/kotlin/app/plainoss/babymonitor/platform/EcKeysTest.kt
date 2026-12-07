package app.plainoss.babymonitor.platform

import app.plainoss.babymonitor.pairing.derToP1363
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EcKeysTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    @Test
    fun spkiGivesTheUncompressedPoint() {
        val point = EcKeys.uncompressedPointFromSpki(pair.public.encoded)
        assertEquals(65, point.size)
        assertEquals(0x04, point[0].toInt())
        assertContentEquals(EcKeys.uncompressedPoint(pair.public as ECPublicKey), point)
    }

    @Test
    fun rejectsOtherKeys() {
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        assertFailsWith<IllegalArgumentException> { EcKeys.uncompressedPointFromSpki(rsa.public.encoded) }
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        assertFailsWith<IllegalArgumentException> { EcKeys.uncompressedPointFromSpki(p384.public.encoded) }
    }

    @Test
    fun fixedPadsShortCoordinates() {
        assertContentEquals(ByteArray(31) + byteArrayOf(5), EcKeys.fixed(BigInteger.valueOf(5)))
        // A coordinate with the high bit set has a leading zero in two's complement; it must be dropped.
        val high = BigInteger(1, ByteArray(32) { 0xff.toByte() })
        assertContentEquals(ByteArray(32) { 0xff.toByte() }, EcKeys.fixed(high))
    }

    @Test
    fun derSignaturesConvertToVerifiableP1363() {
        // Enough signatures that some r or s values are shorter than 32 bytes or need a sign byte in DER.
        repeat(300) { i ->
            val message = "bm-ws-v1|room|device|$i|nonce".encodeToByteArray()
            val der = Signature.getInstance("SHA256withECDSA").run {
                initSign(pair.private)
                update(message)
                sign()
            }
            val p1363 = derToP1363(der)
            assertEquals(64, p1363.size)
            val ok = Signature.getInstance("SHA256withECDSAinP1363Format").run {
                initVerify(pair.public)
                update(message)
                verify(p1363)
            }
            assertTrue(ok, "signature $i")
        }
    }
}
