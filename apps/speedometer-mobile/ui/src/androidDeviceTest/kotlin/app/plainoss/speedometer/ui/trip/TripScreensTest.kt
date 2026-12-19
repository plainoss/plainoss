package app.plainoss.speedometer.ui.trip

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
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.trip.OverLimitSegment
import app.plainoss.speedometer.trip.SeriesPoint
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    /** 12 minutes, 9.8 km, up to 112 km/h with a minute over an 100 km/h limit. */
    private fun drive(startEpochMs: Long = 1_733_050_000_000L) = TripSummary(
        startEpochMs = startEpochMs,
        endEpochMs = startEpochMs + 720_000,
        durationMs = 720_000,
        movingMs = 660_000,
        distanceM = 9_800.0,
        maxMps = 112 / 3.6,
        maxAtOffsetMs = 400_000,
        altMinM = 412.0,
        altMaxM = 530.0,
        limitMps = 100 / 3.6,
        series = (0..72).map { i ->
            val kmh = if (i in 36..42) 108.0 else 40.0 + i % 30
            SeriesPoint(i * 10_000L, (kmh - 4) / 3.6, (kmh + 4) / 3.6, kmh / 3.6)
        },
        overLimit = listOf(OverLimitSegment(360_000, 420_000)),
    )

    private fun trivial() = drive().copy(distanceM = 20.0, movingMs = 4_000)

    private fun summary(finished: FinishedTrip, saveHistory: Boolean = true) {
        compose.setContent {
            SpeedTheme {
                TripSummaryScreen(
                    finished = finished,
                    unit = SpeedUnit.KMH,
                    saveHistory = saveHistory,
                    onSave = { calls += "save" },
                    onDiscard = { calls += "discard" },
                    onDone = { calls += "done" },
                )
            }
        }
    }

    @Test
    fun summaryShowsChartAndStats() {
        summary(FinishedTrip(drive()))
        compose.onNodeWithTag(SPEED_CHART_TAG).assertIsDisplayed()
        compose.onNodeWithText("9.80", substring = true).assertIsDisplayed()
        compose.onNodeWithText("412–530 m").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Over the limit for 1:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saveSavesRightAway() {
        summary(FinishedTrip(drive()))
        compose.onNodeWithTag(SUMMARY_SAVE_TAG).performScrollTo().performClick()
        assertEquals(listOf("save"), calls)
    }

    @Test
    fun discardAsksInlineFirst() {
        summary(FinishedTrip(drive()))
        compose.onNodeWithTag(SUMMARY_DISCARD_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Discard this trip?").assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag(CONFIRM_KEEP_TAG).performClick()
        compose.onNodeWithTag(SUMMARY_SAVE_TAG).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(SUMMARY_DISCARD_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(CONFIRM_YES_TAG).performScrollTo().performClick()
        assertEquals(listOf("discard"), calls)
    }

    @Test
    fun trivialTripSuggestsDiscard() {
        summary(FinishedTrip(trivial()))
        compose.onNodeWithTag(SUMMARY_TRIVIAL_TAG).assertIsDisplayed()
        compose.onNodeWithText("Very short trip").assertIsDisplayed()
    }

    @Test
    fun autoSavedTripOffersDoneAndDelete() {
        summary(FinishedTrip(drive(), savedId = "1733050000000"))
        compose.onNodeWithText("Saved", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(SUMMARY_DONE_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(SUMMARY_DISCARD_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Delete this trip?").assertIsDisplayed()
        assertEquals(listOf("done"), calls)
    }

    @Test
    fun historyOffOnlyOffersDone() {
        summary(FinishedTrip(drive()), saveHistory = false)
        compose.onNodeWithText("Trip history is off, so this trip won't be kept.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(SUMMARY_DONE_TAG).performScrollTo().performClick()
        assertEquals(listOf("done"), calls)
    }

    private var trips by mutableStateOf<List<StoredTrip>?>(null)

    private fun history(saveHistory: Boolean = true) {
        compose.setContent {
            SpeedTheme {
                HistoryScreen(
                    trips = trips,
                    unit = SpeedUnit.KMH,
                    saveHistory = saveHistory,
                    onRefresh = { calls += "refresh" },
                    onOpen = { calls += "open:$it" },
                    onDeleteAll = {
                        calls += "deleteAll"
                        trips = emptyList()
                    },
                    onBack = { calls += "back" },
                )
            }
        }
    }

    @Test
    fun emptyHistorySaysSo() {
        trips = emptyList()
        history()
        compose.onNodeWithTag(HISTORY_EMPTY_TAG).assertIsDisplayed()
        compose.onNodeWithText("No trips yet").assertIsDisplayed()
        assertEquals("refresh", calls.first())
    }

    @Test
    fun historyListsTripsAndOpensThem() {
        trips = listOf(StoredTrip("2000", drive(2_000_000_000_000L)), StoredTrip("1000", drive(1_000_000_000_000L)))
        history()
        compose.onNodeWithTag(historyRowTag("2000")).assertExists()
        compose.onNodeWithTag(historyRowTag("1000")).performClick()
        assertEquals("open:1000", calls.last())
    }

    @Test
    fun deleteAllAsksFirst() {
        trips = listOf(StoredTrip("2000", drive(2_000_000_000_000L)), StoredTrip("1000", drive(1_000_000_000_000L)))
        history()
        compose.onNodeWithTag(HISTORY_DELETE_ALL_TAG).performClick()
        compose.onNodeWithText("Delete all 2 trips?").assertIsDisplayed()
        compose.onNodeWithTag(CONFIRM_YES_TAG).performClick()
        assertEquals("deleteAll", calls.last())
        compose.onNodeWithTag(HISTORY_EMPTY_TAG).assertIsDisplayed()
    }

    @Test
    fun historyOffIsExplained() {
        trips = emptyList()
        history(saveHistory = false)
        compose.onNodeWithTag(HISTORY_OFF_TAG).assertIsDisplayed()
    }

    @Test
    fun tripDetailDeletesAfterConfirm() {
        val list = listOf(StoredTrip("1000", drive(1_000_000_000_000L)))
        compose.setContent {
            SpeedTheme {
                TripDetailScreen(
                    id = "1000",
                    trips = list,
                    unit = SpeedUnit.KMH,
                    onRefresh = { calls += "refresh" },
                    onDelete = { calls += "delete:$it" },
                    onBack = { calls += "back" },
                )
            }
        }
        compose.onNodeWithTag(SPEED_CHART_TAG).assertIsDisplayed()
        compose.onNodeWithTag(DETAIL_DELETE_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(CONFIRM_YES_TAG).performScrollTo().performClick()
        assertEquals(listOf("delete:1000", "back"), calls)
    }
}
