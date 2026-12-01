package app.plainoss.tuner

import android.Manifest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.plainoss.tuner.audio.AndroidTonePlayer
import app.plainoss.tuner.data.DataStoreSettingsStore
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Smoke tests on a device: the app starts, navigates, persists settings and plays tones. */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule(order = 0)
    val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun skipWelcome() {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Start tuning")).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodes(hasText("Auto")).fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodes(hasText("Start tuning")).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Start tuning").performClick()
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Auto")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun opensTunerAndSettings() {
        skipWelcome()
        compose.onNodeWithText("Pick string").assertExists()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Reference pitch").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Reference tones").performClick()
        compose.onNodeWithText("Tap a string to hear its note, then match it by ear.").assertExists()
    }

    @Test
    fun settingsAndCustomTuningsPersist() = runBlocking {
        val store = DataStoreSettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = store.settings.first()
        val beforeCustom = store.customTunings.first()
        try {
            val s = TunerSettings(a4 = 442, style = DisplayStyle.Trace, onboarded = true)
            val t = Tuning("ctest", "Test | tuning", Instrument.Guitar, listOf(36, 43, 48, 55, 60, 64), custom = true)
            store.saveSettings(s)
            store.saveCustomTunings(listOf(t))
            assertEquals(s, store.settings.first())
            assertEquals(listOf(t.notes), store.customTunings.first().map { it.notes })
        } finally {
            store.saveSettings(before)
            store.saveCustomTunings(beforeCustom)
        }
    }

    /** Must never throw, also where audio output is unavailable (the emulator without audio). */
    @Test
    fun tonePlayerPlaysAndStops() {
        val player = AndroidTonePlayer()
        player.play(ToneSynth.pluck(110.0, player.sampleRate, 0.3))
        player.play(ToneSynth.sine(440.0, player.sampleRate, 0.3))
        player.stop()
    }
}
