package app.plainoss.tuner.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.InMemorySettingsStore
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerStore
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TunerAppFlowTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class SteadyTone(var hz: Double) : AudioInput {
        override val sampleRate = 48000
        override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
            while (true) {
                val pluck = ToneSynth.pluck(hz, sampleRate, 3.0)
                for (start in 0..pluck.size - chunkSize step chunkSize) {
                    emit(pluck.copyOfRange(start, start + chunkSize))
                    delay(chunkSize * 1000L / sampleRate)
                }
            }
        }
    }

    private class CountingTones : TonePlayer {
        var played = 0
        var stopped = 0
        override val sampleRate = 48000
        override fun play(samples: FloatArray) { played++ }
        override fun stop() { stopped++ }
    }

    @Before
    fun english() {
        Locale.setDefault(Locale.US)
    }

    @After
    fun cleanup() {
        scope.cancel()
    }

    private fun store(
        settings: TunerSettings = TunerSettings(onboarded = true),
        tone: SteadyTone = SteadyTone(Pitches.hz(45.0 - 0.12)),
        tones: TonePlayer = CountingTones(),
    ): TunerStore {
        val controller = TunerController(tone, tones, InMemorySettingsStore(settings), scope)
        return TunerStore(controller, scope)
    }

    @Test
    fun zeroGateLaunchOpensTunerDirectlyAndPromptsInlineForMic() {
        val s = store(TunerSettings(onboarded = false))
        var asked = 0
        composeRule.setContent {
            TunerApp(s, MicAccess.CanAsk, foreground = true, onRequestMic = { asked++ }, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithText("Auto").assertIsDisplayed()
        composeRule.onNodeWithText("Allow microphone").performClick()
        composeRule.waitForIdle()
        assertEquals(1, asked)
    }

    @Test
    fun liveSignalShowsNoteAndDirection() {
        val s = store()
        composeRule.setContent {
            TunerApp(s, MicAccess.Granted, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(10_000) { s.state.value.reading.hasSignal }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasContentDescription("A2, ", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasContentDescription("cents flat", substring = true)).assertExists()
        assertEquals(1, s.state.value.reading.targetIndex)
        assertTrue(s.state.value.reading.cents in -14.0..-10.0)
    }

    @Test
    fun heldInTuneLocksTheString() {
        val s = store(tone = SteadyTone(Pitches.hz(45.0)))
        composeRule.setContent {
            TunerApp(s, MicAccess.Granted, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(10_000) { s.state.value.done[1] }
        composeRule.onNode(hasContentDescription("String 5, A2, in tune")).assertExists()
    }

    @Test
    fun tuningSheetSwitchesToDropD() {
        val s = store()
        composeRule.setContent {
            TunerApp(s, MicAccess.CanAsk, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithText("Standard").performClick()
        composeRule.onNodeWithText("Drop D").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { s.state.value.settings.tuningId == "dropd" }
        assertEquals(38, s.state.value.tuning.notes[0])
    }

    @Test
    fun customTuningIsCreatedAndDeletedWithUndo() {
        val s = store()
        composeRule.setContent {
            TunerApp(s, MicAccess.CanAsk, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithText("Standard").performClick()
        composeRule.onNodeWithText("New custom tuning").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Lower string 6").performClick()
        composeRule.onNodeWithContentDescription("Lower string 6").performClick()
        composeRule.onNode(hasText("Name") and hasSetTextAction()).performTextInput("Drop D custom")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitUntil(5_000) { s.state.value.customTunings.size == 1 }
        val t = s.state.value.customTunings.single()
        assertEquals("Drop D custom", t.name)
        assertEquals(38, t.notes[0])
        composeRule.waitUntil(5_000) { s.state.value.settings.tuningId == t.id }

        composeRule.onNodeWithText("Drop D custom").performClick()
        composeRule.onNodeWithContentDescription("Delete Drop D custom").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { s.state.value.customTunings.isEmpty() }
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.waitUntil(5_000) { s.state.value.customTunings.size == 1 && s.state.value.settings.tuningId == t.id }
    }

    @Test
    fun settingsChangeDisplayAndReferencePitch() {
        val s = store()
        composeRule.setContent {
            TunerApp(s, MicAccess.CanAsk, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitUntil(5_000) { s.state.value.screen == app.plainoss.tuner.state.TunerRoute.Settings }
        composeRule.onNodeWithText("Strobe").performClick()
        composeRule.onNodeWithText("432 Hz").performClick()
        composeRule.onNodeWithContentDescription("Raise reference pitch").performClick()
        composeRule.waitUntil(5_000) { s.state.value.settings.style == DisplayStyle.Strobe && s.state.value.settings.a4 == 433 }
    }

    @Test
    fun blockedMicrophoneOffersSettingsAndTuningByEarAndBackStopsTone() {
        val tones = CountingTones()
        val s = store(tones = tones)
        var opened = 0
        composeRule.setContent {
            TunerApp(s, MicAccess.Blocked, foreground = true, onRequestMic = {}, onOpenSystemSettings = { opened++ })
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithText("Auto").assertIsDisplayed()
        composeRule.onNodeWithText("Open settings").performClick()
        assertEquals(1, opened)
        composeRule.onNodeWithContentDescription("Reference tones").performClick()
        composeRule.waitUntil(5_000) { s.state.value.screen == app.plainoss.tuner.state.TunerRoute.Reference }
        composeRule.onNodeWithText("Reference tones").assertIsDisplayed()
        composeRule.onNodeWithText("A").performClick()
        composeRule.waitUntil(5_000) { tones.played == 1 }
        val stopsBefore = tones.stopped
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitUntil(5_000) { tones.stopped > stopsBefore }
    }

    @Test
    fun longPressOnAPegPlaysItsReferenceTone() {
        val tones = CountingTones()
        val s = store(tones = tones)
        composeRule.setContent {
            TunerApp(s, MicAccess.CanAsk, foreground = true, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(5_000) { s.state.value.loaded }
        composeRule.onNodeWithContentDescription("String 4, D3").performTouchInput { longClick() }
        composeRule.waitUntil(5_000) { tones.played == 1 }
        composeRule.onNodeWithContentDescription("String 4, D3").performClick()
        composeRule.waitUntil(5_000) { s.state.value.selected == 2 && s.state.value.settings.mode == DetectMode.Pick }
    }

    @Test
    fun listeningStopsInTheBackground() {
        val s = store()
        var foreground by mutableStateOf(true)
        composeRule.setContent {
            TunerApp(s, MicAccess.Granted, foreground = foreground, onRequestMic = {}, onOpenSystemSettings = {})
        }
        composeRule.waitUntil(10_000) { s.state.value.reading.hasSignal }
        foreground = false
        composeRule.waitForIdle()
        Thread.sleep(300)
        val before = s.state.value
        Thread.sleep(500)
        assertEquals(before, s.state.value)
    }
}
