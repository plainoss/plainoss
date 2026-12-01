package app.plainoss.tuner.state

import app.plainoss.tuner.dsp.PitchReading
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tunings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TunerEngineTest {
    private fun hz(midi: Int, cents: Double = 0.0) = Pitches.hz(midi + cents / 100.0)
    private fun reading(hz: Double?) = PitchReading(hz, 0.95f, -20f)

    /** Feeds the same pitch every 25 ms from [from] for [ms]; returns the time after the last one. */
    private fun TunerEngine.hold(hz: Double?, from: Long, ms: Long): Long {
        var t = from
        while (t < from + ms) { onReading(reading(hz), t); t += 25 }
        return t
    }

    @Test
    fun autoModePicksNearestStringAndClassifies() {
        val e = TunerEngine()
        val s = e.onReading(reading(hz(45, -12.0)), 0)
        assertEquals(1, s.reading.targetIndex)
        assertEquals(45, s.reading.noteMidi)
        assertEquals(PitchState.Flat, s.reading.state)
        assertTrue(abs(s.reading.cents + 12) < 0.01)
        assertEquals(PitchState.Sharp, e.onReading(reading(hz(45, 8.0)), 25).reading.state)
        assertEquals(PitchState.InTune, e.onReading(reading(hz(45, 2.0)), 50).reading.state)
    }

    @Test
    fun locksAfterHoldingInTuneAndCountsLocks() {
        val e = TunerEngine()
        var t = e.hold(hz(40, 1.0), 0, 300)
        assertFalse(e.state.done[0])
        t = e.hold(hz(40, 1.0), t, 300)
        assertTrue(e.state.done[0])
        assertEquals(1, e.state.lockCount)
        e.hold(hz(40, 0.5), t, 1000)
        assertEquals(1, e.state.lockCount, "an already locked string does not lock again")
    }

    @Test
    fun lockedStringUnlocksWhenItDrifts() {
        val e = TunerEngine()
        var t = e.hold(hz(40), 0, 600)
        assertTrue(e.state.done[0])
        t = e.hold(hz(40, 4.0), t, 1000)
        assertTrue(e.state.done[0], "small wobble keeps the check")
        e.hold(hz(40, 15.0), t, 600)
        assertFalse(e.state.done[0])
    }

    @Test
    fun pickModeComparesToSelectedStringAndAdvances() {
        val e = TunerEngine(settings = TunerSettings(mode = DetectMode.Pick))
        e.select(0)
        val far = e.onReading(reading(hz(45)), 0)
        assertEquals(0, far.reading.targetIndex)
        assertTrue(far.reading.farOff)
        assertTrue(far.reading.tooHigh)
        assertEquals(5, far.reading.semitonesOff)
        var t = e.hold(hz(40), 25, 600)
        assertTrue(e.state.done[0])
        t = e.hold(null, t, 800)
        assertEquals(1, e.state.selected)
    }

    @Test
    fun noAdvanceWhenDisabled() {
        val e = TunerEngine(settings = TunerSettings(mode = DetectMode.Pick, autoAdvance = false))
        val t = e.hold(hz(40), 0, 600)
        e.hold(null, t, 1000)
        assertEquals(0, e.state.selected)
    }

    @Test
    fun chromaticModeUsesNearestNoteAndNeverLocks() {
        val e = TunerEngine(settings = TunerSettings(mode = DetectMode.Chromatic))
        val s = e.onReading(reading(hz(61, 10.0)), 0)
        assertNull(s.reading.targetIndex)
        assertEquals(61, s.reading.noteMidi)
        e.hold(hz(61), 0, 1000)
        assertTrue(e.state.done.none { it })
    }

    @Test
    fun dropDGuidesALongWayDown() {
        val e = TunerEngine(tuning = Tunings.find("dropd")!!, settings = TunerSettings(mode = DetectMode.Pick))
        e.select(0)
        val r = e.onReading(reading(hz(40)), 0).reading
        assertEquals(38, r.noteMidi)
        assertEquals(40, r.heardMidi)
        assertEquals(2, r.semitonesOff)
        assertTrue(r.tooHigh)
    }

    @Test
    fun referencePitchShiftsTargetsAndClearsProgress() {
        val e = TunerEngine()
        e.hold(hz(40), 0, 600)
        assertTrue(e.state.done[0])
        e.updateSettings(e.settings.copy(a4 = 432))
        assertFalse(e.state.done[0])
        val r = e.onReading(reading(Pitches.hz(40, 432.0)), 1000).reading
        assertTrue(abs(r.cents) < 0.01)
    }

    @Test
    fun autoTargetHasHysteresisBetweenStrings() {
        val e = TunerEngine()
        e.onReading(reading(hz(40, 240.0)), 0) // E2 + 240 ¢: barely nearer E2, stays on E2
        assertEquals(0, e.state.reading.targetIndex)
        e.onReading(reading(hz(40, 280.0)), 25) // clearly nearer A2: switches
        assertEquals(1, e.state.reading.targetIndex)
        e.onReading(reading(hz(40, 240.0)), 50) // back between them: stays on A2
        assertEquals(1, e.state.reading.targetIndex)
    }

    @Test
    fun allDoneAfterEveryStringLocks() {
        val e = TunerEngine()
        var t = 0L
        Tunings.default.notes.forEach { t = e.hold(hz(it), t, 600); t = e.hold(null, t, 100) }
        assertTrue(e.state.allDone)
        e.clearProgress()
        assertFalse(e.state.allDone)
    }

    @Test
    fun historyKeepsGapsAsNaN() {
        val e = TunerEngine(historySize = 4)
        listOf(hz(40), null, hz(40, 5.0), hz(40, -5.0), hz(40)).forEachIndexed { i, f -> e.onReading(reading(f), i * 25L) }
        val h = e.state.history
        assertEquals(4, h.size)
        assertTrue(h[0].isNaN())
        assertTrue(abs(h[1] - 5f) < 0.01f)
    }

    @Test
    fun settingsCodecRoundTripsAndToleratesGarbage() {
        val s = TunerSettings(a4 = 442, tuningId = "dropd", mode = DetectMode.Chromatic, style = DisplayStyle.Strobe,
            toleranceCents = 1, haptics = false, theme = ThemeChoice.Black, onboarded = true)
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        val d = SettingsCodec.decode(mapOf("a4" to "9999", "mode" to "Nope", "tolerance" to "7", "haptics" to "maybe"))
        assertEquals(TunerSettings(), d)
    }
}
