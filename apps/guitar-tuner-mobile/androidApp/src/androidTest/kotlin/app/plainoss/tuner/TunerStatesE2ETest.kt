package app.plainoss.tuner

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.InMemorySettingsStore
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerReading
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerStore
import app.plainoss.tuner.state.TunerUiAction
import app.plainoss.tuner.state.TunerUiState
import app.plainoss.tuner.ui.TunerApp
import app.plainoss.tuner.ui.TunerScreen
import app.plainoss.tuner.ui.theme.TunerTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private class FakeAndroidAudio(private val fail: Boolean = false) : AudioInput {
    override val sampleRate: Int = 48_000
    override fun samples(chunkSize: Int): Flow<FloatArray> = if (fail) {
        flow { error("mic unavailable") }
    } else {
        emptyFlow()
    }
}

private class FakeAndroidTonePlayer : TonePlayer {
    override val sampleRate: Int = 48_000
    var stopCount = 0
    override fun play(samples: FloatArray) {}
    override fun stop() {
        stopCount++
    }
}

@RunWith(AndroidJUnit4::class)
class TunerStatesE2ETest {
    @get:Rule
    val compose = createComposeRule()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun micBannerCanAskBlockedAndMicUnavailableStates() {
        val allowText = ctx.getString(R.string.mic_allow)
        val settingsText = ctx.getString(R.string.mic_open_settings)
        val retryText = ctx.getString(R.string.retry)

        var mic by mutableStateOf(MicAccess.CanAsk)
        var requestedMic = false
        var openedSettings = false
        val store = TunerStore(
            TunerController(
                audio = FakeAndroidAudio(fail = true),
                tones = FakeAndroidTonePlayer(),
                store = InMemorySettingsStore(),
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main),
            ),
        )

        compose.setContent {
            TunerApp(
                store = store,
                mic = mic,
                foreground = true,
                onRequestMic = { requestedMic = true },
                onOpenSystemSettings = { openedSettings = true },
            )
        }

        // CanAsk -> "Allow microphone"
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(allowText).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(allowText).performClick()
        assertTrue(requestedMic)

        // Blocked -> "Open settings"
        compose.runOnUiThread { mic = MicAccess.Blocked }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(settingsText).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(settingsText).performClick()
        assertTrue(openedSettings)

        // Granted + failing audio -> "Try again" (after MAX_AUDIO_RESTARTS)
        compose.runOnUiThread { mic = MicAccess.Granted }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(retryText).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(retryText).assertIsDisplayed()
        store.close()
    }

    @Test
    fun allDoneBannerTuneAgainAndRtlAccessibilitySemantics() {
        val tuneAgainText = ctx.getString(R.string.tune_again)
        val doneTitleText = ctx.resources.getQuantityString(R.plurals.done_title, 6, 6)
        val string6DoneCd = ctx.getString(R.string.a11y_string_done, 6, "E2")

        val tuning = Tunings.default
        var tuneAgainTapped = false
        val doneState = TunerUiState(
            tuning = tuning,
            reading = TunerReading(),
            done = List(tuning.strings) { true },
            selected = 0,
            lockCount = 6,
            history = FloatArray(0),
            settings = TunerSettings(),
            customTunings = emptyList(),
            loaded = true,
        )

        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TunerTheme(doneState.settings.theme) {
                    TunerScreen(
                        state = doneState,
                        mic = MicAccess.Granted,
                        onAction = { action ->
                            if (action is TunerUiAction.TuneAgain) tuneAgainTapped = true
                        },
                        onRequestMic = {},
                        onOpenSystemSettings = {},
                    )
                }
            }
        }

        // Advance past the 400ms show delay + 300ms AnimatedVisibility fadeIn
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText(tuneAgainText).assertIsDisplayed()
        compose.onNodeWithText(doneTitleText).assertIsDisplayed()
        val liveNodes = compose.onAllNodes(
            SemanticsMatcher("has liveRegion") { node ->
                SemanticsProperties.LiveRegion in node.config
            },
        ).fetchSemanticsNodes()
        assertTrue("Expected liveRegion semantics on meter and DoneBanner", liveNodes.size >= 2)

        // Headstock pegs keep string accessibility labels in RTL
        compose.onNodeWithContentDescription(string6DoneCd).assertExists()

        compose.onNodeWithText(tuneAgainText).performClick()
        compose.mainClock.advanceTimeByFrame()
        assertTrue(tuneAgainTapped)
    }
}
