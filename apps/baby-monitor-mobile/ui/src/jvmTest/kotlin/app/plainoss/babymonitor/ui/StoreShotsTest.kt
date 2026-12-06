package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.testkit.Sounds
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Play Store phone screenshots (1080×1920): a caption over the real screen, rendered from engine states.
 * Runs for real only with -Pbm.storeShots=true; then it writes into androidApp/src/main/play/listings.
 * -Pbm.storeLocales=de-DE,ar limits the locales.
 */
@OptIn(ExperimentalTestApi::class)
class StoreShotsTest {
    private val enabled = System.getProperty("bm.storeShots") == "true"
    private val listings = File(System.getProperty("bm.listingsDir") ?: "../androidApp/src/main/play/listings")

    /** Play listing locale → resource locale. */
    private val locales = linkedMapOf(
        "en-US" to "en", "ar" to "ar", "bn-BD" to "bn", "de-DE" to "de", "es-419" to "es", "es-ES" to "es",
        "fr-FR" to "fr", "hi-IN" to "hi", "id" to "in", "it-IT" to "it", "ja-JP" to "ja", "ko-KR" to "ko",
        "mr-IN" to "mr", "pt-BR" to "pt", "pt-PT" to "pt", "ru-RU" to "ru", "ta-IN" to "ta", "te-IN" to "te",
        "tr-TR" to "tr", "ur" to "ur", "vi" to "vi", "zh-CN" to "zh-CN", "zh-TW" to "zh-TW",
    )

    private enum class Scene(val caption: StringResource) {
        QUIET(Res.string.shot_quiet), ALERT(Res.string.shot_alert), VIDEO(Res.string.shot_video),
        PAIR(Res.string.shot_pair), WELCOME(Res.string.shot_private),
    }

    @Test
    fun renderStoreScreenshots() {
        if (!enabled) {
            println("Store screenshots skipped; run with -Pbm.storeShots=true")
            return
        }
        val wanted = System.getProperty("bm.storeLocales").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val previous = Locale.getDefault()
        try {
            for ((play, res) in locales) {
                if (wanted.isNotEmpty() && play !in wanted) continue
                Locale.setDefault(Locale.forLanguageTag(res.replace("-r", "-")))
                val out = File(listings, "$play/graphics/phone-screenshots").apply { mkdirs() }
                out.listFiles()?.forEach { it.delete() }
                Scene.entries.forEachIndexed { i, scene -> render(scene, File(out, "${i + 1}.png")) }
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    /** The 512 px store icon and the 1024×500 feature graphic (default listing only). */
    @Test
    fun renderStoreGraphics() {
        if (!enabled) return
        val wanted = System.getProperty("bm.storeLocales").orEmpty()
        if (wanted.isNotEmpty() && "en-US" !in wanted) return
        val base = File(listings, "en-US/graphics")
        File(base, "icon").mkdirs()
        File(base, "feature-graphic").mkdirs()
        runDesktopComposeUiTest(512, 512) {
            setContent { AppIconArt(Modifier.fillMaxSize()) }
            waitForIdle()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(base, "icon/icon.png"))
        }
        runDesktopComposeUiTest(1024, 500) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF262864), Color(0xFF14152E), Color(0xFF0E0F22)))) ) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIconArt(Modifier.size(250.dp).clip(RoundedCornerShape(56.dp)))
                            Spacer(Modifier.size(48.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text("Baby Monitor", color = Color(0xFFF2EDE4), fontSize = 64.sp, fontWeight = FontWeight.Bold)
                                Text("Two phones. One quiet night.", color = Color(0xFFF4B968), fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                                Text("Free · No account · Nothing recorded", color = Color(0xFFA6A3C2), fontSize = 24.sp)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(base, "feature-graphic/feature-graphic.png"))
        }
    }

    /** The launcher icon art (same shapes as the Android adaptive icon), full bleed. */
    @Composable
    private fun AppIconArt(modifier: Modifier) {
        val moon = androidx.compose.ui.graphics.vector.PathParser().parsePathString("M59.41,25.23 A15,15 0 1,0 76.21,44.82 A13,13 0 0,1 59.41,25.23 Z").toPath()
        val stars = listOf(
            "M37,31.5 Q37,35 40.5,35 Q37,35 37,38.5 Q37,35 33.5,35 Q37,35 37,31.5 Z",
            "M46,22.8 Q46,25 48.2,25 Q46,25 46,27.2 Q46,25 43.8,25 Q46,25 46,22.8 Z",
            "M33,48.2 Q33,50 34.8,50 Q33,50 33,51.8 Q33,50 31.2,50 Q33,50 33,48.2 Z",
        ).map { androidx.compose.ui.graphics.vector.PathParser().parsePathString(it).toPath() }
        androidx.compose.foundation.Canvas(modifier.background(Color(0xFF14152E))) {
            val k = size.minDimension / 108f
            scale(k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(moon, Color(0xFFF4B968))
                stars.forEach { drawPath(it, Color(0xFFF4B968)) }
                val rail = Color(0xFFE9E6F7)
                drawRoundRect(rail, androidx.compose.ui.geometry.Offset(29.25f, 63.5f), androidx.compose.ui.geometry.Size(49.5f, 3.5f), androidx.compose.ui.geometry.CornerRadius(1.75f))
                drawRoundRect(rail, androidx.compose.ui.geometry.Offset(29.25f, 76.5f), androidx.compose.ui.geometry.Size(49.5f, 3.5f), androidx.compose.ui.geometry.CornerRadius(1.75f))
                for (x in listOf(29.5f, 75f)) drawRoundRect(rail, androidx.compose.ui.geometry.Offset(x, 60f), androidx.compose.ui.geometry.Size(3.5f, 26f), androidx.compose.ui.geometry.CornerRadius(1.75f))
                for (x in listOf(38f, 44f, 50f, 56f, 62f, 68f)) drawRect(rail, androidx.compose.ui.geometry.Offset(x, 66f), androidx.compose.ui.geometry.Size(2.4f, 11.5f))
            }
        }
    }

    private fun render(scene: Scene, file: File) = runDesktopComposeUiTest(1080, 1920) {
        val p = Phones()
        // Moonlight everywhere in the store; Horizon is shown on the alert shot.
        p.s.parent.updateSettings { it.copy(nightMode = if (scene == Scene.ALERT) "on" else "off") }
        when (scene) {
            Scene.PAIR -> Unit
            Scene.WELCOME -> Unit
            else -> {
                p.pairAndStart()
                p.feed(Sounds.room(4_000))
                if (scene == Scene.ALERT) p.feed(Sounds.cry(4_500))
                if (scene == Scene.VIDEO) {
                    p.s.parent.state.value.parent!!.setWatching(true)
                    p.step(1_100)
                }
            }
        }
        val rtl = Locale.getDefault().language in setOf("ar", "ur", "fa", "he", "iw")
        setContent {
            Phone {
              CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Frame(stringResource(scene.caption)) {
                    when (scene) {
                        Scene.PAIR -> BmTheme(Moonlight) { NurseryPairScreen(p.s.nursery, onPaired = {}, onBack = {}) }
                        else -> BabyMonitorApp(p.s.parent, NurseryCamViews)
                    }
                }
              }
            }
        }
        if (scene == Scene.PAIR) { p.step(); waitForIdle(); p.step() }
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
    }

    @Composable
    private fun Frame(caption: String, content: @Composable () -> Unit) {
        val scale = 0.74f
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF23255A), Color(0xFF14152E), Color(0xFF0E0F22)))),
        ) {
            Column(Modifier.fillMaxSize().padding(top = 34.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Top) {
                Text(
                    caption,
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                    color = Color(0xFFF2EDE4),
                    fontSize = 27.sp,
                    lineHeight = 33.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                // The real screen at phone size, scaled into a rounded "device".
                Box(Modifier.size((412 * scale).dp, (891 * scale).dp), contentAlignment = Alignment.TopCenter) {
                    Box(
                        Modifier
                            .requiredSize(412.dp, 891.dp)
                            .graphicsLayer(scaleX = scale, scaleY = scale)
                            .clip(RoundedCornerShape(44.dp))
                            .border(6.dp, Color(0xFF2B2D58), RoundedCornerShape(44.dp)),
                    ) { content() }
                }
            }
        }
    }
}
