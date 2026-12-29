package app.plainoss.tuner.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Weights of [StringNet] (19,715 float32 values), loaded from the shared canonical
 * `stringnet-weights.bin` resource so Android and iOS use the exact same binary weights.
 */
internal object StringNetWeights {
    private val SIZES = intArrayOf(1320, 24, 2880, 24, 1728, 1728, 72, 72, 72, 1, 2232, 24, 3136, 32, 3072, 3072, 96, 96, 32, 1, 1)

    /** Set by tests to try alternate weights. */
    var override: List<FloatArray>? = null

    /** One array per tensor, in canonical order. */
    val tensors: List<FloatArray> get() = override ?: built

    private val built: List<FloatArray> by lazy {
        val total = SIZES.sum()
        val bytes = checkNotNull(StringNetWeights::class.java.getResourceAsStream("/stringnet-weights.bin")) {
            "Missing /stringnet-weights.bin resource"
        }.use { it.readBytes() }
        require(bytes.size == total * 4) {
            "Expected ${total * 4} bytes in stringnet-weights.bin, got ${bytes.size}"
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val all = FloatArray(total) { buf.getFloat() }
        var at = 0
        SIZES.map { n -> all.copyOfRange(at, at + n).also { at += n } }
    }
}
