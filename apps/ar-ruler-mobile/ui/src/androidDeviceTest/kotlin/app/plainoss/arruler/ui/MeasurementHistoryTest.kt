package app.plainoss.arruler.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.platform.MemoryMeasurementStore
import app.plainoss.arruler.platform.StaticPlatform
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** History, its photos and its limits in the interface; the Android store has its own tests in the app. */
class MeasurementHistoryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun photoPreviewOpensAnEnlargedImage() {
        val entry = deskRecord(photo = true)
        val bitmap = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(70, 90, 110))
        android.graphics.Canvas(bitmap).drawLine(60f, 160f, 260f, 160f,
            android.graphics.Paint().apply { color = Color.GREEN; strokeWidth = 5f })
        val store = MemoryMeasurementStore(listOf(entry), photos = mutableMapOf(entry.id to bitmap.asImageBitmap()))
        compose.setContent {
            TestTheme(StaticPlatform(store)) {
                Surface(color = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
                    HistorySheet(listOf(entry), 20, { _, _ -> }, {}, {}, {}, {})
                }
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Desk: ${entry.formatted}").fetchSemanticsNodes().isNotEmpty()
        }
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val outputDirectory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val output = File(outputDirectory?.let { File(it).apply { mkdirs() } } ?: target.getExternalFilesDir(null), "history-preview.png")
        output.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithContentDescription("Desk: ${entry.formatted}").performClick()
        compose.onNodeWithText("Close photo").assertExists().performClick()
        compose.onNodeWithText("Close photo").assertDoesNotExist()
    }

    @Test fun loweringLimitRequiresConfirmationAndClearRemovesAllRecords() {
        val store = MemoryMeasurementStore(List(30) { deskRecord() }, limit = 50)
        compose.setContent {
            TestTheme(StaticPlatform(store)) {
                RulerApp(ArFrame(), cameraGranted = true, cameraError = null,
                    practiceEnabled = true, onPermissionResult = {}, onPracticeChange = {}, onRetryCamera = {})
            }
        }
        compose.onNodeWithContentDescription("Settings and help").performClick()
        compose.onNodeWithText("20", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Keep the latest 20 measurements?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(30, store.loadHistory().size)
        compose.onNodeWithText("20", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Delete older records").performClick()
        compose.waitUntil(5_000) { store.loadHistory().size == 20 }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithContentDescription("Saved measurements").performClick()
        compose.onNodeWithText("Clear history").performClick()
        compose.onNodeWithText("Clear saved measurements?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(20, store.loadHistory().size)
        compose.onNodeWithText("Clear history").performClick()
        compose.onAllNodesWithText("Clear history").onLast().performClick()
        compose.waitUntil(5_000) { store.loadHistory().isEmpty() }
        assertEquals(20, store.historyLimit)
    }

    @Test fun historyRenameDialogAndClearActionAreAvailable() {
        var renamed = ""
        var cleared = false
        compose.setContent {
            TestTheme {
                HistorySheet(listOf(deskRecord()), 20, { _, name -> renamed = name }, {}, {}, {}, { cleared = true })
            }
        }
        compose.onNodeWithText("No photo saved").assertExists()
        compose.onNodeWithText("Rename").performClick()
        compose.onNodeWithText("Name").performTextReplacement("Kitchen counter")
        compose.onNodeWithText("Save name").performClick()
        assertEquals("Kitchen counter", renamed)
        compose.onNodeWithText("Clear history").performClick()
        assertTrue(cleared)
    }
}
