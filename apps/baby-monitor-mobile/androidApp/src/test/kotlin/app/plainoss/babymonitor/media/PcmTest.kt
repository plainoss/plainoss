package app.plainoss.babymonitor.media

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PcmTest {
    private fun le(vararg samples: Int): ByteArray =
        samples.flatMap { listOf((it and 0xff).toByte(), ((it shr 8) and 0xff).toByte()) }.toByteArray()

    @Test
    fun downmixAveragesChannels() {
        val bytes = le(1000, 3000, -2000, -4000, 32767, 32767)
        val out = ShortArray(3)
        assertEquals(3, downmixPcm16(bytes, bytes.size, 2, out))
        assertContentEquals(shortArrayOf(2000, -3000, 32767), out)
    }

    @Test
    fun downmixMonoIsACopy() {
        val bytes = le(1, -1, 12345, -32768)
        val out = ShortArray(4)
        assertEquals(4, downmixPcm16(bytes, bytes.size, 1, out))
        assertContentEquals(shortArrayOf(1, -1, 12345, -32768), out)
    }

    private fun sine(freq: Double, rate: Int, n: Int, amp: Double = 16000.0) =
        ShortArray(n) { (amp * sin(2 * PI * freq * it / rate)).toInt().toShort() }

    private fun resampleAll(r: Resampler, input: ShortArray, chunk: Int): ShortArray {
        val out = ArrayList<Short>()
        var i = 0
        while (i < input.size) {
            val n = minOf(chunk, input.size - i)
            r.process(input.copyOfRange(i, i + n), n) { buf, count -> for (k in 0 until count) out += buf[k] }
            i += n
        }
        return out.toShortArray()
    }

    private fun rms(x: ShortArray, from: Int = 0): Double {
        var s = 0.0
        for (i in from until x.size) s += x[i].toDouble() * x[i]
        return sqrt(s / (x.size - from))
    }

    /** Amplitude of [freq] in [x] (single-bin DFT). */
    private fun tone(x: ShortArray, freq: Double, rate: Int, from: Int): Double {
        var re = 0.0
        var im = 0.0
        for (i in from until x.size) {
            re += x[i] * kotlin.math.cos(2 * PI * freq * i / rate)
            im += x[i] * sin(2 * PI * freq * i / rate)
        }
        return 2 * sqrt(re * re + im * im) / (x.size - from)
    }

    @Test
    fun downsamples48kTo16kWithoutLosingTheBand() {
        val input = sine(1000.0, 48_000, 48_000)
        val out = resampleAll(Resampler(48_000, 16_000), input, 480)
        assertTrue(abs(out.size - 16_000) <= 2, "got ${out.size} samples")
        val amp = tone(out, 1000.0, 16_000, 200)
        assertTrue(abs(amp - 16000) < 400, "1 kHz amplitude $amp")
    }

    @Test
    fun removesWhatWouldAlias() {
        // 12 kHz can't exist at 16 kHz; without filtering it would fold to 4 kHz.
        val input = sine(12_000.0, 48_000, 48_000)
        val out = resampleAll(Resampler(48_000, 16_000), input, 480)
        val folded = tone(out, 4000.0, 16_000, 200)
        assertTrue(folded < 160, "aliased energy $folded (≥ 40 dB down expected)")
        assertTrue(rms(out, 200) < 160)
    }

    @Test
    fun handlesNonIntegerRatios() {
        val input = sine(440.0, 44_100, 44_100)
        val out = resampleAll(Resampler(44_100, 16_000), input, 441)
        assertTrue(abs(out.size - 16_000) <= 2, "got ${out.size} samples")
        val amp = tone(out, 440.0, 16_000, 200)
        assertTrue(abs(amp - 16000) < 400, "440 Hz amplitude $amp")
    }

    @Test
    fun chunkSizeDoesNotChangeTheResult() {
        val input = sine(700.0, 48_000, 9_600)
        val a = resampleAll(Resampler(48_000, 16_000), input, 480)
        val b = resampleAll(Resampler(48_000, 16_000), input, 77)
        val c = resampleAll(Resampler(48_000, 16_000), input, input.size)
        assertContentEquals(a, b)
        assertContentEquals(a, c)
    }

    @Test
    fun sameRatePassesThrough() {
        val input = sine(500.0, 16_000, 1600)
        assertContentEquals(input, resampleAll(Resampler(16_000, 16_000), input, 160))
    }

    @Test
    fun lowPassHasUnityDcGain() {
        assertEquals(1.0, Resampler.lowPass(0.15, 63).sum().toDouble(), 1e-5)
    }
}
