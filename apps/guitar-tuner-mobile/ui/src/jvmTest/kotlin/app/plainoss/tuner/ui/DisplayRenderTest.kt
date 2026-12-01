package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tunings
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
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders each display with a live reading into build/screens/ for visual review
 * (`./gradlew :ui:jvmTest`), and fails if any render is blank.
 */
class DisplayRenderTest {
    private val out = File(System.getProperty("tuner.screensDir") ?: "build/screens").apply { mkdirs() }

    private fun model(cents: Double, state: PitchState) = DisplayModel(
        reading = TunerReading(true, -20f, 1, 45, cents, 110.0 * Math.pow(2.0, cents / 1200), 45, state),
        hint = if (cents < 0) "Tune up ↑" else "Tune down ↓",
        description = "A2",
        toleranceCents = 3,
        naming = NoteNaming.English,
        history = FloatArray(200) { i -> (cents * (1 - i / 200f) + 6 * sin(i / 9.0)).toFloat() },
    )

    private fun render(name: String, theme: ThemeChoice, width: Int = 412, content: @Composable ColumnScope.() -> Unit) {
        ImageComposeScene(width = width * 2, height = 560 * 2, density = Density(2f)) {
            TunerTheme(theme) {
                Column(Modifier.fillMaxSize().background(LocalTunerColors.current.background)) { content() }
            }
        }.use { scene ->
            scene.render(0)
            val image = scene.render(1_000_000_000L)
            val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "$name rendered almost nothing")
        }
    }

    @Test
    fun rendersEveryDisplay() {
        val flat = model(-18.0, PitchState.Flat)
        val tuned = model(1.2, PitchState.InTune)
        render("dial-flat-dark", ThemeChoice.Dark) { DialDisplay(flat, Modifier.fillMaxWidth().weight(1f)) }
        render("dial-tuned-light", ThemeChoice.Light) { DialDisplay(tuned, Modifier.fillMaxWidth().weight(1f)) }
        render("strobe-sharp-dark", ThemeChoice.Dark) { StrobeDisplay(model(9.0, PitchState.Sharp), Modifier.fillMaxWidth().weight(1f)) }
        render("field-flat-black", ThemeChoice.Black) { FieldDisplay(flat, Modifier.fillMaxWidth().weight(1f)) }
        render("trace-dark", ThemeChoice.Dark) { TraceDisplay(flat, Modifier.fillMaxWidth().weight(1f)) }
        // The longest translated hints must stay readable in their fixed two-line slot.
        val ta = "கேட்பது: A2, இந்த ட்யூனிங்கின் எந்தக் கம்பிக்கும் அருகில் இல்லை. நீங்கள் ட்யூன் செய்யும் கம்பியைத் தட்டுங்கள்."
        val de = "Höre A2, keine Saite dieser Stimmung liegt nah. Tippe auf die Saite, die du stimmst."
        render("dial-long-hint-ta", ThemeChoice.Dark, width = 360) { DialDisplay(flat.copy(hint = ta), Modifier.fillMaxWidth().weight(1f)) }
        render("field-long-hint-de", ThemeChoice.Dark, width = 360) { FieldDisplay(flat.copy(hint = de), Modifier.fillMaxWidth().weight(1f)) }
        render("headstock-dark", ThemeChoice.Dark) {
            Headstock(Tunings.default, NoteNaming.English, active = 2, done = listOf(true, true, false, false, false, false),
                leftHanded = false, onSelect = {}, onPlay = {})
        }
    }
}
