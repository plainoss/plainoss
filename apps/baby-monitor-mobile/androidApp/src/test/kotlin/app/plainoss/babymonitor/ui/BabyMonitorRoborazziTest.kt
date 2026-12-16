package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.session.ParentConn
import app.plainoss.babymonitor.session.ParentUi
import app.plainoss.babymonitor.testkit.Sounds
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
class BabyMonitorRoborazziTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun captureModeAndPairingScreens() {
        val p = Phones()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BabyMonitorApp(p.s.parent, FakeViews)
        }
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onRoot().captureRoboImage()

        composeRule.onNodeWithText("Parent phone").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onRoot().captureRoboImage("src/test/roborazzi/BabyMonitorRoborazziTest.captureModeAndPairingScreens_scan.png")

        composeRule.onNodeWithText("Type the code instead").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onRoot().captureRoboImage("src/test/roborazzi/BabyMonitorRoborazziTest.captureModeAndPairingScreens_code.png")
    }

    @Test
    fun captureNurseryPairScreen() {
        val p = Phones()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BmTheme(Moonlight) {
                NurseryPairScreen(
                    p.s.nursery,
                    onPaired = {},
                    onBack = {},
                    previewLink = "https://babymonitor.plainoss.app/p#r=demo-room-1&k=demo-secret-key&c=123456",
                )
            }
        }
        p.step(200)
        composeRule.mainClock.advanceTimeBy(500)
        p.step(200)
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureParentMonitoringMoonlight() {
        val p = Phones()
        p.s.parent.updateSettings { it.copy(nightMode = "off") }
        p.pairAndStart()
        p.feed(Sounds.room(4_000))
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BabyMonitorApp(p.s.parent, NurseryCamViews)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureParentAlertHorizon() {
        val p = Phones()
        p.s.parent.updateSettings { it.copy(nightMode = "on") }
        p.pairAndStart()
        p.feed(Sounds.room(4_000))
        p.feed(Sounds.cry(4_500))
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BabyMonitorApp(p.s.parent, NurseryCamViews)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureParentVideoWatching() {
        val p = Phones()
        p.s.parent.updateSettings { it.copy(nightMode = "off") }
        p.pairAndStart()
        p.feed(Sounds.room(4_000))
        p.s.parent.state.value.parent!!.setWatching(true)
        p.step(1_100)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BabyMonitorApp(p.s.parent, NurseryCamViews)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureParentMonitoringRtlArabic() {
        val p = Phones()
        p.s.parent.updateSettings { it.copy(nightMode = "off") }
        p.pairAndStart()
        p.feed(Sounds.room(4_000))
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                BabyMonitorApp(p.s.parent, NurseryCamViews)
            }
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureNurserySessionScreen() {
        val p = Phones()
        p.pairAndStart()
        p.feed(Sounds.room(2_000))
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BabyMonitorApp(p.s.nursery, NurseryCamViews)
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureSettingsScreenMoonlight() {
        val p = Phones()
        p.pair(p.s.nursery, "Mila")
        p.s.parent.setMode(app.plainoss.babymonitor.session.PhoneMode.PARENT)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BmTheme(Moonlight) {
                SettingsScreen(p.s.parent, onBack = {}, onAddBabyPhone = {})
            }
        }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureStateLostHorizon() {
        val now = 1_796_247_600_000L + 3 * 3_600_000L
        val ui = ParentUi(conn = ParentConn.Lost(since = now - 4 * 60_000L), everConnected = true)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            BmTheme(Horizon) {
                Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
                    ParentStateScreen(
                        ui.conn, ui, now, "Mila", "Old Pixel",
                        onSettings = {}, onStop = {}, onMoon = {}, onPauseAlarm = {}, onPairAgain = {}, onSwitch = {},
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(900)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureIllustrationsMoonlightAndHorizon() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Column(Modifier.background(Moonlight.bg)) {
                BmTheme(Moonlight) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BabyIllustration(SessionState.QUIET, 0.05f, Modifier.size(130.dp))
                        BabyIllustration(SessionState.STIRRING, 0.4f, Modifier.size(130.dp))
                        BabyIllustration(SessionState.ALERT, 0.9f, Modifier.size(130.dp))
                    }
                }
                BmTheme(Horizon) {
                    Row(Modifier.background(Horizon.bg), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BabyIllustration(SessionState.QUIET, 0.2f, Modifier.size(130.dp))
                        ConnIllustration(ConnLook.LOST, Horizon.alert, Modifier.size(200.dp, 130.dp))
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(900)
        composeRule.onRoot().captureRoboImage()
    }
}
