package app.plainoss.babymonitor.core

/**
 * The ChaCha20 stream cipher (RFC 8439), in common code so both platforms seal messages the same way without a
 * platform AEAD. Messages are small (a status is a few hundred bytes), so speed doesn't matter.
 */
object ChaCha20 {
    const val KEY_BYTES = 32
    const val NONCE_BYTES = 12

    /** XORs [data] with the key stream for [key], [nonce] and the block counter starting at [counter]. */
    fun xor(key: ByteArray, nonce: ByteArray, data: ByteArray, counter: Int = 1): ByteArray {
        require(key.size == KEY_BYTES) { "key must be 32 bytes" }
        require(nonce.size == NONCE_BYTES) { "nonce must be 12 bytes" }
        val state = IntArray(16)
        state[0] = 0x61707865; state[1] = 0x3320646e; state[2] = 0x79622d32; state[3] = 0x6b206574
        for (i in 0 until 8) state[4 + i] = le32(key, i * 4)
        state[13] = le32(nonce, 0); state[14] = le32(nonce, 4); state[15] = le32(nonce, 8)
        val out = ByteArray(data.size)
        val block = ByteArray(64)
        var offset = 0
        var n = counter
        while (offset < data.size) {
            state[12] = n++
            block(state, block)
            val len = minOf(64, data.size - offset)
            for (i in 0 until len) out[offset + i] = (data[offset + i].toInt() xor block[i].toInt()).toByte()
            offset += len
        }
        return out
    }

    private fun block(state: IntArray, out: ByteArray) {
        val x = state.copyOf()
        repeat(10) {
            quarter(x, 0, 4, 8, 12); quarter(x, 1, 5, 9, 13); quarter(x, 2, 6, 10, 14); quarter(x, 3, 7, 11, 15)
            quarter(x, 0, 5, 10, 15); quarter(x, 1, 6, 11, 12); quarter(x, 2, 7, 8, 13); quarter(x, 3, 4, 9, 14)
        }
        for (i in 0 until 16) {
            val v = x[i] + state[i]
            out[i * 4] = v.toByte(); out[i * 4 + 1] = (v ushr 8).toByte()
            out[i * 4 + 2] = (v ushr 16).toByte(); out[i * 4 + 3] = (v ushr 24).toByte()
        }
    }

    private fun quarter(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = (x[d] xor x[a]).rotateLeft(16)
        x[c] += x[d]; x[b] = (x[b] xor x[c]).rotateLeft(12)
        x[a] += x[b]; x[d] = (x[d] xor x[a]).rotateLeft(8)
        x[c] += x[d]; x[b] = (x[b] xor x[c]).rotateLeft(7)
    }

    private fun le32(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or
            ((b[i + 2].toInt() and 0xff) shl 16) or ((b[i + 3].toInt() and 0xff) shl 24)
}
