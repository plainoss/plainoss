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
        // DADGAD has G3 and A3 two semitones apart.
        val e = TunerEngine(tuning = Tunings.find("dadgad")!!)
        e.onReading(reading(hz(55, 95.0)), 0) // just nearer G3
        assertEquals(3, e.state.reading.targetIndex)
        e.onReading(reading(hz(55, 105.0)), 25) // just nearer A3: not clearly, stays on G3
        assertEquals(3, e.state.reading.targetIndex)
        e.onReading(reading(hz(55, 140.0)), 50) // clearly A3
        assertEquals(4, e.state.reading.targetIndex)
    }

    @Test
    fun autoModeDoesNotGuessAStringFarFromEveryTarget() {
        // Standard → Drop C: the unchanged low E is 3 semitones from G2, 4 from C2.
        val e = TunerEngine(tuning = Tunings.find("dropc")!!)
        val r = e.onReading(reading(hz(40)), 0).reading
        assertTrue(r.unmatched)
        assertEquals(PitchState.Idle, r.state)
        assertNull(r.targetIndex)
        assertEquals(40, r.noteMidi)
        assertFalse(r.tooHigh)
        e.hold(hz(40), 25, 1000)
        assertTrue(e.state.done.none { it })
    }

    @Test
    fun pickModeNoticesTheWrongString() {
        val e = TunerEngine(settings = TunerSettings(mode = DetectMode.Pick))
        e.select(5) // high E
        val r = e.onReading(reading(hz(59, 2.0)), 0).reading // B string played
        assertEquals(4, r.otherString)
        e.hold(hz(59), 25, 1000)
        assertTrue(e.state.done.none { it })
    }

    @Test
    fun aNewlyTargetedStringStillNeedsTheHold() {
        val e = TunerEngine()
        var t = e.hold(hz(40), 0, 600) // E locked, in-tune timer keeps running
        assertTrue(e.state.done[0])
        e.onReading(reading(hz(45)), t) // straight to A in tune, no silence between
        assertFalse(e.state.done[1], "must not lock on the first reading")
        t = e.hold(hz(45), t + 25, 600)
        assertTrue(e.state.done[1])
    }

    @Test
    fun unisonPairsLockTogetherInAutoMode() {
        val twelve = app.plainoss.tuner.music.Tuning("c12", "12", app.plainoss.tuner.music.Instrument.Guitar, listOf(40, 52, 45, 57, 50, 62, 55, 67, 59, 59, 64, 64), custom = true)
        val e = TunerEngine(tuning = twelve)
        var t = 0L
        twelve.notes.distinct().forEach { t = e.hold(hz(it), t, 600); t = e.hold(null, t, 100) }
        assertTrue(e.state.allDone)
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
    fun aNoisyRoomIsPassedToTheDisplay() {
        val e = TunerEngine()
        assertTrue(e.onReading(PitchReading(null, 0.1f, -25f, noisy = true), 0).reading.noisy)
        assertFalse(e.onReading(PitchReading(null, 0.1f, -70f), 25).reading.noisy)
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
        assertEquals(listOf("dropd", "openg"), SettingsCodec.decode(SettingsCodec.encode(s.copy(recentTunings = listOf("dropd", "openg")))).recentTunings)
        val d = SettingsCodec.decode(mapOf("a4" to "9999", "mode" to "Nope", "tolerance" to "7", "haptics" to "maybe"))
        assertEquals(TunerSettings(), d)
    }
}
