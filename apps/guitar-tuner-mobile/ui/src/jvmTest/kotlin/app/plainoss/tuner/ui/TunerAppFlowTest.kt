package app.plainoss.tuner.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.runComposeUiTest
import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.InMemorySettingsStore
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives the shared UI end to end. Tests about the live display use a fake microphone that plays
 * a steady string; navigation tests run without microphone access, so the UI goes idle between
 * interactions (a live display never does, which made them time out on slow CI machines).
 */
@OptIn(ExperimentalTestApi::class)
class TunerAppFlowTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * A string at [hz] plucked again every three seconds, delivered in real time so the UI sees a
     * live signal. (A plucked string, not a held sine: the tracker's listener ignores held tones.)
     */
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
        override val sampleRate = 48000
        override fun play(samples: FloatArray) { played++ }
        override fun stop() {}
    }

    @BeforeTest
    fun english() = Locale.setDefault(Locale.US)

    @AfterTest
    fun cleanup() = scope.cancel()

    private fun controller(settings: TunerSettings = TunerSettings(onboarded = true), tone: SteadyTone = SteadyTone(Pitches.hz(45.0 - 0.12)), tones: TonePlayer = CountingTones()) =
        TunerController(tone, tones, InMemorySettingsStore(settings), scope)

    @Test
    fun welcomeStartsOnboardingAndAsksForTheMicrophone() = runComposeUiTest {
        val c = controller(TunerSettings(onboarded = false))
        var asked = 0
        setContent { TunerApp(c, MicAccess.CanAsk, foreground = true, nav = rememberTunerNav(), onRequestMic = { asked++ }, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithText("Start tuning").performClick()
        waitForIdle()
        assertEquals(1, asked)
        waitUntil(timeoutMillis = 5_000) { c.settings.value.onboarded }
    }

    @Test
    fun liveSignalShowsNoteAndDirection() = runComposeUiTest {
        val c = controller()
        setContent { TunerApp(c, MicAccess.Granted, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        // A2 twelve cents flat: the display announces it and the hint says to tune up.
        waitUntil(timeoutMillis = 10_000) { c.state.value.reading.hasSignal }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("A2, ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasContentDescription("cents flat", substring = true)).assertExists()
        assertEquals(1, c.state.value.reading.targetIndex)
        assertTrue(c.state.value.reading.cents in -14.0..-10.0, "cents=${c.state.value.reading.cents}")
    }

    @Test
    fun heldInTuneLocksTheString() = runComposeUiTest {
        val c = controller(tone = SteadyTone(Pitches.hz(45.0)))
        setContent { TunerApp(c, MicAccess.Granted, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 10_000) { c.state.value.done[1] }
        onNode(hasContentDescription("String 5, A2, in tune")).assertExists()
    }

    @Test
    fun tuningSheetSwitchesToDropD() = runComposeUiTest {
        val c = controller()
        setContent { TunerApp(c, MicAccess.CanAsk, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithText("Standard").performClick()
        onNodeWithText("Drop D").performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { c.settings.value.tuningId == "dropd" }
        assertEquals(38, c.state.value.tuning.notes[0])
    }

    @Test
    fun customTuningIsCreatedFromTheSheet() = runComposeUiTest {
        val c = controller()
        setContent {
            val nav = rememberTunerNav()
            TunerApp(c, MicAccess.CanAsk, foreground = true, nav = nav, onRequestMic = {}, onOpenSystemSettings = {})
        }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithText("Standard").performClick()
        onNodeWithText("New custom tuning").performScrollTo().performClick()
        onNodeWithContentDescription("Lower string 6").performClick()
        onNodeWithContentDescription("Lower string 6").performClick()
        onNode(hasText("Name") and androidx.compose.ui.test.hasSetTextAction()).performTextInput("Drop D custom")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5_000) { c.customTunings.value.size == 1 }
        val t = c.customTunings.value.single()
        assertEquals("Drop D custom", t.name)
        assertEquals(38, t.notes[0])
        waitUntil(timeoutMillis = 5_000) { c.settings.value.tuningId == t.id }
    }

    @Test
    fun settingsChangeDisplayAndReferencePitch() = runComposeUiTest {
        val c = controller()
        setContent { TunerApp(c, MicAccess.CanAsk, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithContentDescription("Settings").performClick()
        onNodeWithText("Strobe").performClick()
        onNodeWithText("432 Hz").performClick()
        onNodeWithContentDescription("Raise reference pitch").performClick()
        waitUntil(timeoutMillis = 5_000) { c.settings.value.style == DisplayStyle.Strobe && c.settings.value.a4 == 433 }
    }

    @Test
    fun blockedMicrophoneOffersSettingsAndTuningByEar() = runComposeUiTest {
        val tones = CountingTones()
        val c = controller(tones = tones)
        var opened = 0
        setContent { TunerApp(c, MicAccess.Blocked, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = { opened++ }) }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithText("Open settings").performClick()
        assertEquals(1, opened)
        onNodeWithText("Tune by ear instead").performClick()
        onNodeWithText("Reference tones").assertIsDisplayed()
        onNodeWithText("A").performClick()
        waitUntil(timeoutMillis = 5_000) { tones.played == 1 }
    }

    @Test
    fun longPressOnAPegPlaysItsReferenceTone() = runComposeUiTest {
        val tones = CountingTones()
        val c = controller(tones = tones)
        setContent { TunerApp(c, MicAccess.CanAsk, foreground = true, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 5_000) { c.loaded.value }
        onNodeWithContentDescription("String 4, D3").performTouchInput { longClick() }
        waitUntil(timeoutMillis = 5_000) { tones.played == 1 }
        onNodeWithContentDescription("String 4, D3").performClick()
        waitUntil(timeoutMillis = 5_000) { c.state.value.selected == 2 && c.settings.value.mode == app.plainoss.tuner.state.DetectMode.Pick }
    }

    @Test
    fun listeningStopsInTheBackground() = runComposeUiTest {
        val c = controller()
        var foreground by mutableStateOf(true)
        setContent { TunerApp(c, MicAccess.Granted, foreground = foreground, nav = rememberTunerNav(), onRequestMic = {}, onOpenSystemSettings = {}) }
        waitUntil(timeoutMillis = 10_000) { c.state.value.reading.hasSignal }
        foreground = false
        waitForIdle()
        // Stopping cancels the listener cooperatively: a chunk already on the DSP thread may still
        // publish one last reading, so let that land before checking that nothing else follows.
        Thread.sleep(300)
        // The tracker holds the last pitch about a second, then reports silence; without input it stops updating.
        val before = c.state.value
        Thread.sleep(500)
        assertEquals(before, c.state.value)
    }
}
