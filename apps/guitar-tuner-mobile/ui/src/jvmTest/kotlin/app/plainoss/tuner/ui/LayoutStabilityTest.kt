package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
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
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * While tuning, the hint changes all the time ("Tune up", "Almost", a two-line warning in
 * German). The note, gauge and readout above it must not move when it does.
 */
class LayoutStabilityTest {
    private val flat = TunerReading(true, -20f, 1, 45, -18.0, 108.9, 45, PitchState.Flat)

    // The strobe shows its own stripe hints while off pitch, and the shared hint once in tune.
    private val inTune = TunerReading(true, -20f, 1, 45, 2.0, 110.1, 45, PitchState.InTune)

    private fun pixels(display: @Composable (DisplayModel, Modifier) -> Unit, reading: TunerReading, hint: String): Array<IntArray> {
        val model = DisplayModel(reading, hint, "A2", 3, NoteNaming.English, FloatArray(200) { reading.cents.toFloat() })
        // A narrow phone (360 dp) so long hints really wrap.
        return ImageComposeScene(width = 360 * 3, height = 640 * 3, density = Density(3f)) {
            TunerTheme(ThemeChoice.Dark) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) {
                    display(model, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }.use { scene ->
            scene.render(0)
            rows(scene.render(1_000_000_000L))
        }
    }

    private fun rows(image: Image): Array<IntArray> {
        val bitmap = Bitmap.makeFromImage(image)
        return Array(image.height) { y -> IntArray(image.width) { x -> bitmap.getColor(x, y) } }
    }

    private fun firstDifferentRow(a: Array<IntArray>, b: Array<IntArray>) = a.indices.first { !a[it].contentEquals(b[it]) }

    private fun assertStable(name: String, reading: TunerReading = flat, display: @Composable (DisplayModel, Modifier) -> Unit) {
        val empty = pixels(display, reading, "")
        val short = pixels(display, reading, "Tune up ↑")
        val long = pixels(display, reading, "Too loud or too noisy to read the string, move the phone closer")
        val hintTop = firstDifferentRow(empty, short)
        val changed = firstDifferentRow(short, long)
        // Taller glyphs may start a few pixels higher inside the same slot; a layout jump moves
        // everything by half a line (12 dp, 36 px here).
        assertTrue(changed >= hintTop - 3 * 3, "$name: a longer hint moved content at row $changed, above the hint at row $hintTop")
    }

    @Test fun dialStaysPut() = assertStable("dial") { m, mod -> DialDisplay(m, mod) }
    @Test fun strobeStaysPut() = assertStable("strobe", inTune) { m, mod -> StrobeDisplay(m, mod) }
    @Test fun fieldStaysPut() = assertStable("field") { m, mod -> FieldDisplay(m, mod) }
    @Test fun traceStaysPut() = assertStable("trace") { m, mod -> TraceDisplay(m, mod) }
}
