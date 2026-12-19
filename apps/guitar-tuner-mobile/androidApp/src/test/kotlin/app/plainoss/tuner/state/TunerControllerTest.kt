package app.plainoss.tuner.state

import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** End to end: synthetic plucks → tracker → engine → controller state. */
class TunerControllerTest {
    private val rate = 48000

    /** Plays each string's pluck in turn, 1.5 s apart, with the given cents offsets. */
    private class Plucks(val rate: Int, val hz: List<Double>) : AudioInput {
        var samplesSent = 0L
        override val sampleRate = rate
        override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
            for (f in hz) {
                val pluck = ToneSynth.pluck(f, rate, 1.5)
                var i = 0
                while (i < pluck.size) {
                    val n = minOf(chunkSize, pluck.size - i)
                    samplesSent += n
                    emit(pluck.copyOfRange(i, i + n))
                    i += n
                }
            }
        }
    }

    private object SilentTones : TonePlayer {
        var played = 0
        override val sampleRate = 48000
        override fun play(samples: FloatArray) { played++ }
        override fun stop() {}
    }

    private fun hz(midi: Int, cents: Double = 0.0) = Pitches.hz(midi + cents / 100.0)

    @Test
    fun tuningEveryStringLocksAll() = runTest {
        val notes = listOf(40, 45, 50, 55, 59, 64)
        val input = Plucks(rate, notes.map { hz(it, 1.0) })
        val dispatcher = StandardTestDispatcher(testScheduler)
        val c = TunerController(input, SilentTones, InMemorySettingsStore(), this, dispatcher) { input.samplesSent * 1000 / rate }
        advanceUntilIdle()
        c.startListening()
        advanceUntilIdle()
        val s = c.state.value
        assertTrue(s.allDone, "done=${s.done}")
        assertEquals(6, s.lockCount)
        c.stopListening()
    }

    @Test
    fun strayStringsStayUnchecked() = runTest {
        val input = Plucks(rate, listOf(hz(40, -30.0), hz(45, 25.0)))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val c = TunerController(input, SilentTones, InMemorySettingsStore(), this, dispatcher) { input.samplesSent * 1000 / rate }
        advanceUntilIdle()
        c.startListening()
        advanceUntilIdle()
        assertTrue(c.state.value.done.none { it })
        c.stopListening()
    }

    @Test
    fun customTuningIsSavedSelectedAndDeleted() = runTest {
        val store = InMemorySettingsStore()
        val c = TunerController(Plucks(rate, emptyList()), SilentTones, store, this, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val open = Tuning("c1", "Slide", Instrument.Guitar, listOf(36, 43, 48, 55, 60, 64))
        c.saveCustomTuning(open)
        advanceUntilIdle()
        assertEquals("c1", c.settings.value.tuningId)
        assertEquals(open.notes, c.state.value.tuning.notes)
        assertEquals(listOf("c1"), store.customTunings.first().map { it.id })
        c.deleteCustomTuning("c1")
        advanceUntilIdle()
        assertEquals("std", c.settings.value.tuningId)
    }

    @Test
    fun ownReferenceToneNeverTicksAString() = runTest {
        // The microphone hears the app's own in-tune reference tone for A2.
        val input = Plucks(rate, listOf(hz(45)))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val c = TunerController(input, SilentTones, InMemorySettingsStore(), this, dispatcher) { input.samplesSent * 1000 / rate }
        advanceUntilIdle()
        c.playReference(1)
        advanceUntilIdle()
        c.startListening()
        advanceUntilIdle()
        assertTrue(c.state.value.done.none { it }, "done=${c.state.value.done}")
        c.stopListening()
    }

    @Test
    fun recentTuningsRememberWhereYouCameFrom() = runTest {
        val c = TunerController(Plucks(rate, emptyList()), SilentTones, InMemorySettingsStore(), this, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        c.selectTuning("dropd")
        c.selectTuning("openg")
        c.selectTuning("std")
        advanceUntilIdle()
        assertEquals(listOf("openg", "dropd"), c.settings.value.recentTunings)
    }

    @Test
    fun referenceTonePlays() = runTest {
        val c = TunerController(Plucks(rate, emptyList()), SilentTones, InMemorySettingsStore(), this, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        val before = SilentTones.played
        c.playReference(0)
        advanceUntilIdle()
        assertEquals(before + 1, SilentTones.played)
    }
}
