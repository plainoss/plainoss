package app.plainoss.speedometer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.state.LocationGate
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.gauge.SPEED_DIGITS_TAG
import app.plainoss.speedometer.ui.hud.HUD_DIGITS_TAG
import app.plainoss.speedometer.ui.hud.HUD_EXIT_TAG
import app.plainoss.speedometer.ui.hud.HUD_MIRROR_TOGGLE_TAG
import app.plainoss.speedometer.ui.hud.HudScreen
import app.plainoss.speedometer.ui.live.ALERT_SHEET_TAG
import app.plainoss.speedometer.ui.live.ALERT_VALUE_TAG
import app.plainoss.speedometer.ui.live.FLOAT_BUTTON_TAG
import app.plainoss.speedometer.ui.live.GAUGE_AREA_TAG
import app.plainoss.speedometer.ui.live.GPS_PILL_TAG
import app.plainoss.speedometer.ui.live.HUD_BUTTON_TAG
import app.plainoss.speedometer.ui.live.LiveCallbacks
import app.plainoss.speedometer.ui.live.LiveScreen
import app.plainoss.speedometer.ui.live.MAX_TILE_TAG
import app.plainoss.speedometer.ui.live.MAX_UNDO_TAG
import app.plainoss.speedometer.ui.live.STATS_HANDLE_TAG
import app.plainoss.speedometer.ui.live.STATS_SHEET_TAG
import app.plainoss.speedometer.ui.live.TRIP_BUTTON_TAG
import app.plainoss.speedometer.ui.live.TRIP_END_BUTTON_TAG
import app.plainoss.speedometer.ui.live.TRIP_RESUME_BUTTON_TAG
import app.plainoss.speedometer.ui.live.UNIT_CHIP_TAG
import app.plainoss.speedometer.ui.onboarding.LOCATION_CARD_TAG
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.trip.HISTORY_TAG
import app.plainoss.speedometer.ui.trip.HistoryScreen
import app.plainoss.speedometer.ui.trip.SUMMARY_SAVE_TAG
import app.plainoss.speedometer.ui.trip.TripSummaryScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveBehaviorTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun pausedTripExposesResumeAndEndButtons() {
        var paused = SpeedActions.startTrip(Fixtures.driving(kmh = 72.0), Fixtures.START_MS)
        paused = SpeedActions.pauseTrip(paused, paused.nowMs)
        val initial = Fixtures.ui(paused)
        val actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }

        compose.setContent {
            SpeedTheme { LiveScreen(ui, actions, LiveCallbacks()) }
        }

        compose.onNodeWithTag(TRIP_RESUME_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TRIP_END_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TRIP_BUTTON_TAG).assertDoesNotExist()

        compose.onNodeWithTag(TRIP_RESUME_BUTTON_TAG).performClick()
        assertEquals(listOf("resumeTrip"), actions.calls)
        assertEquals(TripStatus.Recording, actions.ui.speed.trip.status)
    }

    @Test
    fun pausedTripEndButtonEndsTripWithoutResuming() {
        var paused = SpeedActions.startTrip(Fixtures.driving(kmh = 72.0), Fixtures.START_MS)
        paused = SpeedActions.pauseTrip(paused, paused.nowMs)
        val actions = FakeActions(Fixtures.ui(paused))

        compose.setContent {
            SpeedTheme { LiveScreen(actions.ui, actions, LiveCallbacks()) }
        }

        compose.onNodeWithTag(TRIP_END_BUTTON_TAG).performClick()
        assertEquals(listOf("endTrip"), actions.calls)
    }

    @Test
    fun liveScreenUnitCycleAlertAndStatsWork() {
        val initial = Fixtures.ui(Fixtures.driving(72.0, limitKmh = 80))
        val actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }

        compose.setContent {
            SpeedTheme { LiveScreen(ui, actions, LiveCallbacks()) }
        }

        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("72")
        compose.onNodeWithTag(GPS_PILL_TAG).assertTextContains("GPS ±4 m")
        compose.onNodeWithTag(FLOAT_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(HUD_BUTTON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(TRIP_BUTTON_TAG).assertIsDisplayed()

        compose.onNodeWithTag(UNIT_CHIP_TAG).performClick()
        assertEquals(SpeedUnit.MPH, actions.ui.speed.settings.unit)
        compose.onNodeWithTag(SPEED_DIGITS_TAG).assertTextEquals("45")

        compose.onNodeWithTag(GAUGE_AREA_TAG).performTouchInput { longClick() }
        compose.onNodeWithTag(ALERT_SHEET_TAG).assertExists()
        compose.onNodeWithTag(ALERT_VALUE_TAG).assertTextContains("50", substring = true)

        compose.onNodeWithTag(STATS_HANDLE_TAG).performClick()
        compose.onNodeWithTag(STATS_SHEET_TAG).assertExists()
    }

    @Test
    fun locationGateShowsOnboardingCard() {
        var requested = 0
        compose.setContent {
            SpeedTheme {
                LiveScreen(
                    SpeedUi(speed = Fixtures.searching(), location = LocationGate.Ask),
                    FakeActions(Fixtures.ui(Fixtures.searching())),
                    LiveCallbacks(onRequestLocation = { requested++ }),
                )
            }
        }
        compose.onNodeWithTag(LOCATION_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("Allow location").performClick()
        assertEquals(1, requested)
    }

    @Test
    fun hudStartsMirroredAndToggles() {
        var exits = 0
        compose.setContent {
            SpeedTheme {
                HudScreen(
                    state = Fixtures.driving(72.0),
                    boost = true,
                    showHint = false,
                    onHintShown = {},
                    onExit = { exits++ },
                )
            }
        }
        compose.onNodeWithTag(HUD_DIGITS_TAG, useUnmergedTree = true).assertTextEquals("72")
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).assertIsOn().performClick()
        compose.onNodeWithTag(HUD_MIRROR_TOGGLE_TAG).assertIsOff()
        compose.onNodeWithTag(HUD_EXIT_TAG).performClick()
        assertEquals(1, exits)
    }

    @Test
    fun historyAndSummaryRender() {
        val trips = listOf(StoredTrip("t1", Fixtures.tripSummary()))
        var saved = false
        compose.setContent {
            SpeedTheme {
                HistoryScreen(
                    trips = trips,
                    unit = SpeedUnit.KMH,
                    saveHistory = true,
                    onRefresh = {},
                    onOpen = {},
                    onDeleteAll = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag(HISTORY_TAG).assertIsDisplayed()
    }

    @Test
    fun summarySaveActionFires() {
        var saved = false
        compose.setContent {
            SpeedTheme {
                TripSummaryScreen(
                    finished = FinishedTrip(Fixtures.tripSummary()),
                    unit = SpeedUnit.KMH,
                    saveHistory = true,
                    onSave = { saved = true },
                    onDiscard = {},
                    onDone = {},
                )
            }
        }
        compose.onNodeWithTag(SUMMARY_SAVE_TAG).performScrollTo().performClick()
        assertTrue(saved)
    }

    @Test
    fun maxTileTapResetSupportsUndo() {
        val initial = Fixtures.ui(Fixtures.driving(72.0, limitKmh = 80))
        val originalMax = initial.speed.trip.stats.maxMps
        val actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }

        compose.setContent {
            SpeedTheme { LiveScreen(ui, actions, LiveCallbacks()) }
        }

        compose.onNodeWithTag(STATS_HANDLE_TAG).performClick()
        compose.onNodeWithTag(STATS_SHEET_TAG).assertIsDisplayed()
        compose.onNodeWithTag(MAX_TILE_TAG).performClick()
        assertTrue(actions.calls.contains("resetMax"))
        compose.onNodeWithTag(MAX_UNDO_TAG).assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        assertEquals(originalMax, actions.ui.speed.trip.stats.maxMps, 1e-6)
    }

    @Test
    fun speedOnlyShowsControlsFallback() {
        val initial = Fixtures.ui(Fixtures.driving(72.0), app = AppSettings(speedOnly = true))
        val actions = FakeActions(initial)
        var ui by mutableStateOf(initial)
        actions.onChange = { ui = it }

        compose.setContent {
            SpeedTheme { LiveScreen(ui, actions, LiveCallbacks()) }
        }

        compose.onNodeWithText("Show controls").assertIsDisplayed().performClick()
        assertEquals(false, actions.ui.app.speedOnly)
    }
}
