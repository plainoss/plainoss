package app.plainoss.speedometer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.AppCallbacks
import app.plainoss.speedometer.ui.FakeActions
import app.plainoss.speedometer.ui.Fixtures
import app.plainoss.speedometer.ui.SpeedApp
import app.plainoss.speedometer.ui.live.GPS_PILL_TAG
import app.plainoss.speedometer.ui.live.STATUS_LINE_TAG
import app.plainoss.speedometer.ui.onboarding.LOCATION_CARD_TAG
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.trip.CONFIRM_CARD_TAG
import app.plainoss.speedometer.ui.trip.SUMMARY_DISCARD_TAG
import app.plainoss.speedometer.ui.trip.SUMMARY_TRIVIAL_TAG
import app.plainoss.speedometer.ui.trip.TRIP_SUMMARY_TAG
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deterministic state-driven E2E checks for [LocationGateLayout] permission recovery states
 * and [TripSummaryScreen] trivial vs non-trivial discard flows.
 */
@RunWith(AndroidJUnit4::class)
class SpeedFlowE2ETest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun locationGateCoversAskDeniedApproximateAndGpsOff() {
        var gate by mutableStateOf(LocationGate.Ask)
        var requested = 0
        var openedAppSettings = 0
        var openedLocationSettings = 0

        compose.setContent {
            val ui = SpeedUi(speed = Fixtures.searching(SpeedUnit.KMH), app = AppSettings(), location = gate)
            SpeedTheme {
                SpeedApp(
                    ui = ui,
                    actions = FakeActions(ui),
                    callbacks = AppCallbacks(
                        onFloat = null,
                        onRequestLocation = { requested++ },
                        onOpenAppSettings = { openedAppSettings++ },
                        onOpenLocationSettings = { openedLocationSettings++ },
                    ),
                )
            }
        }

        // Ask state
        compose.onNodeWithTag(LOCATION_CARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("Allow location").performClick()
        assertTrue(requested == 1)

        // Denied state
        gate = LocationGate.Denied
        compose.waitForIdle()
        compose.onNodeWithText("Speed needs your location").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Open settings").performClick()
        assertTrue(requested == 2 && openedAppSettings == 1)

        // Approximate state
        gate = LocationGate.Approximate
        compose.waitForIdle()
        compose.onNodeWithText("Speed needs precise location").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertTrue(requested == 3)

        // Granted + GPS/Location Services Off stays on Live with gps_off pill and gps_turn_on
        gate = LocationGate.Off
        compose.waitForIdle()
        compose.onNodeWithTag(GPS_PILL_TAG).assertIsDisplayed()
        compose.onNodeWithText("Location off").assertIsDisplayed()
        compose.onNodeWithTag(STATUS_LINE_TAG).assertIsDisplayed()
        compose.onNodeWithText("Turn on location").performClick()
        assertTrue(openedLocationSettings == 1)
    }

    @Test
    fun tripSummaryTrivialDiscardsImmediatelyWhileNonTrivialConfirms() {
        val trivialSummary = TripSummary(
            startEpochMs = 1_000_000L,
            endEpochMs = 1_005_000L,
            durationMs = 5_000L,
            movingMs = 3_000L,
            distanceM = 20.0,
            maxMps = 8.0,
            maxAtOffsetMs = 2_000L,
            altMinM = null,
            altMaxM = null,
            limitMps = null,
            series = emptyList(),
            overLimit = emptyList(),
        )
        val nonTrivialSummary = TripSummary(
            startEpochMs = 1_000_000L,
            endEpochMs = 1_300_000L,
            durationMs = 300_000L,
            movingMs = 280_000L,
            distanceM = 5_400.0,
            maxMps = 25.0,
            maxAtOffsetMs = 120_000L,
            altMinM = 500.0,
            altMaxM = 540.0,
            limitMps = 80.0 / 3.6,
            series = emptyList(),
            overLimit = emptyList(),
        )

        var ui by mutableStateOf(
            SpeedUi(
                speed = SpeedActions.onSatellites(Fixtures.driving(72.0), 8, 12),
                finished = FinishedTrip(trivialSummary),
            ),
        )
        val actions = FakeActions(ui)

        compose.setContent {
            SpeedTheme {
                SpeedApp(ui = ui, actions = actions, callbacks = AppCallbacks(onFloat = null))
            }
        }

        // Trivial trip: 1-tap Discard immediately calls discardFinishedTrip
        compose.onNodeWithTag(TRIP_SUMMARY_TAG).assertIsDisplayed()
        compose.onNodeWithTag(SUMMARY_TRIVIAL_TAG).assertIsDisplayed()
        compose.onNodeWithTag(SUMMARY_DISCARD_TAG).performScrollTo().performClick()
        assertTrue(actions.calls.contains("discardFinishedTrip"))

        // Non-trivial trip: Discard opens inline confirmation card first
        ui = ui.copy(finished = FinishedTrip(nonTrivialSummary))
        compose.waitForIdle()
        compose.onNodeWithTag(SUMMARY_DISCARD_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(CONFIRM_CARD_TAG).assertIsDisplayed()
    }
}
