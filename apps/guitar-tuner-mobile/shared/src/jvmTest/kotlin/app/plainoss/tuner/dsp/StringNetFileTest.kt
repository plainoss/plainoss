package app.plainoss.tuner.dsp

import java.io.File
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/** Reads the binary files of tools/tuner-voicing/exportp.py, to try a network without generating Kotlin. */
object PitchFiles {
    fun read(path: String): List<FloatArray> {
        val b = ByteBuffer.wrap(File(path).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        return List(b.int) { FloatArray(b.int) { b.float } }
    }

    /** Uses TUNER_PITCH_WEIGHTS, when set, in place of the built-in weights. */
    fun useEnv() {
        System.getenv("TUNER_PITCH_WEIGHTS")?.let { StringNetWeights.override = read(it) }
    }
}

/** Cost of the built-in network, and opt-in parity of a network file (TUNER_PITCH_WEIGHTS, TUNER_PITCH_GOLDEN). */
class StringNetFileTest {
    /** A JVM-only check: unoptimised native test builds and simulators run many times slower. */
    @Test
    fun aStepIsCheap() {
        val net = StringNet(48000)
        val signal = Signals.goldenPluck()
        repeat(5) { signal.forEach { net.add(it) } }
        // Measure thread CPU time so parallel CI tasks (R8, Lint) sharing the VM do not cause false timeouts.
        val threads = ManagementFactory.getThreadMXBean()
        val useCpuTime = threads.isCurrentThreadCpuTimeSupported && threads.isThreadCpuTimeEnabled
        val startNs = if (useCpuTime) threads.currentThreadCpuTime else System.nanoTime()
        val before = net.steps
        repeat(10) { signal.forEach { net.add(it) } }
        val elapsedNs = (if (useCpuTime) threads.currentThreadCpuTime else System.nanoTime()) - startNs
        val ms = elapsedNs / 1_000_000.0 / (net.steps - before)
        println("StringNet: $ms ms per step")
        assertTrue(ms < 2.0, "a step took $ms ms")
    }

    @Test
    fun matchesPyTorch() {
        val golden = System.getenv("TUNER_PITCH_GOLDEN")?.let(PitchFiles::read) ?: return
        PitchFiles.useEnv()
        val net = StringNet(48000)
        val (features, logits, salience, featureSteps) = golden
        var featureError = 0f
        var outputError = 0f
        val signal = Signals.goldenPluck()
        val mark = TimeSource.Monotonic.markNow()
        for (s in signal) {
            if (!net.add(s)) continue
            val step = net.steps - 1
            val at = featureSteps.indexOfFirst { it.toInt() == step }
            if (at >= 0) for (b in 0 until net.fineBins) featureError = maxOf(featureError, abs(net.features[b] - features[at * net.fineBins + b]))
            outputError = maxOf(outputError, abs(net.stringLogit - logits[step]))
            for (p in 0 until net.pitchBins) outputError = maxOf(outputError, abs(net.salience[p] - salience[step * net.pitchBins + p]))
        }
        val ms = mark.elapsedNow().inWholeMicroseconds / 1000.0 / net.steps
        println("StringNet file parity: features within $featureError, outputs within $outputError, $ms ms per step (cold), midi ${net.midi} p ${net.stringProbability}")
        val again = TimeSource.Monotonic.markNow()
        repeat(5) { for (s in signal) net.add(s) }
        println("StringNet warm: ${again.elapsedNow().inWholeMicroseconds / 1000.0 / (5 * (net.steps))} ms per step")
        assertTrue(featureError < 1e-4f && outputError < 2e-4f)
    }
}
