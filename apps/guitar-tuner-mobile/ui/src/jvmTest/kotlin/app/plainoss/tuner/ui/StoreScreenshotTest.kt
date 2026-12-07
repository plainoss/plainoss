package app.plainoss.tuner.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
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
import kotlin.test.Test

/**
 * Renders store screenshots of the real app driven through the real pitch engine by synthetic
 * strings, in every Play listing locale. Opt-in:
 *
 *     ./gradlew :ui:jvmTest -Ptuner.storeShots=true --tests '*StoreScreenshot*'
 *
 * writes 1080 × 2400 PNGs to build/store/<play-locale>/ for tools/store-artwork/tuner-cards.py.
 * `-Ptuner.storeLocales=de-DE,ar` renders only those locales (comma-separated Play locale names).
 *
 * Each shot runs one controller and renders a batch of locales from it (6 scenes, or
 * `-Ptuner.storeBatch=n`), so they show the same reading; all 23 locales take about two minutes.
 * Compose resources read the JVM default locale whenever they resolve strings, so it is switched
 * to the scene's locale before that scene composes or renders. Arabic and Urdu scenes lay out
 * right to left, as the Android app (supportsRtl) does.
 */
@OptIn(ExperimentalComposeUiApi::class)
class StoreScreenshotTest {
    private val enabled = System.getProperty("tuner.storeShots") == "true"
    private val out = File(System.getProperty("tuner.screensDir") ?: "build/screens", "../store").canonicalFile

    /** Play listing locale (directory under androidApp/src/main/play/listings) → composeResources qualifier. */
    private class StoreLocale(val play: String, language: String, region: String = "") {
        val locale: Locale = Locale.Builder().setLanguage(language).setRegion(region).build()
        val direction = if (language in setOf("ar", "ur", "fa", "he")) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

    private val allLocales = listOf(
        StoreLocale("en-US", "en"), StoreLocale("ar", "ar"), StoreLocale("bn-BD", "bn"), StoreLocale("de-DE", "de"),
        StoreLocale("es-419", "es"), StoreLocale("es-ES", "es"), StoreLocale("fr-FR", "fr"), StoreLocale("hi-IN", "hi"),
        // composeResources follows Android's legacy "in" code for Indonesian (see build.gradle.kts).
        StoreLocale("id", "in"), StoreLocale("it-IT", "it"), StoreLocale("ja-JP", "ja"), StoreLocale("ko-KR", "ko"),
        StoreLocale("mr-IN", "mr"), StoreLocale("pt-BR", "pt"), StoreLocale("pt-PT", "pt"), StoreLocale("ru-RU", "ru"),
        StoreLocale("ta-IN", "ta"), StoreLocale("te-IN", "te"), StoreLocale("tr-TR", "tr"), StoreLocale("ur", "ur"),
        StoreLocale("vi", "vi"), StoreLocale("zh-CN", "zh", "CN"), StoreLocale("zh-TW", "zh", "TW"),
    )

    private val locales = System.getProperty("tuner.storeLocales").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        .let { wanted ->
            if (wanted.isEmpty()) allLocales
            else wanted.map { w -> allLocales.firstOrNull { it.play == w } ?: error("Unknown store locale $w; known: ${allLocales.joinToString { it.play }}") }
        }

    /** Locales rendered side by side from one controller; more is faster but shifts the captured moment. */
    private val batch = System.getProperty("tuner.storeBatch")?.toIntOrNull() ?: 6

    /** Plays each (MIDI note + cents, seconds) step as a plucked string in real time; the last step repeats forever. */
    private class Script(val steps: List<Pair<Double, Double>>) : AudioInput {
        override val sampleRate = 48000
        override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
            var i = 0
            while (true) {
                val (midi, seconds) = steps[minOf(i, steps.lastIndex)]
                val chunks = (seconds * sampleRate / chunkSize).toInt().coerceAtLeast(1)
                val pluck = ToneSynth.pluck(Pitches.hz(midi), sampleRate, (chunks * chunkSize).toDouble() / sampleRate)
                repeat(chunks) {
                    emit(FloatArray(chunkSize) { k -> pluck.getOrElse(it * chunkSize + k) { 0f } })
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
        for (group in locales.chunked(batch)) shot(group, name, settings, script, seconds, screen)
    }

    private fun shot(group: List<StoreLocale>, name: String, settings: TunerSettings, script: List<Pair<Double, Double>>, seconds: Double, screen: Screen) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TunerController(Script(script), Silent, InMemorySettingsStore(settings), scope)
        val scenes = group.map { locale ->
            Locale.setDefault(locale.locale)
            locale to ImageComposeScene(1080, 2400, Density(2.75f), locale.direction) {
                CompositionLocalProvider(LocalLayoutDirection provides locale.direction) {
                    val nav = rememberTunerNav()
                    LaunchedEffect(Unit) { if (screen != Screen.Tuner) nav.open(screen) }
                    TunerApp(controller, MicAccess.Granted, foreground = true, nav = nav, onRequestMic = {}, onOpenSystemSettings = {})
                }
            }
        }
        fun renderAll(t: Long) = scenes.map { (locale, scene) -> Locale.setDefault(locale.locale); scene.render(t) }
        try {
            // Scene time follows the wall clock, so animations keep pace with the audio. Each scene
            // is captured in the first frame after [seconds], as when one locale rendered alone.
            val start = System.nanoTime()
            val end = start + (seconds * 1e9).toLong()
            var frames = 0
            while (System.nanoTime() < end) {
                renderAll(System.nanoTime() - start)
                frames++
                Thread.sleep(16)
            }
            println("store shot $name ${group.joinToString { it.play }}: ${(seconds * 1000 / frames).toInt()} ms per frame")
            renderAll(System.nanoTime() - start).zip(scenes).forEach { (image, scene) ->
                File(out, scene.first.play).apply { mkdirs() }.resolve("$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally {
            scenes.forEach { (_, scene) -> scene.close() }
            scope.cancel()
            Locale.setDefault(Locale.US)
        }
    }

    @Test
    fun storeScreenshots() {
        if (!enabled) return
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
