package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.PitchState
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerReading
import app.plainoss.tuner.state.TunerSettings
import app.plainoss.tuner.state.TunerUiState
import app.plainoss.tuner.ui.display.DialDisplay
import app.plainoss.tuner.ui.display.DisplayModel
import app.plainoss.tuner.ui.display.FieldDisplay
import app.plainoss.tuner.ui.display.StrobeDisplay
import app.plainoss.tuner.ui.display.TraceDisplay
import app.plainoss.tuner.ui.theme.LocalTunerColors
import app.plainoss.tuner.ui.theme.TunerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.pow
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
class DisplayRoborazziTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun model(cents: Double, state: PitchState) = DisplayModel(
        reading = TunerReading(true, -20f, 1, 45, cents, 110.0 * 2.0.pow(cents / 1200.0), 45, state),
        hint = if (cents < 0) "Tune up ↑" else "Tune down ↓",
        strobeHint = if (cents < 0) "Stripes drift left · tune up" else "Stripes drift right · tune down",
        description = "A2",
        toleranceCents = 3,
        naming = NoteNaming.English,
        history = FloatArray(200) { i -> (cents * (1 - i / 200f) + 6 * sin(i / 9.0)).toFloat() },
    )

    @Test
    fun captureDialFlatDark() {
        val m = model(-18.0, PitchState.Flat)
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    DialDisplay(m, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureDialTunedLight() {
        val m = model(1.2, PitchState.InTune)
        composeRule.setContent {
            TunerTheme(ThemeChoice.Light) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    DialDisplay(m, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureStrobeSharpDark() {
        val m = model(9.0, PitchState.Sharp)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    StrobeDisplay(m, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(250)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureFieldFlatBlack() {
        val m = model(-18.0, PitchState.Flat)
        composeRule.setContent {
            TunerTheme(ThemeChoice.Black) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    FieldDisplay(m, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTraceDark() {
        val m = model(-12.0, PitchState.Flat)
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    TraceDisplay(m, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTunerScreenDarkAndRtl() {
        val state = TunerUiState(
            tuning = Tunings.default,
            reading = TunerReading(true, -22f, 1, 45, -14.0, 109.1, 45, PitchState.Flat),
            done = listOf(true, false, false, false, false, false),
            settings = TunerSettings(onboarded = true, theme = ThemeChoice.Dark, mode = DetectMode.Auto, style = DisplayStyle.Dial),
            loaded = true,
        )
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    TunerScreen(
                        state = state,
                        mic = MicAccess.Granted,
                        onAction = {},
                        onRequestMic = {},
                        onOpenSystemSettings = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTunerScreenRtlLight() {
        val state = TunerUiState(
            tuning = Tunings.default,
            reading = TunerReading(true, -22f, 2, 50, 1.5, 146.9, 50, PitchState.InTune),
            done = listOf(true, true, true, false, false, false),
            settings = TunerSettings(onboarded = true, theme = ThemeChoice.Light, mode = DetectMode.Auto, style = DisplayStyle.Dial),
            loaded = true,
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TunerTheme(ThemeChoice.Light) {
                    Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                        TunerScreen(
                            state = state,
                            mic = MicAccess.Granted,
                            onAction = {},
                            onRequestMic = {},
                            onOpenSystemSettings = {},
                        )
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureSettingsAndReferenceScreens() {
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    SettingsScreen(settings = TunerSettings(onboarded = true), onAction = {}, onBack = {})
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTunerScreenMicPromptAndA4Dark() {
        val bass5 = Tunings.find("bass5") ?: Tunings.default
        val state = TunerUiState(
            tuning = bass5,
            reading = TunerReading(false, -120f, 0, bass5.notes[0], 0.0, null, null, PitchState.Idle),
            done = listOf(true, false, true, false, false),
            settings = TunerSettings(a4 = 432, tuningId = bass5.id, theme = ThemeChoice.Dark, mode = DetectMode.Pick, style = DisplayStyle.Dial),
            loaded = true,
        )
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    TunerScreen(
                        state = state,
                        mic = MicAccess.CanAsk,
                        onAction = {},
                        onRequestMic = {},
                        onOpenSystemSettings = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureReferenceScreenDark() {
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    ReferenceScreen(
                        tuning = Tunings.default,
                        naming = NoteNaming.English,
                        onPlay = {},
                        showUseMic = true,
                        onUseMic = {},
                        onBack = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureCustomTuningScreenDark() {
        composeRule.setContent {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    CustomTuningScreen(
                        base = Tunings.default,
                        naming = NoteNaming.English,
                        onPlay = {},
                        onSave = {},
                        onBack = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }
}
