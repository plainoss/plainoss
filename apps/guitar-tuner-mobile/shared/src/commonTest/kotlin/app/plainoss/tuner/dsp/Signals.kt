package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.SeededRandom
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Deterministic test signals. */
object Signals {
    /** Sum of partials: [amplitudes][k] at frequency [partialHz] (k + 1). */
    fun partials(
        sampleRate: Int,
        seconds: Double,
        amplitudes: List<Double>,
        partialHz: (Int) -> Double,
    ): FloatArray {
        val steps = amplitudes.indices.map { 2.0 * PI * partialHz(it + 1) / sampleRate }
        return FloatArray((seconds * sampleRate).toInt()) { i ->
            var s = 0.0
            for (k in amplitudes.indices) s += amplitudes[k] * sin(steps[k] * i + k)
            s.toFloat()
        }
    }

    fun sine(hz: Double, sampleRate: Int, seconds: Double, amplitude: Double = 0.5): FloatArray =
        partials(sampleRate, seconds, listOf(amplitude)) { hz }

    fun harmonics(hz: Double, sampleRate: Int, seconds: Double, amplitudes: List<Double>): FloatArray =
        partials(sampleRate, seconds, amplitudes) { k -> k * hz }

    fun whiteNoise(sampleRate: Int, seconds: Double, rms: Double, seed: Int = 7): FloatArray {
        val random = SeededRandom(seed)
        return FloatArray((seconds * sampleRate).toInt()) { (rms * random.nextGaussian()).toFloat() }
    }

    fun add(a: FloatArray, b: FloatArray): FloatArray = FloatArray(a.size) { a[it] + b[it] }

    fun rms(x: FloatArray): Double = sqrt(x.sumOf { it.toDouble() * it } / x.size)

    fun cents(hz: Double, targetHz: Double): Double = Pitches.cents(hz, targetHz)

    /** Feeds [signal] hop by hop and returns one reading per hop. */
    fun track(tracker: PitchTracker, signal: FloatArray): List<PitchReading> {
        val readings = ArrayList<PitchReading>()
        var start = 0
        while (start + tracker.hopSize <= signal.size) {
            val chunk = signal.copyOfRange(start, start + tracker.hopSize)
            readings += tracker.process(chunk) ?: error("A full hop must yield a reading")
            start += tracker.hopSize
        }
        return readings
    }
}
