package app.plainoss.tuner.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.DisplayStyle
import app.plainoss.tuner.state.InMemorySettingsStore
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.Locale
import kotlin.math.sin
import kotlin.test.Test

/**
 * Renders store screenshots of the real app driven through the real pitch engine by synthetic
 * strings. Opt-in: `./gradlew :sharedUi:jvmTest -Ptuner.storeShots=true --tests '*StoreScreenshot*'`
 * writes 1080 × 2400 PNGs to build/store/ for tools/store-artwork/tuner-cards.py.
 */
class StoreScreenshotTest {
    private val enabled = System.getProperty("tuner.storeShots") == "true"
    private val out = File(System.getProperty("tuner.screensDir") ?: "build/screens", "../store").canonicalFile.apply { mkdirs() }

    /** Plays each (MIDI note + cents, seconds) step in real time; the last step repeats forever. */
    private class Script(val steps: List<Pair<Double, Double>>) : AudioInput {
        override val sampleRate = 48000
        override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
            var phase = 0.0
            var i = 0
            while (true) {
                val (midi, seconds) = steps[minOf(i, steps.lastIndex)]
                val hz = Pitches.hz(midi)
                repeat((seconds * sampleRate / chunkSize).toInt().coerceAtLeast(1)) {
                    emit(FloatArray(chunkSize) { (0.4 * sin(phase).also { phase += 2 * Math.PI * hz / sampleRate }).toFloat() })
                    delay(chunkSize * 1000L / sampleRate)
                }
                // A short gap between strings, like lifting the finger before the next pluck.
                if (i < steps.lastIndex) repeat(6) { emit(FloatArray(chunkSize)); delay(chunkSize * 1000L / sampleRate) }
                i++
            }
        }
    }

    private object Silent : TonePlayer {
        override val sampleRate = 48000
        override fun play(samples: FloatArray) {}
        override fun stop() {}
    }

    private fun shot(name: String, settings: TunerSettings, script: List<Pair<Double, Double>>, seconds: Double, screen: Screen = Screen.Tuner) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TunerController(Script(script), Silent, InMemorySettingsStore(settings), scope)
        try {
            ImageComposeScene(1080, 2400, Density(2.75f)) {
                val nav = rememberTunerNav()
                LaunchedEffect(Unit) { if (screen != Screen.Tuner) nav.open(screen) }
                TunerApp(controller, MicAccess.Granted, foreground = true, nav = nav, onRequestMic = {}, onOpenSystemSettings = {})
            }.use { scene ->
                val start = System.nanoTime()
                var t = 0L
                while (System.nanoTime() - start < (seconds * 1e9).toLong()) {
                    scene.render(t)
                    Thread.sleep(16)
                    t += 16_000_000L
                }
                val image = scene.render(t)
                File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun storeScreenshots() {
        if (!enabled) return
        Locale.setDefault(Locale.US)
        val base = TunerSettings(onboarded = true, theme = ThemeChoice.Dark)
        // Low E and A locked, D still a little flat.
        shot("01-dial", base, listOf(40.0 to 1.4, 45.0 to 1.4, 50.0 - 0.14 to 1.0), seconds = 5.5)
        shot("02-strobe", base.copy(style = DisplayStyle.Strobe, toleranceCents = 1), listOf(55.0 + 0.004 to 1.0), seconds = 2.5)
        shot("03-field", base.copy(style = DisplayStyle.Field, theme = ThemeChoice.Black), listOf(55.0 + 0.21 to 1.0), seconds = 2.5)
        shot("04-trace", base.copy(style = DisplayStyle.Trace, mode = DetectMode.Pick), listOf(40.0 - 0.3 to 0.6, 40.0 - 0.15 to 0.6, 40.0 - 0.05 to 0.6, 40.0 to 1.0), seconds = 3.6)
        shot("05-dropd", base.copy(tuningId = "dropd", mode = DetectMode.Pick), listOf(40.0 to 1.0), seconds = 2.5)
        shot("06-settings", base, listOf(0.0 to 1.0), seconds = 1.5, screen = Screen.Settings)
        // Review-only renders (not store cards): a retune far from every string, and the done banner.
        shot("x-unmatched", base.copy(tuningId = "dropc"), listOf(40.0 to 1.0), seconds = 2.0)
        shot("x-done", base.copy(style = DisplayStyle.Field), Tunings.default.notes.map { it.toDouble() to 1.0 } + (0.0 to 1.0), seconds = 8.0)
    }
}
