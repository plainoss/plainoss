package app.plainoss.tuner

import app.plainoss.tuner.dsp.Fft
import app.plainoss.tuner.dsp.Mpm
import app.plainoss.tuner.dsp.PitchReading
import app.plainoss.tuner.dsp.PitchTracker
import app.plainoss.tuner.dsp.Signals
import app.plainoss.tuner.dsp.StringNet
import app.plainoss.tuner.dsp.TrackerOptions
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.TuningCodec
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.SettingsCodec
import app.plainoss.tuner.state.TunerEngine
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerUiState
import app.plainoss.tuner.tone.ToneSynth
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Verifies Android's pure-Kotlin core against the canonical `specs/guitar-tuner/` vectors and binary weights. */
class GoldenVectorsTest {
    private fun specDir(): File {
        var dir = File(System.getProperty("user.dir")).canonicalFile
        while (dir.parentFile != null && !File(dir, "specs/guitar-tuner/SPEC.md").exists()) {
            dir = dir.parentFile
        }
        val spec = File(dir, "specs/guitar-tuner")
        check(spec.isDirectory) { "Could not locate specs/guitar-tuner from ${System.getProperty("user.dir")}" }
        return spec
    }

    private fun readJson(name: String): Map<String, Any?> {
        val text = File(specDir(), "vectors/$name").readText()
        @Suppress("UNCHECKED_CAST")
        return MiniJson(text).parseValue() as Map<String, Any?>
    }

    @Test
    fun stringNetMatchesGoldenVectorsAndCanonicalWeightsFile() {
        val weightsBytes = File(specDir(), "assets/stringnet-weights.bin").readBytes()
        assertEquals(78860, weightsBytes.size)
        val cpBytes = checkNotNull(GoldenVectorsTest::class.java.getResourceAsStream("/stringnet-weights.bin")).use { it.readBytes() }
        assertTrue(weightsBytes.contentEquals(cpBytes), "Packaged stringnet-weights.bin differs from specs/guitar-tuner/assets")

        val json = readJson("stringnet.json")
        val steps = (json["steps"] as Number).toInt()
        val featureSteps = (json["featureSteps"] as List<*>).map { (it as Number).toInt() }
        val goldenFeatures = (json["goldenFeatures"] as List<*>).map { (it as Number).toFloat() }
        val goldenOutputs = (json["goldenOutputs"] as List<*>).map { (it as Number).toFloat() }
        val kotlinSteps = json["kotlinSteps"] as List<*>

        val net = StringNet(48000)
        val signal = Signals.goldenPluck(48000, 1.6)
        assertEquals((json["goldenPluckCount"] as Number).toInt(), signal.size)

        val width = 1 + net.pitchBins
        var maxFeatErr = 0f
        var maxOutErr = 0f
        for (s in signal) {
            if (!net.add(s)) continue
            val step = net.steps - 1
            val at = featureSteps.indexOf(step)
            if (at >= 0) {
                for (b in 0 until net.fineBins) {
                    maxFeatErr = maxOf(maxFeatErr, abs(net.features[b] - goldenFeatures[at * net.fineBins + b]))
                }
            }
            maxOutErr = maxOf(maxOutErr, abs(net.stringLogit - goldenOutputs[step * width]))
            for (p in 0 until net.pitchBins) {
                maxOutErr = maxOf(maxOutErr, abs(net.salience[p] - goldenOutputs[step * width + 1 + p]))
            }
            val expectedStep = kotlinSteps[step] as Map<*, *>
            assertEquals((expectedStep["midi"] as Number).toDouble(), net.midi, 1e-6)
        }
        assertEquals(steps, net.steps)
        assertTrue(maxFeatErr < 1e-4f, "feature error $maxFeatErr")
        assertTrue(maxOutErr < 1e-4f, "output error $maxOutErr")
    }

    @Test
    fun dspMatchesGoldenVectors() {
        val json = readJson("dsp.json")

        // FFT 64
        val fftObj = json["fft64"] as Map<*, *>
        val re = (fftObj["inRe"] as List<*>).map { (it as Number).toDouble() }.toDoubleArray()
        val im = (fftObj["inIm"] as List<*>).map { (it as Number).toDouble() }.toDoubleArray()
        val expFwdRe = (fftObj["fwdRe"] as List<*>).map { (it as Number).toDouble() }
        val expFwdIm = (fftObj["fwdIm"] as List<*>).map { (it as Number).toDouble() }
        val expInvRe = (fftObj["invRe"] as List<*>).map { (it as Number).toDouble() }
        val fft = Fft(64)
        fft.transform(re, im, inverse = false)
        for (i in 0 until 64) {
            assertEquals(expFwdRe[i], re[i], 1e-9)
            assertEquals(expFwdIm[i], im[i], 1e-9)
        }
        fft.transform(re, im, inverse = true)
        for (i in 0 until 64) assertEquals(expInvRe[i], re[i], 1e-9)

        // ToneSynth
        val sineObj = json["toneSine440"] as Map<*, *>
        val sine440 = ToneSynth.sine(440.0, 48000, 0.1)
        assertEquals((sineObj["size"] as Number).toInt(), sine440.size)
        val expSineHead = (sineObj["head16"] as List<*>).map { (it as Number).toFloat() }
        for (i in 0 until 16) assertEquals(expSineHead[i], sine440[i], 1e-6f)

        val pluckObj = json["tonePluckE2Seed3"] as Map<*, *>
        val pluckE2 = ToneSynth.pluck(Pitches.hz(40), 48000, 0.5, seed = 3)
        assertEquals((pluckObj["size"] as Number).toInt(), pluckE2.size)
        val expAt1000 = (pluckObj["at1000_16"] as List<*>).map { (it as Number).toFloat() }
        for (i in 0 until 16) assertEquals(expAt1000[i], pluckE2[1000 + i], 1e-6f)

        // PitchTracker golden pluck
        val stdTargets = Tunings.default.notes.map { Pitches.hz(it) }.toDoubleArray()
        val tracker = PitchTracker(48000, 4096, options = TrackerOptions.StringLed).apply { targetsHz = stdTargets }
        val actual = Signals.track(tracker, Signals.goldenPluck(48000, 1.6))
        val expected = json["trackerGoldenPluck"] as List<*>
        assertEquals(expected.size, actual.size)
        for (i in actual.indices) {
            val exp = expected[i] as Map<*, *>
            val expHz = (exp["hz"] as Number?)?.toDouble()
            if (expHz == null) assertNull(actual[i].hz, "hop $i") else {
                val got = assertNotNull(actual[i].hz, "hop $i")
                assertEquals(expHz, got, 1e-4, "hop $i")
            }
            assertEquals(exp["noisy"] as Boolean, actual[i].noisy, "hop $i noisy")
        }

        // PitchTracker noisy A2
        val a2 = Pitches.hz(45)
        val a2Sine = Signals.sine(a2, 48000, 1.5)
        val noiseRms = Signals.rms(a2Sine) / 10.0.pow(15.0 / 20.0)
        val a2Noisy = Signals.add(a2Sine, Signals.whiteNoise(48000, 1.5, noiseRms, seed = 45))
        val trackerNoisy = PitchTracker(48000, 4096, options = TrackerOptions.StringLed).apply { targetsHz = stdTargets }
        val actualNoisy = Signals.track(trackerNoisy, a2Noisy)
        val expNoisy = json["trackerA2Noisy15dB"] as List<*>
        assertEquals(expNoisy.size, actualNoisy.size)
        for (i in actualNoisy.indices) {
            val expHz = ((expNoisy[i] as Map<*, *>)["hz"] as Number?)?.toDouble()
            if (expHz == null) assertNull(actualNoisy[i].hz) else assertEquals(expHz, actualNoisy[i].hz!!, 1e-4)
        }
    }

    @Test
    fun engineAndMusicMatchGoldenVectors() {
        val json = readJson("engine_and_music.json")

        for (raw in json["pitches"] as List<*>) {
            val row = raw as Map<*, *>
            val a4 = (row["a4"] as Number).toDouble()
            val midi = (row["midi"] as Number).toInt()
            val hz = Pitches.hz(midi, a4)
            assertEquals((row["hz"] as Number).toDouble(), hz, 1e-9)
            assertEquals((row["backMidi"] as Number).toDouble(), Pitches.midi(hz, a4), 1e-9)
            assertEquals((row["nearestPlus15Pct"] as Number).toInt(), Pitches.nearest(hz * 1.015, a4))
            assertEquals((row["centsPlus15Pct"] as Number).toDouble(), Pitches.cents(hz * 1.015, hz), 1e-9)
        }

        for (raw in json["noteNaming"] as List<*>) {
            val row = raw as Map<*, *>
            val midi = (row["midi"] as Number).toInt()
            val nn = NoteName.of(midi)
            assertEquals((row["pitchClass"] as Number).toInt(), nn.pitchClass)
            assertEquals((row["octave"] as Number).toInt(), nn.octave)
            assertEquals(row["isSharp"] as Boolean, nn.isSharp)
            assertEquals(row["english"] as String, NoteNaming.English.name(midi))
            assertEquals(row["german"] as String, NoteNaming.German.name(midi))
            assertEquals(row["solfege"] as String, NoteNaming.Solfege.name(midi))
        }

        val tc = json["tuningCodec"] as Map<*, *>
        val decodedMal = TuningCodec.decode(tc["malformedInput"] as String)
        assertEquals((tc["malformedDecoded"] as List<*>).size, decodedMal.size)

        val sc = json["settingsCodec"] as Map<*, *>
        val encMap = (sc["encoded"] as Map<*, *>).entries.associate { it.key as String to it.value as String }
        val roundTripped = SettingsCodec.decode(encMap)
        assertEquals(432, roundTripped.a4)
        assertEquals(3, roundTripped.recentTunings.size)

        fun assertState(expected: Map<*, *>, actual: TunerUiState) {
            assertEquals(expected["tuningId"] as String, actual.tuning.id)
            assertEquals(expected["done"] as List<*>, actual.done)
            assertEquals((expected["selected"] as Number).toInt(), actual.selected)
            assertEquals((expected["lockCount"] as Number).toInt(), actual.lockCount)
            assertEquals(expected["allDone"] as Boolean, actual.allDone)
            val er = expected["reading"] as Map<*, *>
            assertEquals(er["hasSignal"] as Boolean, actual.reading.hasSignal)
            assertEquals((er["targetIndex"] as Number?)?.toInt(), actual.reading.targetIndex)
            assertEquals((er["noteMidi"] as Number?)?.toInt(), actual.reading.noteMidi)
            assertEquals((er["cents"] as Number).toDouble(), actual.reading.cents, 1e-6)
            assertEquals(er["state"] as String, actual.reading.state.name)
            assertEquals(er["unmatched"] as Boolean, actual.reading.unmatched)
            assertEquals((er["otherString"] as Number?)?.toInt(), actual.reading.otherString)
            assertEquals(er["farOff"] as Boolean, actual.reading.farOff)
            assertEquals(er["tooHigh"] as Boolean, actual.reading.tooHigh)
        }

        val seq1 = json["seqAutoLockDriftUnmatched"] as List<*>
        val e1 = TunerEngine()
        assertState(seq1[0] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(45.0 - 0.12), 0.95f, -20f), 0))
        assertState(seq1[1] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.01), 0.95f, -20f), 100))
        assertState(seq1[2] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.01), 0.95f, -20f), 550))
        assertState(seq1[3] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.04), 0.95f, -20f), 800))
        assertState(seq1[4] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.15), 0.95f, -20f), 900))
        assertState(seq1[5] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.15), 0.95f, -20f), 1300))
        e1.setTuning(Tunings.find("dropc")!!)
        assertState(seq1[6] as Map<*, *>, e1.onReading(PitchReading(Pitches.hz(40.0), 0.95f, -20f), 1400))

        val seq2 = json["seqPickOtherStringAdvance"] as List<*>
        val e2 = TunerEngine(settings = TunerSettings(mode = DetectMode.Pick))
        e2.select(0)
        assertState(seq2[0] as Map<*, *>, e2.onReading(PitchReading(Pitches.hz(45.0), 0.95f, -20f), 0))
        assertState(seq2[1] as Map<*, *>, e2.onReading(PitchReading(Pitches.hz(40.0), 0.95f, -20f), 50))
        assertState(seq2[2] as Map<*, *>, e2.onReading(PitchReading(Pitches.hz(40.0), 0.95f, -20f), 500))
        assertState(seq2[3] as Map<*, *>, e2.onReading(PitchReading(null, 0f, -100f), 1200))
    }

    /** Zero-dependency recursive-descent JSON parser for pure Android JVM unit tests. */
    private class MiniJson(private val s: String) {
        private var i = 0

        fun parseValue(): Any? {
            skipWs()
            return when (val ch = s[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            i++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (s[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                require(s[i++] == ':')
                map[key] = parseValue()
                skipWs()
                if (s[i] == '}') { i++; return map }
                require(s[i++] == ',')
            }
        }

        private fun parseArray(): List<Any?> {
            i++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (s[i] == ']') { i++; return list }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (s[i] == ']') { i++; return list }
                require(s[i++] == ',')
            }
        }

        private fun parseString(): String {
            i++ // '"'
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    when (val esc = s[i++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
        }

        private fun parseNumber(): Number {
            val start = i
            var isFloat = false
            while (i < s.length && s[i] in "-+0123456789.eE") {
                if (s[i] == '.' || s[i] == 'e' || s[i] == 'E') isFloat = true
                i++
            }
            val token = s.substring(start, i)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun skipWs() {
            while (i < s.length && s[i].isWhitespace()) i++
        }
    }
}
