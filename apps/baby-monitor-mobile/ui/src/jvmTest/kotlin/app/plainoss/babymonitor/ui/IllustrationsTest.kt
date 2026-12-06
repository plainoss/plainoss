package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.NurseryStop
import app.plainoss.babymonitor.session.ParentStopped
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentUi
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Renders the baby and the phone-link illustrations, and the "not connected" screens, to build/screens for review. */
@OptIn(ExperimentalTestApi::class)
class IllustrationsTest {
    private val dir = File(System.getProperty("bm.screensDir") ?: "build/screens").apply { mkdirs() }

    @Test
    fun babyAndLinkStates() = runDesktopComposeUiTest(1500, 1100) {
        mainClock.autoAdvance = false
        setContent {
            Phone {
                for (theme in listOf(Moonlight)) BmTheme(theme) {
                    Column(Modifier.background(Bm.c.bg)) {
                        Row {
                            for ((state, level) in listOf(SessionState.QUIET to 0.05f, SessionState.STIRRING to 0.4f, SessionState.ALERT to 0.9f)) {
                                BabyIllustration(state, level, Modifier.size(180.dp))
                            }
                        }
                        Row {
                            for ((look, tint) in listOf(ConnLook.CHECKING to Bm.c.warn, ConnLook.ASLEEP to Bm.c.muted, ConnLook.OFFLINE to Bm.c.warn)) {
                                ConnIllustration(look, tint, Modifier.size(180.dp, 125.dp))
                            }
                        }
                        Row {
                            for (look in listOf(ConnLook.DROPPED, ConnLook.LOST)) ConnIllustration(look, Bm.c.alert, Modifier.size(180.dp, 125.dp))
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeBy(1300)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "50-illustrations.png"))
    }

    @Test
    fun nightTheme() = runDesktopComposeUiTest(1500, 600) {
        mainClock.autoAdvance = false
        setContent {
            Phone {
                BmTheme(Horizon) {
                    Row(Modifier.background(Bm.c.bg)) {
                        for (state in SessionState.entries) BabyIllustration(state, 0.3f, Modifier.size(180.dp))
                    }
                }
            }
        }
        mainClock.advanceTimeBy(1300)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "51-illustrations-night.png"))
    }

    /** One screen per state while no sound arrives (design "decide fast, distinct looks"), by day and at night. */
    @Test
    fun stateScreens() {
        val now = 1_796_247_600_000L + 3 * 3_600_000L
        val cases = listOf(
            "52-checking" to ParentUi(conn = ParentConn.Checking),
            "53-off" to ParentUi(conn = ParentConn.Off(since = now - 47 * 60_000L)),
            "54-stopped" to ParentUi(conn = ParentConn.Stopped(at = now - 60_000L)),
            "54a-unreachable" to ParentUi(conn = ParentConn.Unreachable(since = now - 3 * 60_000L)),
            "54b-this-phone-offline" to ParentUi(conn = ParentConn.ThisPhoneOffline(), networkUp = false),
            "54c-dropped" to ParentUi(conn = ParentConn.Dropped(since = now - 8_000L), everConnected = true),
            "54d-lost" to ParentUi(conn = ParentConn.Lost(since = now - 4 * 60_000L), everConnected = true),
            "54e-unpaired" to ParentUi(conn = ParentConn.Unpaired, unpaired = true),
        )
        for (night in listOf(false, true)) for ((name, ui) in cases) runDesktopComposeUiTest(1080, 2340) {
            mainClock.autoAdvance = false
            setContent {
                Phone {
                    BmTheme(if (night) Horizon else Moonlight) {
                        Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
                            ParentStateScreen(
                                ui.conn, ui, now, "Mila", "Old Pixel", onSettings = {}, onStop = {}, onMoon = {}, onPauseAlarm = {}, onPairAgain = {},
                                onSwitch = if (name == "53-off") ({}) else null,
                            )
                        }
                    }
                }
            }
            mainClock.advanceTimeBy(900)
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name${if (night) "-night" else ""}.png"))
        }
    }

    @Test
    fun lightCard() = runDesktopComposeUiTest(1080, 2340) {
        mainClock.autoAdvance = false
        setContent {
            Phone {
                BmTheme(Moonlight) {
                    Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
                        LightSheet(app.plainoss.babymonitor.session.NightLight(0.25f), hasTorch = true, onChange = {}, onClose = {})
                    }
                }
            }
        }
        mainClock.advanceTimeBy(500)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "55-light-card.png"))
    }

    /** The offer after Stop on a parent phone, in each of its states (offer, stopping, stopped, unreachable). */
    @Test
    fun stopOfferStates() = runDesktopComposeUiTest(1080, 1500) {
        mainClock.autoAdvance = false
        val now = 1_000_000L
        setContent {
            Phone {
                // Day and night colours side by side.
                Row(Modifier.fillMaxSize()) {
                    for (colors in listOf(Moonlight, Horizon)) {
                        BmTheme(colors) {
                            Column(
                                Modifier.weight(1f).fillMaxHeight().background(Bm.c.bg).padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                for (nursery in NurseryStop.entries) {
                                    // The offer with 5 of its 8 seconds left.
                                    StopOffer(ParentStopped("room", now + 5_000, nursery), "Old Pixel", { now }, onStopToo = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "55-stop-offer.png"))
    }
}
