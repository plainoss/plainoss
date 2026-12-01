package app.plainoss.arruler.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.*
import app.plainoss.arruler.platform.MemoryMeasurementStore
import app.plainoss.arruler.platform.RecordingSharing
import app.plainoss.arruler.platform.StaticPlatform
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Sharing from the interface; the Android share intents have their own tests in the app. */
class MeasurementSharingTest {
    @get:Rule val compose = createComposeRule()
    private val record = MeasurementRecord(UUID.randomUUID().toString(), 1L, MeasurementMode.DISTANCE,
        3.0, DistanceUnit.METERS, AngleUnit.DEGREES,
        listOf(Point3D.ZERO, Point3D(3.0, 0.0, 0.0)), "Kitchen counter", hasPhoto = true)

    @Test fun legacyRecordsWithoutPhotosRemainTextOnly() {
        val legacy = record.copy(hasPhoto = false)
        var sharedText = ""
        compose.setContent {
            TestTheme {
                Surface(color = Panel) {
                    HistorySheet(listOf(legacy), 20, { _, _ -> }, {}, { sharedText = it }, {}, {})
                }
            }
        }
        compose.onNodeWithText("Share photo").assertDoesNotExist()
        compose.onNodeWithText("Share text").performClick()
        assertTrue(sharedText.contains(record.formatted))
    }

    @Test fun missingPhotoShowsAnErrorAboveTheHistorySheet() {
        val store = MemoryMeasurementStore(listOf(record))
        val sharing = RecordingSharing(photoError = IllegalStateException("Photo is unavailable"))
        compose.setContent {
            TestTheme(StaticPlatform(store, sharing)) {
                RulerApp(ArFrame(), cameraGranted = true, cameraError = null,
                    practiceEnabled = true, onPermissionResult = {}, onPracticeChange = {}, onRetryCamera = {})
            }
        }
        compose.onNodeWithContentDescription("Saved measurements").performClick()
        compose.onNodeWithText("Share photo").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Could not share photo").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Could not share photo").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf(record), store.loadHistory())
    }

    @Test fun photosCanBeSharedFromBothHistoryAndTheEnlargedViewer() {
        val store = MemoryMeasurementStore(listOf(record), photos = mutableMapOf(record.id to ImageBitmap(64, 48)))
        var shared = 0
        compose.setContent {
            TestTheme(StaticPlatform(store)) {
                Surface(color = Panel) {
                    HistorySheet(listOf(record), 20, { _, _ -> }, {}, {}, {}, {},
                        sharePhoto = { assertEquals(record, it); shared++ })
                }
            }
        }
        compose.onNodeWithText("Share photo").performClick()
        assertEquals(1, shared)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("${record.label}: ${record.formatted}").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("${record.label}: ${record.formatted}").performClick()
        compose.onAllNodesWithText("Share photo").onLast().performClick()
        assertEquals(2, shared)
        compose.onNodeWithText("Close photo").performClick()
    }
}
