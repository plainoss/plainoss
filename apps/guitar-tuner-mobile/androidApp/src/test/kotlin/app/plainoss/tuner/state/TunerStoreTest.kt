package app.plainoss.tuner.state

import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TunerStoreTest {
    private class FakeAudio(private val rate: Int = 48000, private val hz: List<Double> = emptyList()) : AudioInput {
        var samplesSent = 0L
        override val sampleRate = rate
        override fun samples(chunkSize: Int): Flow<FloatArray> = if (hz.isEmpty()) emptyFlow() else flow {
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

    private class RecordingTones : TonePlayer {
        var playCount = 0
        var stopCount = 0
        override val sampleRate = 48000
        override fun play(samples: FloatArray) { playCount++ }
        override fun stop() { stopCount++ }
    }

    @Test
    fun navigateBackFromReferenceStopsRingingToneAndReturnsToPriorScreen() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tones = RecordingTones()
        val controller = TunerController(FakeAudio(), tones, InMemorySettingsStore(), this, dispatcher)
        val storeScope = CoroutineScope(coroutineContext + SupervisorJob())
        val store = TunerStore(controller, storeScope)
        advanceUntilIdle()

        store.dispatch(TunerUiAction.NavigateTo(TunerRoute.Settings))
        advanceUntilIdle()
        assertEquals(TunerRoute.Settings, store.state.value.screen)

        store.dispatch(TunerUiAction.NavigateTo(TunerRoute.Reference))
        store.dispatch(TunerUiAction.PlayReference(0))
        advanceUntilIdle()
        assertEquals(TunerRoute.Reference, store.state.value.screen)
        assertEquals(1, tones.playCount)

        val stopsBefore = tones.stopCount
        store.dispatch(TunerUiAction.NavigateBack)
        advanceUntilIdle()
        assertEquals(TunerRoute.Settings, store.state.value.screen)
        assertTrue(tones.stopCount > stopsBefore, "Leaving Reference screen must stop ringing reference tone")

        store.dispatch(TunerUiAction.NavigateBack)
        advanceUntilIdle()
        assertEquals(TunerRoute.Tuner, store.state.value.screen)
        store.close()
    }

    @Test
    fun lockEmitsFeedbackEffectAndSanitizesCustomTunings() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val audio = FakeAudio(hz = listOf(Pitches.hz(40)))
        val tones = RecordingTones()
        val controller = TunerController(
            audio = audio,
            tones = tones,
            store = InMemorySettingsStore(TunerSettings(onboarded = true, haptics = true, lockSound = true)),
            scope = this,
            dspDispatcher = dispatcher,
            nowMs = { audio.samplesSent * 1000 / 48000 },
        )
        val storeScope = CoroutineScope(coroutineContext + SupervisorJob())
        val store = TunerStore(controller, storeScope)
        val effects = mutableListOf<TunerUiEffect>()
        val collectJob = launch { store.effects.collect { effects.add(it) } }
        advanceUntilIdle()

        store.dispatch(TunerUiAction.StartListening)
        advanceUntilIdle()
        store.dispatch(TunerUiAction.StopListening)
        advanceUntilIdle()

        assertTrue(effects.any { it == TunerUiEffect.TriggerLockFeedback(haptics = true) })
        assertTrue(tones.playCount >= 1)

        val rawName = "Open|G\nLine2\rExtraVeryLongTuningNameBeyond32"
        val sanitized = TunerDisplayMath.sanitizeCustomTuningName(rawName)
        assertEquals(TunerDisplayMath.MAX_CUSTOM_TUNING_NAME_LENGTH, sanitized.length)
        assertFalse('|' in sanitized)
        assertFalse('\n' in sanitized)
        assertFalse('\r' in sanitized)

        store.dispatch(
            TunerUiAction.SaveCustomTuning(
                Tuning("c1", rawName, Instrument.Guitar, listOf(38, 43, 50, 55, 59, 62), custom = true),
            ),
        )
        advanceUntilIdle()
        val savedCustom = store.state.value.customTunings.single()
        assertEquals(sanitized.trim(), savedCustom.name)

        store.dispatch(TunerUiAction.DeleteCustomTuning(savedCustom.id))
        advanceUntilIdle()
        assertTrue(store.state.value.customTunings.isEmpty())
        assertEquals(Tunings.default.id, store.state.value.settings.tuningId)

        store.dispatch(TunerUiAction.RestoreCustomTuning(savedCustom, select = true))
        advanceUntilIdle()
        assertEquals(listOf(savedCustom), store.state.value.customTunings)
        assertEquals(savedCustom.id, store.state.value.settings.tuningId)

        collectJob.cancel()
        store.close()
    }

    @Test
    fun displayMathAndA11yPreserveExactRules() {
        assertEquals(0f, TunerDisplayMath.dialAngle(0f))
        assertEquals(30f, TunerDisplayMath.dialAngle(10f))
        assertEquals(-30f, TunerDisplayMath.dialAngle(-10f))
        assertEquals(60f, TunerDisplayMath.dialAngle(50f))
        assertEquals(63.75f, TunerDisplayMath.dialAngle(80f))

        assertEquals(0f, TunerDisplayMath.listeningDotLevel(-80f))
        assertEquals(1f, TunerDisplayMath.listeningDotLevel(0f))
        assertEquals(0.5f, TunerDisplayMath.listeningDotLevel(-35f), 1e-4f)

        assertEquals(0f, TunerDisplayMath.fieldMagnitude(0.0), 1e-5f)
        assertEquals(1f, TunerDisplayMath.fieldMagnitude(-75.0), 1e-5f)
        assertEquals(0.5f, TunerDisplayMath.fieldMagnitude(25.0), 1e-5f)

        assertEquals(21, TunerDisplayMath.MIN_NOTE)
        assertEquals(91, TunerDisplayMath.MAX_NOTE)

        val idleReading = TunerReading(hasSignal = false, targetIndex = 2)
        assertNull(TunerDisplayMath.activeStringIndex(idleReading, DetectMode.Auto, selected = 1))
        assertEquals(1, TunerDisplayMath.activeStringIndex(idleReading, DetectMode.Pick, selected = 1))
        assertNull(TunerDisplayMath.activeStringIndex(idleReading, DetectMode.Chromatic, selected = 1))

        val signalReading = TunerReading(hasSignal = true, targetIndex = 3, noteMidi = 55, cents = -7.4, state = PitchState.Flat)
        assertEquals(3, TunerDisplayMath.activeStringIndex(signalReading, DetectMode.Auto, selected = 1))
        assertEquals(ReadingA11y.Flat("G3", 5), TunerDisplayMath.resolveReadingA11y(signalReading, NoteNaming.English))
        assertEquals(
            ReadingA11y.Sharp("G3", 10),
            TunerDisplayMath.resolveReadingA11y(signalReading.copy(cents = 8.0, state = PitchState.Sharp), NoteNaming.English),
        )
        assertEquals(
            ReadingA11y.InTune("G3"),
            TunerDisplayMath.resolveReadingA11y(signalReading.copy(cents = 1.0, state = PitchState.InTune), NoteNaming.English),
        )
        assertEquals(ReadingA11y.NoSignal, TunerDisplayMath.resolveReadingA11y(idleReading, NoteNaming.English))
        assertEquals(
            ReadingA11y.TooNoisy,
            TunerDisplayMath.resolveReadingA11y(idleReading.copy(noisy = true), NoteNaming.English),
        )
        assertEquals(
            ReadingA11y.Unmatched("F♯3"),
            TunerDisplayMath.resolveReadingA11y(
                TunerReading(hasSignal = true, noteMidi = 54, heardMidi = 54, cents = 0.0, state = PitchState.Idle, unmatched = true),
                NoteNaming.English,
            ),
        )
        assertEquals(
            ReadingA11y.Unmatched("G3"),
            TunerDisplayMath.resolveReadingA11y(
                signalReading.copy(cents = 0.0, state = PitchState.Idle),
                NoteNaming.English,
            ),
        )
        assertEquals(
            ReadingA11y.TooHigh("G3", 2),
            TunerDisplayMath.resolveReadingA11y(
                signalReading.copy(cents = 200.0, state = PitchState.Sharp),
                NoteNaming.English,
            ),
        )
        assertEquals(
            ReadingA11y.OtherString("A2"),
            TunerDisplayMath.resolveReadingA11y(
                signalReading.copy(heardMidi = 45, otherString = 1, state = PitchState.Sharp),
                NoteNaming.English,
            ),
        )

        val hint = TunerDisplayMath.resolveHint(
            reading = signalReading.copy(cents = 120.0, state = PitchState.Sharp),
            tuning = Tunings.default,
            mode = DetectMode.Auto,
            selected = 0,
            lockedCurrent = false,
            allDone = false,
            naming = NoteNaming.English,
        )
        assertEquals(TunerHint.TooHigh(1), hint)
        assertTrue(abs(TunerDisplayMath.fieldAccentAlpha(signalReading.copy(state = PitchState.InTune)) - 0.55f) < 1e-5f)
    }
}
