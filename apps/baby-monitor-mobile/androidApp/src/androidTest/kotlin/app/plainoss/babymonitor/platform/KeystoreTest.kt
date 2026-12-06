package app.plainoss.babymonitor.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.core.fromB64u
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class KeystoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keys = AndroidDeviceKeys(alias = "bm-test-device-key")

    @After
    fun cleanUp() = keys.delete()

    /** Verifies a P1363 signature against a raw uncompressed point, as the server (WebCrypto) does. */
    private fun verify(pointB64: String, message: String, sigB64: String, params: java.security.spec.ECParameterSpec): Boolean {
        val point = pointB64.fromB64u()!!
        val pub = KeyFactory.getInstance("EC").generatePublic(
            ECPublicKeySpec(ECPoint(BigInteger(1, point.copyOfRange(1, 33)), BigInteger(1, point.copyOfRange(33, 65))), params),
        )
        val sig = sigB64.fromB64u()!!
        return Signature.getInstance("SHA256withECDSA").run {
            initVerify(pub)
            update(message.encodeToByteArray())
            verify(p1363ToDer(sig))
        }
    }

    private fun p1363ToDer(sig: ByteArray): ByteArray {
        fun int(b: ByteArray): ByteArray {
            val v = BigInteger(1, b).toByteArray()
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val body = int(sig.copyOfRange(0, 32)) + int(sig.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    @Test
    fun signsAndVerifiesWithTheRawPublicKey() {
        val key = keys.getOrCreate()
        val point = key.publicKey.fromB64u()!!
        assertEquals(65, point.size)
        assertEquals(0x04, point[0].toInt())
        val params = (java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getCertificate("bm-test-device-key").publicKey as ECPublicKey).params
        repeat(20) { i ->
            val message = "bm-ws-v1|room|device|$i|nonce"
            val sig = key.sign(message)
            assertEquals(64, sig.fromB64u()!!.size)
            assertTrue(verify(key.publicKey, message, sig, params), "signature $i")
            assertFalse(verify(key.publicKey, "$message!", sig, params))
        }
    }

    @Test
    fun keyIsStableUntilDeleted() {
        val first = keys.getOrCreate().publicKey
        assertEquals(first, keys.getOrCreate().publicKey)
        keys.delete()
        assertNotEquals(first, keys.getOrCreate().publicKey)
    }

    @Test
    fun encryptedStoreRoundTrip() {
        val store = EncryptedStore(context, "bm-test-secure", alias = "bm-test-store-key")
        store.put("pairing", "{\"roomId\":\"abc\"}")
        assertEquals("{\"roomId\":\"abc\"}", store.get("pairing"))
        // Ciphertext on disk, bound to its key name.
        val raw = context.getSharedPreferences("bm-test-secure", 0).getString("pairing", null)!!
        assertFalse(raw.contains("roomId"))
        context.getSharedPreferences("bm-test-secure", 0).edit().putString("other", raw).commit()
        assertNull(store.get("other"))
        store.remove("pairing")
        assertNull(store.get("pairing"))
    }
}
