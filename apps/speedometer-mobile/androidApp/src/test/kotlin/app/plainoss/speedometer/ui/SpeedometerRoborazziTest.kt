package app.plainoss.speedometer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.ui.hud.HudScreen
import app.plainoss.speedometer.ui.live.LiveCallbacks
import app.plainoss.speedometer.ui.live.LiveScreen
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.trip.HistoryScreen
import app.plainoss.speedometer.ui.trip.TripDetailScreen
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
class SpeedometerRoborazziTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun captureNumeralLive() {
        val state = Fixtures.driving(kmh = 72.0, limitKmh = 80)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Numeral))
        composeRule.setContent {
            SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureDialLive() {
        val state = Fixtures.driving(kmh = 72.0, limitKmh = 80)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Dial))
        composeRule.setContent {
            SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTapeLive() {
        val state = Fixtures.driving(kmh = 108.0, limitKmh = 100)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Tape))
        composeRule.setContent {
            SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureAmbientLive() {
        val state = Fixtures.driving(kmh = 72.0, limitKmh = 80)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Ambient))
        composeRule.setContent {
            SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun capturePausedTripLive() {
        var state = SpeedActions.startTrip(Fixtures.driving(kmh = 72.0, limitKmh = 80), Fixtures.START_MS)
        state = SpeedActions.pauseTrip(state, state.nowMs)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Dial))
        composeRule.setContent {
            SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureHudMirrored() {
        val state = Fixtures.driving(kmh = 72.0, limitKmh = 80)
        composeRule.setContent {
            SpeedTheme {
                HudScreen(
                    state = state,
                    boost = true,
                    showHint = false,
                    onHintShown = {},
                    onExit = {},
                )
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureHistory() {
        val trips = listOf(
            StoredTrip("trip-1", Fixtures.tripSummary(1_733_050_000_000L)),
            StoredTrip("trip-2", Fixtures.tripSummary(1_732_960_000_000L).copy(maxMps = 84.0 / 3.6, overLimit = emptyList(), limitMps = 100.0 / 3.6)),
        )
        composeRule.setContent {
            SpeedTheme {
                HistoryScreen(
                    trips = trips,
                    unit = app.plainoss.speedometer.core.SpeedUnit.KMH,
                    saveHistory = true,
                    onRefresh = {},
                    onOpen = {},
                    onDeleteAll = {},
                    onBack = {},
                )
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureTripDetail() {
        val summary = Fixtures.tripSummary()
        val trips = listOf(StoredTrip("trip-1", summary))
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            SpeedTheme {
                TripDetailScreen(
                    id = "trip-1",
                    trips = trips,
                    unit = app.plainoss.speedometer.core.SpeedUnit.KMH,
                    onRefresh = {},
                    onDelete = {},
                    onBack = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1000)
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureDialRtl() {
        val state = Fixtures.driving(kmh = 72.0, limitKmh = 80)
        val ui = Fixtures.ui(state, AppSettings(gaugeStyle = GaugeStyle.Dial))
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SpeedTheme { LiveScreen(ui, FakeActions(ui), LiveCallbacks()) }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }
}
