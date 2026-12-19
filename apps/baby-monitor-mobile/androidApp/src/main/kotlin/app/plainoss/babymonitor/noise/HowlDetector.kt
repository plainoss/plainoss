package app.plainoss.babymonitor.noise

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/** A feedback howl in the received sound: a pure tone at [hz] that has held for [heldMs]. */
data class Howl(val atMs: Long, val hz: Float, val heldMs: Int)

/**
 * Finds acoustic feedback ("howling") in 16 kHz mono PCM: the sound a parent phone makes when it plays the nursery's
 * stream inside the nursery, so its speaker feeds the nursery microphone that it plays.
 *
 * Every 10 ms a 64 ms Hann-windowed spectrum (15.6 Hz bins, 200 Hz–7 kHz) is checked for the classic howl features
 * (van Waterschoot & Moonen, "Fifty years of acoustic feedback control", 2011) at its [PEAKS] strongest peaks, so a
 * howl growing underneath a louder cry is followed too:
 * - Peak-to-neighbourhood power ratio: the peak stands at least [PNPR_DB] above the mean of the bins around it
 *   (±0.5 kHz, outside its own main lobe).
 * - Peak-to-harmonic ratio: a howl is a lone sinusoid, a cry or a voice a harmonic series. If the peak could be the
 *   1st to 4th harmonic of a pitch whose neighbouring harmonics stand within [HARMONIC_DB], it is a voice.
 * - Persistence: the peak stays in the bin (±1) where it started, with no more than [MAX_MISSES] frames off. A howl
 *   holds its frequency; a cry's pitch glides and breaks.
 * - Growth: the tone grows by [RISE_DB] within its first [RISE_WINDOW_MS] (loop gain above 1 adds the same few dB
 *   every round trip), or it holds for [STEADY_MS] standing out by [STEADY_PNPR_DB] (a howl at the speaker's limit).
 *
 * A pure steady tone longer than [STEADY_MS] (a smoke alarm, a whistle, a test tone) counts too: it sounds the same,
 * and lowering the parent's speaker for a while costs nothing. A howl is reported once, then every [REPEAT_MS] while
 * it lasts.
 *
 * Time comes from the sample count, so results are deterministic and testable. About 100 1024-point FFTs per second.
 */
class HowlDetector(private val startMs: Long = 0) {
    private val fft = HannFft(FFT_SIZE)
    private val ring = FloatArray(FFT_SIZE)
    private val block = FloatArray(FFT_SIZE)
    private var head = 0
    private var fill = 0
    private var sinceHop = 0
    private var samplesSeen = 0L
    private val db = FloatArray(FFT_SIZE / 2)
    private val peaks = IntArray(PEAKS)

    /** One tone being followed. */
    private class Track {
        var bin = -1
        var startedMs = 0L
        var misses = 0
        var hit = false
        var levelDb = Float.NaN
        var lowestDb = Float.NaN
        var contrastDb = 0f
        var reportedAt = Long.MIN_VALUE
    }

    private val tracks = Array(PEAKS) { Track() }

    fun reset() {
        head = 0; fill = 0; sinceHop = 0
        tracks.forEach { it.bin = -1 }
    }

    /** Feeds PCM; [onHowl] gets each howl found. */
    fun process(pcm: ShortArray, count: Int = pcm.size, onHowl: (Howl) -> Unit) {
        for (i in 0 until count) {
            ring[head] = pcm[i] / 32768f
            head = (head + 1) % FFT_SIZE
            if (fill < FFT_SIZE) fill++
            samplesSeen++
            if (++sinceHop >= HOP && fill == FFT_SIZE) {
                sinceHop = 0
                ring.copyInto(block, 0, head, FFT_SIZE)
                ring.copyInto(block, FFT_SIZE - head, 0, head)
                analyse(onHowl)
            }
        }
    }

    private fun nowMs() = startMs + samplesSeen * 1000 / SAMPLE_RATE

    private fun analyse(onHowl: (Howl) -> Unit) {
        fft.transform(block)
        var total = 0.0
        for (k in 1 until FFT_SIZE / 2) {
            val p = fft.power(k)
            if (k in LO..HI) total += p
            db[k] = (10 * log10(p.toDouble() + 1e-12)).toFloat()
        }
        val now = nowMs()
        val loud = 10 * log10(total / FULL_SCALE + 1e-12) > MIN_LEVEL_DB
        findPeaks()
        tracks.forEach { it.hit = false }
        if (loud) for (k in peaks) {
            if (k < 0) continue
            val contrast = pnpr(k)
            if (contrast < PNPR_DB || harmonic(k)) continue
            val track = tracks.firstOrNull { it.bin >= 0 && abs(k - it.bin) <= 1 }
                ?: tracks.firstOrNull { it.bin < 0 }?.also { t ->
                    t.bin = k; t.startedMs = now; t.misses = 0; t.levelDb = Float.NaN; t.lowestDb = Float.NaN; t.contrastDb = contrast
                    t.reportedAt = Long.MIN_VALUE
                }
                ?: continue
            if (track.hit) continue
            track.hit = true
            track.misses = 0
            track.contrastDb += (contrast - track.contrastDb) * CONTRAST_SMOOTHING
        }
        for (t in tracks) {
            if (t.bin < 0) continue
            if (!t.hit) {
                if (++t.misses > MAX_MISSES) t.bin = -1
                continue
            }
            val held = now - t.startedMs
            // The window needs 64 ms to fill with the tone: its growth counts from then, from its quietest moment.
            if (held >= SETTLE_MS) {
                t.levelDb = if (t.levelDb.isNaN()) db[t.bin] else t.levelDb + (db[t.bin] - t.levelDb) * LEVEL_SMOOTHING
                t.lowestDb = if (t.lowestDb.isNaN()) t.levelDb else min(t.lowestDb, t.levelDb)
            }
            val grew = held in MIN_HELD_MS..RISE_WINDOW_MS && t.levelDb - t.lowestDb >= RISE_DB && t.contrastDb >= RISE_PNPR_DB
            val steady = held >= STEADY_MS && t.contrastDb >= STEADY_PNPR_DB
            if ((grew || steady) && (t.reportedAt == Long.MIN_VALUE || now - t.reportedAt >= REPEAT_MS)) {
                t.reportedAt = now
                onHowl(Howl(now, t.bin * BIN_HZ, held.toInt()))
            }
        }
    }

    /** The [PEAKS] highest local maxima between [LO] and [HI] (-1 where there are fewer). */
    private fun findPeaks() {
        peaks.fill(-1)
        for (k in LO..HI) {
            if (db[k] < db[k - 1] || db[k] < db[k + 1] || db[k] < db[k - 2] || db[k] < db[k + 2]) continue
            var slot = -1
            for (i in peaks.indices) if (peaks[i] < 0 || db[k] > db[peaks[i]]) { slot = i; break }
            if (slot < 0) continue
            for (i in peaks.size - 1 downTo slot + 1) peaks[i] = peaks[i - 1]
            peaks[slot] = k
        }
    }

    /** Peak power over the mean power of its neighbourhood, outside its main lobe, in dB. */
    private fun pnpr(k: Int): Float {
        var sum = 0.0
        var n = 0
        for (j in max(1, k - NEIGHBOURHOOD)..min(FFT_SIZE / 2 - 1, k + NEIGHBOURHOOD)) {
            if (abs(j - k) <= MAIN_LOBE) continue
            sum += fft.power(j); n++
        }
        return db[k] - (10 * log10(sum / n + 1e-12)).toFloat()
    }

    /**
     * True when the peak at [k] sits in a harmonic series: it could be the m-th harmonic of a pitch k/m (m = 1–4) whose
     * neighbouring harmonics are strong, the 2nd for m = 1, both the (m−1)-th and (m+1)-th otherwise. (Requiring both
     * keeps a second howl or a distortion product, which line up with only one, from hiding a howl.)
     */
    private fun harmonic(k: Int): Boolean {
        for (m in 1..4) {
            val f0 = k.toFloat() / m
            if (f0 * BIN_HZ < MIN_PITCH_HZ) break
            val below = m == 1 || strong(k, f0 * (m - 1))
            if (below && strong(k, f0 * (m + 1))) return true
        }
        return false
    }

    /** Whether the spectrum near bin [at] comes within [HARMONIC_DB] of the peak at [k]. */
    private fun strong(k: Int, at: Float): Boolean {
        val c = at.toInt()
        if (c + 2 > FFT_SIZE / 2 - 1) return false
        var best = Float.NEGATIVE_INFINITY
        for (j in c - 1..c + 2) best = max(best, db[j])
        return db[k] - best <= HARMONIC_DB
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val FFT_SIZE = 1024
        private const val HOP = SAMPLE_RATE / 100
        private const val BIN_HZ = SAMPLE_RATE.toFloat() / FFT_SIZE
        private val LO = (200 / BIN_HZ).toInt()
        private val HI = (7000 / BIN_HZ).toInt()
        /** About the spectrum's power sum for a full-scale sine. */
        private const val FULL_SCALE = FFT_SIZE * FFT_SIZE * 0.375 / 4
        private const val MIN_LEVEL_DB = -50.0
        private const val PEAKS = 5
        private const val MAIN_LOBE = 3
        private const val NEIGHBOURHOOD = 32
        const val PNPR_DB = 15f
        const val HARMONIC_DB = 12f
        private const val MIN_PITCH_HZ = 150f
        const val MAX_MISSES = 8
        private const val SETTLE_MS = 70L
        const val MIN_HELD_MS = 800L
        const val RISE_WINDOW_MS = 2_000L
        const val RISE_DB = 6f
        const val STEADY_MS = 1_000L
        const val STEADY_PNPR_DB = 30f
        const val RISE_PNPR_DB = 22f
        private const val CONTRAST_SMOOTHING = 0.1f
        private const val LEVEL_SMOOTHING = 0.3f
        const val REPEAT_MS = 1_000L
    }
}
