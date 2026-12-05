package app.plainoss.tuner.dsp

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** WAV reading, resampling and reference pitch for the recorded benches. */
object BenchAudio {
    /** Minimal RIFF reader: 16-bit PCM, mono or first channel. */
    fun readWav(f: File): Pair<Int, FloatArray> {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var rate = 0; var channels = 1; var bits = 16
        while (pos + 8 <= b.limit()) {
            val id = String(ByteArray(4) { b.get(pos + it) })
            val size = b.getInt(pos + 4)
            require(pos + 8 + size <= b.limit() || id == "data") { "${f.name}: truncated $id chunk" }
            if (id == "fmt ") {
                require(b.getShort(pos + 8).toInt() == 1) { "${f.name}: only PCM WAV is supported" }
                channels = b.getShort(pos + 10).toInt()
                rate = b.getInt(pos + 12)
                bits = b.getShort(pos + 22).toInt()
            } else if (id == "data") {
                require(bits == 16) { "${f.name}: only 16-bit PCM is supported" }
                val frames = minOf(size, b.limit() - pos - 8) / (2 * channels)
                return rate to FloatArray(frames) { b.getShort(pos + 8 + it * 2 * channels) / 32768f }
            }
            pos += 8 + size + (size and 1)
        }
        error("${f.name}: no data chunk")
    }

    /**
     * Integer-factor upsampling with a Hann-windowed sinc (16 input samples each side), so the
     * 16 kHz datasets can be analysed at the 48 kHz the phones run at.
     */
    fun upsample(x: FloatArray, factor: Int): FloatArray {
        if (factor == 1) return x
        val half = 16
        val kernels = Array(factor) { p ->
            DoubleArray(2 * half) { j ->
                val t = (j - half + 1) - p.toDouble() / factor // input index offset
                val sinc = if (t == 0.0) 1.0 else sin(PI * t) / (PI * t)
                val w = 0.5 + 0.5 * cos(PI * t / (half + 1))
                sinc * w
            }
        }
        val y = FloatArray(x.size * factor)
        for (i in x.indices) for (p in 0 until factor) {
            val k = kernels[p]
            var s = 0.0
            for (j in 0 until 2 * half) {
                val m = i + j - half + 1
                if (m in x.indices) s += x[m] * k[j]
            }
            y[i * factor + p] = s.toFloat()
        }
        return y
    }

    /** Pitch from partials 1–6 in a one-second Hann-windowed FFT starting at [startS]. */
    fun fftPitch(x: FloatArray, rate: Int, nominal: Double, startS: Double): Double? {
        val n = 1 shl 16
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val start = (startS * rate).toInt()
        if (start + rate > x.size) return null
        for (i in 0 until rate) re[i] = x[start + i] * (0.5 - 0.5 * cos(2 * PI * i / rate))
        Fft(n).transform(re, im)
        val power = DoubleArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
        val estimates = (1..6).mapNotNull { k ->
            val lo = (nominal * k * 2.0.pow(-0.6 / 12) * n / rate).toInt()
            val hi = (nominal * k * 2.0.pow(0.6 / 12) * n / rate).toInt()
            if (hi + 1 >= n / 2) return@mapNotNull null
            val b = (lo..hi).maxBy { power[it] }
            val (a, c, d) = Triple(ln(power[b - 1] + 1e-30), ln(power[b] + 1e-30), ln(power[b + 1] + 1e-30))
            (b + 0.5 * (a - d) / (a - 2 * c + d)) * rate / n / k
        }.sorted()
        return estimates.getOrNull(estimates.size / 2)
    }

    /** A recorded note whose pitch holds within 10 ¢ between 0.3 s and 1.3 s, with that pitch. */
    fun steadyPitch(x: FloatArray, rate: Int, nominalHz: Double): Double? {
        val early = fftPitch(x, rate, nominalHz, 0.3) ?: return null
        val late = fftPitch(x, rate, nominalHz, 1.3) ?: return null
        return if (abs(1200 * kotlin.math.log2(late / early)) > 10) null else 0.5 * (early + late)
    }
}
