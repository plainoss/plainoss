package app.plainoss.tuner.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A small learned listener that says whether a plucked guitar or bass string is sounding and
 * near which pitch, to a third of a semitone. [PitchTracker] lets it lead
 * ([TrackerOptions.stringLead]): it names the note, and the exact frequency is then measured
 * around that note only, which finds strings that the room would otherwise bury.
 *
 * Every [hopSize] samples (21.3 ms) it looks at the latest [windowSize] samples (85.3 ms):
 * Hann window, FFT, power pooled into [fineBins] triangular bands a third of a semitone apart
 * from MIDI [firstMidi] (never narrower than one FFT bin each side), natural log, minus the
 * frame's mean. Sizes and bands are defined in seconds and Hz, so the same weights serve every
 * sample rate.
 *
 * The network is the same for every candidate pitch ([pitchBins] of them): it reads the bands
 * at the candidate's partials ([HARMONICS]) and its neighbours, and a GRU per candidate
 * remembers how the sound there has behaved (a pluck starts abruptly and decays at a steady
 * pitch). The candidates' saliences name the pitch; "a string is sounding" is judged from the
 * state at the most salient candidates, the spectrum by semitone and a second, frame-wide GRU.
 * The features carry no loudness, so the network is also told how loud the frame is against
 * its running averages over about 3 s and 0.5 s (a difference of log levels, independent of the
 * microphone gain): the player's string is a new sound, louder than the room has been.
 * Nothing is allocated per step; not thread-safe.
 */
class StringNet(val sampleRate: Int, weights: List<FloatArray> = StringNetWeights.tensors) {
    private val w = weights

    /** MIDI number of the lowest band and candidate pitch; the last array of the weights names it. */
    val firstMidi: Int = w[20][0].toInt()

    /** Bands: a third of a semitone apart, up to MIDI 113.67. */
    val fineBins: Int = (114 - firstMidi) * FINE

    /** Candidate pitches: one per band, up to MIDI 88.67. */
    val pitchBins: Int = (89 - firstMidi) * FINE

    val windowSize: Int = (WINDOW_SECONDS * sampleRate).roundToInt()
    val hopSize: Int = (HOP_SECONDS * sampleRate).roundToInt()

    /** Probability that a plucked string is sounding, from the latest step; 0 before the first. */
    var stringProbability: Float = 0f
        private set

    /** The most salient pitch as a MIDI number (a multiple of a third of a semitone), from the latest step. */
    var midi: Double = 0.0
        private set

    /** Steps run since construction or [reset]. */
    var steps: Int = 0
        private set

    private val fft = Fft(nextPowerOfTwo(windowSize))
    private val re = DoubleArray(fft.size)
    private val im = DoubleArray(fft.size)
    private val hann = DoubleArray(windowSize) { 0.5 - 0.5 * cos(2.0 * PI * it / windowSize) }
    private val powerScale = 4.0 / hann.sum().pow(2)
    private val ring = FloatArray(windowSize)
    private var writePos = 0
    private var hopFill = 0

    private val bandStart = IntArray(fineBins + 1)
    private val bandFirstBin = IntArray(fineBins)
    private val bandWeight: DoubleArray

    private val channels = w[1].size
    private val inputs = HARMONICS.size + 1 + LEVEL_ALPHAS.size
    private val kernel = w[0].size / (channels * inputs)
    private val hidden = w[8].size / 3 // out.weight is [1][hidden][3]
    private val coarse = w[11].size
    private val head = w[13].size

    /** The features of the latest step. */
    val features = FloatArray(fineBins)

    /** Salience (logit) of every candidate pitch, from the latest step. */
    val salience = FloatArray(pitchBins)

    /** The string logit of the latest step. */
    var stringLogit: Float = 0f
        private set

    private val pad = kernel / 2
    // Activations are laid out [candidate][channel], so that a convolution tap window and a GRU
    // input are contiguous; the convolution inputs carry `pad` zero candidates at both ends.
    private val stacked = FloatArray((pitchBins + 2 * pad) * inputs)
    private val a1 = FloatArray((pitchBins + 2 * pad) * channels)
    private val a2 = FloatArray(pitchBins * channels)
    private val conv1 = tapsFirst(w[0], channels, inputs)
    private val conv2 = tapsFirst(w[2], channels, channels)
    private val state = FloatArray(pitchBins * hidden)
    private val gateIn = FloatArray(3 * hidden)
    private val gateState = FloatArray(3 * hidden)
    private val semitones = FloatArray(fineBins / FINE)
    private val pooled = FloatArray(3 * hidden + coarse + LEVEL_ALPHAS.size)
    /** Running averages of the frame level (the mean the features leave out), over about 3 s and 0.5 s. */
    private val levelRefs = DoubleArray(LEVEL_ALPHAS.size)
    private val levelInputs = FloatArray(LEVEL_ALPHAS.size)
    private val dense = FloatArray(head)
    private val memory = FloatArray(head)
    private val memoryIn = FloatArray(3 * head)
    private val memoryState = FloatArray(3 * head)
    private val soft = FloatArray(pitchBins)
    private val one = FloatArray(1)

    init {
        val binHz = sampleRate.toDouble() / fft.size
        val weightsList = ArrayList<Double>()
        for (b in 0 until fineBins) {
            val centre = bandHz(b)
            val below = max(centre - bandHz(b - 1), binHz)
            val above = max(bandHz(b + 1) - centre, binHz)
            bandStart[b] = weightsList.size
            var first = -1
            var sum = 0.0
            for (k in 0..fft.size / 2) {
                val f = k * binHz
                val t = if (f <= centre) 1.0 - (centre - f) / below else 1.0 - (f - centre) / above
                if (t <= 0.0) continue
                if (first < 0) first = k
                weightsList += t
                sum += t
            }
            bandFirstBin[b] = first
            for (i in bandStart[b] until weightsList.size) weightsList[i] = weightsList[i] / sum
        }
        bandStart[fineBins] = weightsList.size
        bandWeight = weightsList.toDoubleArray()
        require(w.size == 21 && w[4].size == 3 * hidden * channels && w[12].size == head * (3 * hidden + coarse + LEVEL_ALPHAS.size)) { "Weights do not match the network layout" }
        for (p in 0 until pitchBins) stacked[(p + pad) * inputs + HARMONICS.size] = -1f + 2f * p / (pitchBins - 1)
    }

    /** Takes one sample; true when this sample completed a step and the outputs are new. */
    fun add(sample: Float): Boolean {
        ring[writePos] = sample
        writePos = if (writePos + 1 == windowSize) 0 else writePos + 1
        if (++hopFill < hopSize) return false
        hopFill = 0
        computeFeatures()
        forward()
        steps++
        return true
    }

    fun reset() {
        ring.fill(0f)
        writePos = 0
        hopFill = 0
        state.fill(0f)
        memory.fill(0f)
        stringProbability = 0f
        steps = 0
    }

    private fun computeFeatures() {
        var j = writePos
        for (i in 0 until windowSize) {
            re[i] = ring[j] * hann[i]
            if (++j == windowSize) j = 0
        }
        re.fill(0.0, windowSize)
        im.fill(0.0)
        fft.transform(re, im)
        for (k in 0..fft.size / 2) re[k] = (re[k] * re[k] + im[k] * im[k]) * powerScale
        var mean = 0.0
        for (b in 0 until fineBins) {
            var s = 0.0
            var k = bandFirstBin[b]
            for (i in bandStart[b] until bandStart[b + 1]) s += bandWeight[i] * re[k++]
            val v = ln(s + FLOOR)
            features[b] = v.toFloat()
            mean += v
        }
        val level = mean / fineBins
        val m = level.toFloat()
        for (b in 0 until fineBins) features[b] -= m
        // How loud the frame is against the recent past: the string is a new, louder sound.
        for (i in LEVEL_ALPHAS.indices) {
            if (steps == 0) levelRefs[i] = level
            levelInputs[i] = ((level - levelRefs[i]).coerceIn(-LEVEL_CLIP, LEVEL_CLIP) / LEVEL_SCALE).toFloat()
            levelRefs[i] += LEVEL_ALPHAS[i] * (level - levelRefs[i])
        }
    }

    private fun forward() {
        for (p in 0 until pitchBins) {
            val base = (p + pad) * inputs
            for (h in HARMONICS.indices) {
                val b = p + SHIFTS[h]
                stacked[base + h] = if (b in 0 until fineBins) features[b] else 0f
            }
            for (i in LEVEL_ALPHAS.indices) stacked[base + HARMONICS.size + 1 + i] = levelInputs[i]
        }
        conv(stacked, inputs, conv1, w[1], a1, pad * channels)
        conv(a1, channels, conv2, w[3], a2, 0)
        // One GRU step per candidate pitch, the same weights for all.
        for (p in 0 until pitchBins) gru(a2, p * channels, channels, state, p * hidden, hidden, w[4], w[5], w[6], w[7], gateIn, gateState)
        // Salience: 3 wide over the candidates.
        var best = 0
        var top = Float.NEGATIVE_INFINITY
        for (p in 0 until pitchBins) {
            var s = w[9][0]
            for (t in 0 until 3) {
                val q = p + t - 1
                if (q < 0 || q >= pitchBins) continue
                val base = q * hidden
                for (g in 0 until hidden) s += w[8][g * 3 + t] * state[base + g]
            }
            salience[p] = s
            if (s > top) { top = s; best = p }
        }
        midi = firstMidi + best.toDouble() / FINE
        var total = 0f
        for (p in 0 until pitchBins) { soft[p] = exp(salience[p] - top); total += soft[p] }
        for (g in 0 until hidden) {
            var at = 0f
            var maxV = Float.NEGATIVE_INFINITY
            var mean = 0f
            for (p in 0 until pitchBins) {
                val v = state[p * hidden + g]
                at += v * soft[p]
                if (v > maxV) maxV = v
                mean += v
            }
            pooled[g] = at / total
            pooled[hidden + g] = maxV
            pooled[2 * hidden + g] = mean / pitchBins
        }
        for (s in semitones.indices) {
            var v = 0f
            for (i in 0 until FINE) v += features[s * FINE + i]
            semitones[s] = v / FINE
        }
        for (o in 0 until coarse) {
            var s = w[11][o]
            val base = o * semitones.size
            for (i in semitones.indices) s += w[10][base + i] * semitones[i]
            pooled[3 * hidden + o] = if (s < 0f) 0f else s
        }
        for (i in LEVEL_ALPHAS.indices) pooled[3 * hidden + coarse + i] = levelInputs[i]
        linear(pooled, w[12], w[13], dense, relu = true)
        gru(dense, 0, head, memory, 0, head, w[14], w[15], w[16], w[17], memoryIn, memoryState)
        linear(memory, w[18], w[19], one, relu = false)
        stringLogit = one[0]
        stringProbability = 1f / (1f + exp(-stringLogit))
    }

    /** Convolution weights [out][in][tap] reordered to [out][tap][in], the order of a window of [x]. */
    private fun tapsFirst(weight: FloatArray, cout: Int, cin: Int): FloatArray {
        val taps = weight.size / (cout * cin)
        return FloatArray(weight.size) { i ->
            val o = i / (taps * cin)
            val t = i % (taps * cin) / cin
            val c = i % cin
            weight[(o * cin + c) * taps + t]
        }
    }

    /**
     * 1-D convolution over the candidates, then ReLU. [x] is [candidate + pad][cin] with zero
     * candidates at both ends, [weight] from [tapsFirst]; writes [candidate][cout] into [y] from
     * [yAt] on.
     */
    private fun conv(x: FloatArray, cin: Int, weight: FloatArray, bias: FloatArray, y: FloatArray, yAt: Int) {
        val cout = bias.size
        val span = kernel * cin
        for (p in 0 until pitchBins) {
            val xBase = p * cin
            val yBase = yAt + p * cout
            for (o in 0 until cout) {
                val v = bias[o] + dot(weight, o * span, x, xBase, span)
                y[yBase + o] = if (v < 0f) 0f else v
            }
        }
    }

    /** Σ a[ao + i]·b[bo + i] over [n], four sums at a time: the hot loop of every layer. */
    private fun dot(a: FloatArray, ao: Int, b: FloatArray, bo: Int, n: Int): Float {
        var s0 = 0f
        var s1 = 0f
        var s2 = 0f
        var s3 = 0f
        var i = 0
        val end = n - 3
        while (i < end) {
            s0 += a[ao + i] * b[bo + i]
            s1 += a[ao + i + 1] * b[bo + i + 1]
            s2 += a[ao + i + 2] * b[bo + i + 2]
            s3 += a[ao + i + 3] * b[bo + i + 3]
            i += 4
        }
        while (i < n) {
            s0 += a[ao + i] * b[bo + i]
            i++
        }
        return (s0 + s1) + (s2 + s3)
    }

    /** One GRU step (gates r, z, n as in PyTorch) on [h] at [at], input [x] at [xAt]. */
    private fun gru(
        x: FloatArray, xAt: Int, n: Int, h: FloatArray, at: Int, size: Int,
        wih: FloatArray, whh: FloatArray, bih: FloatArray, bhh: FloatArray, gi: FloatArray, gh: FloatArray,
    ) {
        for (o in 0 until 3 * size) {
            gi[o] = bih[o] + dot(wih, o * n, x, xAt, n)
            gh[o] = bhh[o] + dot(whh, o * size, h, at, size)
        }
        for (i in 0 until size) {
            val r = sigmoid(gi[i] + gh[i])
            val z = sigmoid(gi[size + i] + gh[size + i])
            val c = 2f * sigmoid(2f * (gi[2 * size + i] + r * gh[2 * size + i])) - 1f
            h[at + i] = (1f - z) * c + z * h[at + i]
        }
    }

    private fun linear(x: FloatArray, weight: FloatArray, bias: FloatArray, y: FloatArray, relu: Boolean) {
        val n = x.size
        for (o in y.indices) {
            val s = bias[o] + dot(weight, o * n, x, 0, n)
            y[o] = if (relu && s < 0f) 0f else s
        }
    }

    /** The logistic function from a table, linear between entries: within 1e-6 of the exact value. */
    private fun sigmoid(x: Float): Float {
        if (x <= -SIGMOID_RANGE) return 0f
        if (x >= SIGMOID_RANGE) return 1f
        val at = (x + SIGMOID_RANGE) * SIGMOID_STEPS
        val i = at.toInt()
        val lo = SIGMOID[i]
        return lo + (at - i) * (SIGMOID[i + 1] - lo)
    }

    private fun bandHz(band: Int): Double = 440.0 * 2.0.pow((firstMidi + band.toDouble() / FINE - 69) / 12.0)

    companion object {
        const val WINDOW_SECONDS = 4096.0 / 48000.0
        const val HOP_SECONDS = 1024.0 / 48000.0
        /** Added to a band's power before the logarithm. */
        const val FLOOR = 1e-9
        /** Bands per semitone. */
        const val FINE = 3
        /** The partials read for a candidate, and the octave below it. */
        val HARMONICS = doubleArrayOf(0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0)
        private val LEVEL_ALPHAS = doubleArrayOf(1.0 / 141.0, 1.0 / 24.0)
        private const val LEVEL_CLIP = 30.0
        private const val LEVEL_SCALE = 10.0
        private const val SIGMOID_RANGE = 16f
        /** Table entries per unit. */
        private const val SIGMOID_STEPS = 128f
        private val SIGMOID = FloatArray((2 * SIGMOID_RANGE * SIGMOID_STEPS).toInt() + 2) { (1.0 / (1.0 + exp(SIGMOID_RANGE - it / SIGMOID_STEPS.toDouble()))).toFloat() }
        private val SHIFTS = IntArray(HARMONICS.size) { (12 * FINE * log2(HARMONICS[it])).roundToInt() }

        private fun nextPowerOfTwo(n: Int): Int {
            var p = 1
            while (p < n) p = p shl 1
            return p
        }
    }
}

/** Decodes the generated weight strings: base64 of little-endian float32. */
internal object WeightCodec {
    fun floats(chunks: List<String>, count: Int): FloatArray {
        val out = FloatArray(count)
        var acc = 0L
        var bits = 0
        var word = 0
        var bytes = 0
        var n = 0
        for (chunk in chunks) for (ch in chunk) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> continue // padding
            }
            acc = (acc shl 6) or v.toLong()
            bits += 6
            if (bits >= 8) {
                bits -= 8
                val byte = ((acc shr bits) and 0xff).toInt()
                word = word or (byte shl (8 * bytes))
                if (++bytes == 4) {
                    if (n < count) out[n] = Float.fromBits(word)
                    n++
                    word = 0
                    bytes = 0
                }
            }
        }
        require(n == count) { "Expected $count weights, decoded $n" }
        return out
    }
}
