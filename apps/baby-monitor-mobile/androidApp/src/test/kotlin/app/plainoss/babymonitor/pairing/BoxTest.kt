package app.plainoss.babymonitor.pairing

import app.plainoss.babymonitor.core.ChaCha20
import app.plainoss.babymonitor.core.Crypto
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.core.fromB64u
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BoxTest {
    private val pairKey = Crypto.randomBytes(32)
    private val keys = BoxKeys.derive(pairKey, Direction.PARENT_TO_BABY)
    private val rx = Crypto.randomBytes(Box.RX_BYTES)
    private val epoch = Crypto.randomBytes(Box.EPOCH_BYTES)

    @Test
    fun chacha20MatchesRfc8439() {
        // RFC 8439 §2.4.2.
        val key = ByteArray(32) { it.toByte() }
        val nonce = hex("000000000000004a00000000")
        val plain = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it."
        val ct = ChaCha20.xor(key, nonce, plain.encodeToByteArray(), counter = 1)
        assertEquals(
            "6e2e359a2568f98041ba0728dd0d6981e97e7aec1d4360c20a27afccfd9fae0bf91b65c5524733ab8f593dabcd62b3571639d624e65152ab8f530c359f0861d807ca0dbf500d6a6156a38e088a22b65e52bc514d16ccf806818ce91ab77937365af90bbf74a35be6b40b8eedf2785e42874d",
            ct.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') },
        )
        assertEquals(plain, ChaCha20.xor(key, nonce, ct, counter = 1).decodeToString())
    }

    @Test
    fun sealsAndOpens() {
        val box = Box.seal(keys, "status", rx, epoch, 7, "hello nursery".encodeToByteArray())
        val parsed = assertNotNull(Box.parse(box))
        assertContentEquals(rx, parsed.rx)
        assertContentEquals(epoch, parsed.epoch)
        assertEquals(7, parsed.counter)
        assertEquals("hello nursery", Box.open(keys, "status", parsed)!!.decodeToString())
        assertFalse("nursery" in box, "the text doesn't show")
    }

    @Test
    fun refusesAnotherKeyTheOtherDirectionAnotherTypeAndAnyChange() {
        val box = Box.seal(keys, "cmd", rx, epoch, 1, "stop".encodeToByteArray())
        val parsed = Box.parse(box)!!
        assertNull(Box.open(BoxKeys.derive(Crypto.randomBytes(32), Direction.PARENT_TO_BABY), "cmd", parsed))
        assertNull(Box.open(BoxKeys.derive(pairKey, Direction.BABY_TO_PARENT), "cmd", parsed), "keys differ per direction")
        assertNull(Box.open(keys, "bye", parsed), "the server can't relabel it")
        val bytes = box.fromB64u()!!
        for (i in bytes.indices) {
            val changed = bytes.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            val p = Box.parse(changed.b64u()) ?: continue
            assertNull(Box.open(keys, "cmd", p), "byte $i changed")
        }
        assertNull(Box.parse("short"))
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
