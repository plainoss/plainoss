package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.state.PitchState
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerReading
import app.plainoss.tuner.ui.display.DialDisplay
import app.plainoss.tuner.ui.display.DisplayModel
import app.plainoss.tuner.ui.display.FieldDisplay
import app.plainoss.tuner.ui.display.StrobeDisplay
import app.plainoss.tuner.ui.display.TraceDisplay
import app.plainoss.tuner.ui.theme.LocalTunerColors
import app.plainoss.tuner.ui.theme.TunerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * While tuning, the hint changes all the time ("Tune up", "Almost", a two-line warning in
 * German). The display height/top above it must not jump when the hint changes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xxhdpi")
class LayoutStabilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val flat = TunerReading(true, -20f, 1, 45, -18.0, 108.9, 45, PitchState.Flat)
    private val inTune = TunerReading(true, -20f, 1, 45, 2.0, 110.1, 45, PitchState.InTune)

    private fun assertStable(reading: TunerReading = flat, display: @Composable (DisplayModel, Modifier) -> Unit) {
        var hint by mutableStateOf("")
        var topY = Float.NaN
        var bottomY = Float.NaN
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val model = DisplayModel(
                reading = reading,
                hint = hint,
                strobeHint = hint,
                description = "A2",
                toleranceCents = 3,
                naming = NoteNaming.English,
                history = FloatArray(200) { reading.cents.toFloat() },
            )
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    display(
                        model,
                        Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { coords ->
                            topY = coords.positionInRoot().y
                            bottomY = topY + coords.size.height
                        },
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(64)
        val emptyTop = topY
        val emptyBottom = bottomY

        hint = "Tune up ↑"
        composeRule.mainClock.advanceTimeBy(64)
        assertEquals(emptyTop, topY, 0.5f)
        assertEquals(emptyBottom, bottomY, 0.5f)

        hint = "Too loud or too noisy to read the string, move the phone closer"
        composeRule.mainClock.advanceTimeBy(64)
        assertEquals(emptyTop, topY, 0.5f)
        assertEquals(emptyBottom, bottomY, 0.5f)
    }

    @Test fun dialStaysPut() = assertStable { m, mod -> DialDisplay(m, mod) }
    @Test fun strobeStaysPut() = assertStable(inTune) { m, mod -> StrobeDisplay(m, mod) }
    @Test fun fieldStaysPut() = assertStable { m, mod -> FieldDisplay(m, mod) }
    @Test fun traceStaysPut() = assertStable { m, mod -> TraceDisplay(m, mod) }
}
