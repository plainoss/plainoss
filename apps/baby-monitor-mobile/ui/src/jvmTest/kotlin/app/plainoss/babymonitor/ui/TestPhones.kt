package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.testkit.FakePlatform
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.pairPhones
import kotlinx.coroutines.test.TestScope

/** Native views stand-ins for host renders. */
object FakeViews : PlatformViews {
    @Composable
    override fun VideoView(handle: Any?, modifier: Modifier) {
        Box(modifier.background(Brush.radialGradient(listOf(Color(0xFF6B6F86), Color(0xFF15161F)))), contentAlignment = Alignment.Center) {
            Box(Modifier.size(120.dp, 60.dp).background(Color(0xFFB9BCD0)))
        }
    }

    @Composable
    override fun QrScanner(onResult: (String) -> Unit, modifier: Modifier) {
        Box(modifier.background(Color(0xFF2A2C38)), contentAlignment = Alignment.Center) { Text("camera", color = Color.Gray) }
    }
}

/** A drawn night-vision view of a sleeping baby, standing in for the live video in store screenshots. */
object NurseryCamViews : PlatformViews {
    @Composable
    override fun VideoView(handle: Any?, modifier: Modifier) {
        androidx.compose.foundation.Canvas(modifier.background(Color(0xFF0C110E))) {
            val w = size.width
            val h = size.height
            fun c(v: Float) = Color(0.62f * v, 0.80f * v, 0.66f * v)
            drawRect(Brush.radialGradient(listOf(c(0.42f), c(0.08f)), center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.62f), radius = h))
            // Mattress and blanket.
            drawRoundRect(c(0.30f), androidx.compose.ui.geometry.Offset(w * 0.12f, h * 0.48f), androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.42f), androidx.compose.ui.geometry.CornerRadius(28f))
            drawOval(c(0.58f), androidx.compose.ui.geometry.Offset(w * 0.36f, h * 0.53f), androidx.compose.ui.geometry.Size(w * 0.42f, h * 0.27f))
            // Head, hair and a little hand.
            drawCircle(c(0.72f), radius = h * 0.095f, center = androidx.compose.ui.geometry.Offset(w * 0.29f, h * 0.63f))
            drawArc(c(0.36f), 180f, 180f, true, androidx.compose.ui.geometry.Offset(w * 0.29f - h * 0.09f, h * 0.53f), androidx.compose.ui.geometry.Size(h * 0.18f, h * 0.1f))
            drawOval(c(0.66f), androidx.compose.ui.geometry.Offset(w * 0.37f, h * 0.56f), androidx.compose.ui.geometry.Size(h * 0.07f, h * 0.05f))
            // Crib bars in front.
            val bars = 11
            for (i in 0..bars) {
                val x = w * 0.06f + i * (w * 0.88f / bars)
                drawRect(c(0.20f), androidx.compose.ui.geometry.Offset(x - 4f, h * 0.22f), androidx.compose.ui.geometry.Size(8f, h))
            }
            drawRect(c(0.20f), androidx.compose.ui.geometry.Offset(w * 0.04f, h * 0.22f), androidx.compose.ui.geometry.Size(w * 0.92f, 10f))
            // Sensor grain.
            val r = kotlin.random.Random(3)
            repeat(900) { drawRect(Color.White.copy(alpha = r.nextFloat() * 0.07f), androidx.compose.ui.geometry.Offset(r.nextFloat() * w, r.nextFloat() * h), androidx.compose.ui.geometry.Size(3f, 3f)) }
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x99000000)), radius = w * 0.75f, center = androidx.compose.ui.geometry.Offset(w / 2, h / 2)))
        }
    }

    @Composable
    override fun QrScanner(onResult: (String) -> Unit, modifier: Modifier) = FakeViews.QrScanner(onResult, modifier)
}

/** A 412×891 dp phone at 2.625× (a Pixel-sized screen). */
@Composable
fun Phone(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDensity provides Density(2.625f)) { content() }

/** Two phones on the fake server, driven by a virtual clock. */
class Phones {
    val test = TestScope()
    val s = Scenario(test)
    fun step(ms: Long = 0) {
        test.testScheduler.advanceTimeBy(ms)
        test.testScheduler.runCurrent()
    }
    fun pairAndStart(name: String = "Mila") {
        pair(s.nursery, name)
        s.nursery.startNursery(); s.parent.startParent(s.room)
        step(1_500)
    }

    /** Pairs the parent phone with [baby]'s room (QR code, then Allow on the baby phone); returns the room. */
    fun pair(baby: AppController, name: String = "Mila"): String =
        pairPhones(test.backgroundScope, ::step, baby, s.parent, name).roomId

    /** One more phone on the same server, e.g. a second baby phone. */
    fun phone(name: String) = AppController(
        test.backgroundScope, FakePlatform(s.clock, s.hub, name, test.backgroundScope), s.server.baseUrl, keepCallInBackground = false, ws = s.server, backend = s.server.backend,
    )
    fun feed(pcm: ShortArray) {
        val chunk = 1_600
        var i = 0
        while (i < pcm.size) {
            val end = minOf(pcm.size, i + chunk)
            s.nurseryPlatform.media.feed(pcm.copyOfRange(i, end))
            step(100)
            i = end
        }
    }
}
