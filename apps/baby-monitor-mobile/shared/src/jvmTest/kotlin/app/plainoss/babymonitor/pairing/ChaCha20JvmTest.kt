package app.plainoss.babymonitor.pairing

import app.plainoss.babymonitor.core.ChaCha20
import javax.crypto.Cipher
import javax.crypto.spec.ChaCha20ParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

/** The common-code ChaCha20 against the JDK's, for many lengths (block boundaries included). */
class ChaCha20JvmTest {
    @Test
    fun matchesTheJdk() {
        val r = Random(42)
        for (len in listOf(0, 1, 63, 64, 65, 127, 128, 129, 1000, 4097)) {
            val key = r.nextBytes(32)
            val nonce = r.nextBytes(12)
            val data = r.nextBytes(len)
            val jdk = Cipher.getInstance("ChaCha20").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), ChaCha20ParameterSpec(nonce, 1))
            }.doFinal(data)
            assertContentEquals(jdk, ChaCha20.xor(key, nonce, data, counter = 1), "length $len")
        }
    }
}
