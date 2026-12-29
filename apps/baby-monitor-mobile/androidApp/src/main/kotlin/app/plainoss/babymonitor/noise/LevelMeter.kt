package app.plainoss.babymonitor.noise

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * The nursery's loudness for meters, the baby animation and the night chart: 16 kHz mono PCM in, one 0–1 level per
 * 20 ms frame out (−70 dBFS → 0, −10 dBFS → 1). It decides nothing; alerts are [AlertDetector]'s job.
 */
class LevelMeter {
    private var sum = 0.0
    private var fill = 0

    /** Feeds PCM; [onLevel] gets the level of each complete frame. */
    fun process(pcm: ShortArray, count: Int = pcm.size, onLevel: (Float) -> Unit) {
        for (i in 0 until count) {
            val x = pcm[i] / 32768.0
            sum += x * x
            if (++fill == FRAME_SIZE) {
                val rms = sqrt(sum / FRAME_SIZE)
                val db = if (rms < 1e-6) -120.0 else 20 * log10(rms)
                onLevel(((db + 70) / 60).toFloat().coerceIn(0f, 1f))
                sum = 0.0
                fill = 0
            }
        }
    }

    companion object {
        /** A level back in dBFS (within the meter's range). */
        fun dbOf(level: Float): Float = level * 60 - 70

        /** 20 ms at 16 kHz. */
        private const val FRAME_SIZE = 320
    }
}
