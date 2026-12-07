package app.plainoss.babymonitor.noise

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Audio helpers for the acoustic-loop benchmark ([AcousticLoopBenchTest]): WAV reading, resampling, levels and a quiet room. */
object BenchAudio {
    const val RATE = 16_000

    /** Reads an uncompressed PCM WAV (8/16/24/32-bit integer or 32-bit float, any channel count) as mono floats. */
    fun readWav(file: File): Pair<FloatArray, Int> {
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        require(buf.remaining() >= 12 && buf.getInt(0) == 0x46464952 && buf.getInt(8) == 0x45564157) { "not a WAV: $file" }
        var pos = 12
        var format = 0; var channels = 0; var rate = 0; var bits = 0
        var dataOff = -1; var dataLen = 0
        while (pos + 8 <= buf.limit()) {
            val id = buf.getInt(pos)
            val len = buf.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                0x20746d66 -> { // "fmt "
                    format = buf.getShort(body).toInt() and 0xffff
                    channels = buf.getShort(body + 2).toInt()
                    rate = buf.getInt(body + 4)
                    bits = buf.getShort(body + 14).toInt()
                    if (format == 0xFFFE && len >= 26) format = buf.getShort(body + 24).toInt() and 0xffff
                }
                0x61746164 -> { // "data"
                    dataOff = body
                    dataLen = if (len < 0 || body + len > buf.limit()) buf.limit() - body else len
                }
            }
            if (dataOff >= 0 && format != 0) break
            pos = body + len + (len and 1)
            if (len < 0) break
        }
        require(dataOff >= 0 && channels > 0) { "no fmt/data chunk: $file" }
        require(format == 1 || (format == 3 && bits == 32)) { "unsupported WAV format $format/$bits: $file" }
        val bytes = bits / 8
        val n = dataLen / (bytes * channels)
        val out = FloatArray(n)
        for (i in 0 until n) {
            var acc = 0f
            for (c in 0 until channels) {
                val p = dataOff + (i * channels + c) * bytes
                acc += when {
                    format == 3 -> buf.getFloat(p)
                    bits == 8 -> ((buf.get(p).toInt() and 0xff) - 128) / 128f
                    bits == 16 -> buf.getShort(p) / 32768f
                    bits == 24 -> (((buf.get(p).toInt() and 0xff) or ((buf.get(p + 1).toInt() and 0xff) shl 8) or
                        (buf.get(p + 2).toInt() shl 16))) / 8388608f
                    bits == 32 -> buf.getInt(p) / 2147483648f
                    else -> error("unsupported bit depth $bits: $file")
                }
            }
            out[i] = acc / channels
        }
        return out to rate
    }

    /** Band-limited resampling with a Hann-windowed sinc (cutoff at the lower Nyquist). */
    fun resample(x: FloatArray, from: Int, to: Int = RATE): FloatArray {
        if (from == to) return x
        val ratio = from.toDouble() / to
        val fc = min(1.0, to.toDouble() / from) * 0.95 // fraction of the input Nyquist
        val half = 16.0 / fc // taps on each side, in input samples
        val outLen = floor(x.size / ratio).toInt()
        val out = FloatArray(outLen)
        for (n in 0 until outLen) {
            val t = n * ratio
            val k0 = max(0, ceil(t - half).toInt())
            val k1 = min(x.size - 1, floor(t + half).toInt())
            var acc = 0.0
            for (k in k0..k1) {
                val d = t - k
                val s = if (abs(d) < 1e-9) fc else sin(PI * fc * d) / (PI * d)
                val w = 0.5 + 0.5 * cos(PI * d / half)
                acc += x[k] * s * w
            }
            out[n] = acc.toFloat()
        }
        return out
    }

    fun loadClip(file: File): FloatArray {
        val (x, rate) = readWav(file)
        return trimSilence(resample(x, rate))
    }

    /** Drops digital silence (ESC-50 pads short recordings with zeros) at both ends. */
    fun trimSilence(x: FloatArray, eps: Float = 1f / 32768 * 2): FloatArray {
        var a = 0; var b = x.size
        while (a < b && abs(x[a]) <= eps) a++
        while (b > a && abs(x[b - 1]) <= eps) b--
        return x.copyOfRange(a, b)
    }

    fun db(rms: Double) = if (rms < 1e-9) -180.0 else 20 * log10(rms)
    fun gain(db: Double) = 10.0.pow(db / 20)

    fun frameRms(x: FloatArray, frame: Int = RATE / 50): DoubleArray =
        DoubleArray(x.size / frame) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += x[i] * x[i]
            sqrt(s / frame)
        }

    /** Level of the "sounding" part of a clip: power mean of its loudest half of 20 ms frames. */
    fun activeRms(x: FloatArray): Double {
        val r = frameRms(x).sortedDescending()
        if (r.isEmpty()) return 0.0
        val top = r.take(max(1, r.size / 2))
        return sqrt(top.sumOf { it * it } / top.size)
    }

    /** A quiet room (phone self-noise), streamed and deterministic: Paul Kellet's pink-noise filter on white noise, mixed with some brown noise; normalised to [dbfs]. */
    class PinkBed(dbfs: Double, seed: Int, private val brownMix: Double = 0.5) {
        private val rnd = Random(seed)
        private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var b3 = 0.0
        private var b4 = 0.0; private var b5 = 0.0; private var b6 = 0.0; private var brown = 0.0
        private val scale: Double

        init {
            val probe = FloatArray(RATE * 10)
            raw(probe, probe.size)
            var s = 0.0; for (v in probe) s += v * v
            scale = gain(dbfs) / sqrt(s / probe.size)
        }

        private fun raw(out: FloatArray, n: Int) {
            for (i in 0 until n) {
                val w = rnd.nextDouble(-1.0, 1.0)
                b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759
                b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856
                b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
                val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
                b6 = w * 0.115926
                brown = (brown + w * 0.02) * 0.998
                out[i] = (pink * 0.11 + brown * brownMix * 3).toFloat()
            }
        }

        fun fill(out: FloatArray, n: Int) {
            raw(out, n)
            for (i in 0 until n) out[i] = (out[i] * scale).toFloat()
        }
    }
}
