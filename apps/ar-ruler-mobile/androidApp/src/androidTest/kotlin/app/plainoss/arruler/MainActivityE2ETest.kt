package app.plainoss.arruler

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementPresets
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.platform.AndroidMeasurementStore
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityE2ETest {
    @get:Rule(order = 0)
    val cameraPermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun resetStateBeforeTest() {
        val prefs = targetContext.getSharedPreferences("ar-ruler", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        File(targetContext.noBackupFilesDir, "measurement-photos").deleteRecursively()
    }

    @After
    fun resetStateAfterTest() {
        val prefs = targetContext.getSharedPreferences("ar-ruler", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        File(targetContext.noBackupFilesDir, "measurement-photos").deleteRecursively()
    }

    private fun waitForText(text: String, timeoutMs: Long = 10_000) {
        compose.waitUntil(timeoutMs) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun launchPracticeActivity(): ActivityScenario<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_UITEST_SKIP_PERMISSION_PROMPT, true)
            putExtra(MainActivity.EXTRA_UITEST_PRACTICE, true)
        }
        return ActivityScenario.launch(intent)
    }

    @Test
    fun coldLaunchUnsupportedOrPracticeFallbackAndBackNavigation() {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_UITEST_SKIP_PERMISSION_PROMPT, true)
        }
        ActivityScenario.launch<MainActivity>(intent).use {
            // On emulator without ARCore, camera unavailable card appears with Practice canvas fallback.
            // On a real ARCore phone, surface scanning appears directly and Settings toggles Practice canvas.
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Developer practice canvas").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Distance").fetchSemanticsNodes().isNotEmpty()
            }
            if (compose.onAllNodesWithText("Developer practice canvas").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithText("Developer practice canvas").performClick()
            } else {
                compose.onNodeWithContentDescription("Settings and help").performClick()
                waitForText("Developer practice canvas")
                compose.onNodeWithContentDescription("Practice canvas").performClick()
            }
            waitForText("Tap the grid to place a point")
        }
    }

    @Test
    fun practiceFourModesPlacementMoveUndoReopenClearRestoreSaveAndBack() {
        launchPracticeActivity().use {
            waitForText("Tap the grid to place a point")

            // Switch across all 4 modes
            for (mode in listOf("Path", "Area", "Angle", "Distance")) {
                compose.onNodeWithText(mode).performClick()
            }

            // Place 2 points in Distance mode -> Save enabled -> Clear -> Snackbar Undo restores
            compose.onNodeWithContentDescription("Place practice point at target").performClick()
            compose.onNodeWithContentDescription("Practice measurement canvas").performTouchInput {
                val scale = minOf(visibleSize.width * 0.76f / 4f, visibleSize.height * 0.29f / 3f)
                click(Offset(visibleSize.width * 0.5f + 1.0f * scale, visibleSize.height * 0.405f))
            }
            compose.onNodeWithText("Save").assertIsEnabled()

            compose.onNodeWithContentDescription("Clear measurement").performClick()
            waitForText("Cleared")
            compose.onNode(hasText("Undo") and hasAnyAncestor(hasTestTag("ruler_snackbar"))).performClick()
            compose.onNodeWithText("Save").assertIsEnabled()

            // Switch to Area mode, place 3 grid corners (-1,-0.5), (1,-0.5), (1,1) -> 1.5 m², Close, Reopen, Close, Save
            compose.onNodeWithText("Area").performClick()
            compose.onNodeWithContentDescription("Practice measurement canvas").performTouchInput {
                val scale = minOf(visibleSize.width * 0.76f / 4f, visibleSize.height * 0.29f / 3f)
                val originX = visibleSize.width * 0.5f
                val originY = visibleSize.height * 0.405f
                fun worldTap(x: Float, z: Float) = Offset(originX + x * scale, originY + z * scale)
                click(worldTap(-1.0f, -0.5f))
                click(worldTap(1.0f, -0.5f))
                click(worldTap(1.0f, 1.0f))
            }
            compose.onNodeWithText("Close area").assertIsEnabled().performClick()
            waitForText("Reopen")

            // Back button or Reopen reopens closed area
            compose.onNodeWithContentDescription("Reopen area").performClick()
            waitForText("Close area")
            compose.onNodeWithText("Close area").performClick()

            // Expand details -> Move point 1 -> Back cancels move -> Back collapses details
            compose.onNodeWithText("Area · closed · Details ▾").performClick()
            compose.onNodeWithContentDescription("Move point 1").performClick()
            waitForText("Cancel")
            Espresso.pressBack()
            compose.onNodeWithText("Cancel").assertDoesNotExist()
            compose.onNodeWithText("Area · closed · Details ▾").performClick()
            Espresso.pressBack()
            waitForText("Area · closed · Details ▾")

            // Save closed area
            compose.onNodeWithText("Save").performClick()
            waitForText("Saved 1.5 m²")
        }
    }

    @Test
    fun historySheetUnitsSheetAndSettingsLimitConfirmation() {
        val store = AndroidMeasurementStore(targetContext)
        val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.DKGRAY)
        }
        val photoRecord = MeasurementRecord(
            id = "e2e-photo-1",
            timestamp = 1_764_590_400_000L,
            mode = MeasurementMode.DISTANCE,
            value = 2.5,
            unit = DistanceUnit.METERS,
            angleUnit = AngleUnit.DEGREES,
            points = listOf(Point3D.ZERO, Point3D(2.5, 0.0, 0.0)),
            label = "Kitchen table",
            hasPhoto = true,
        )
        try {
            store.saveMeasurement(photoRecord, bitmap, emptyList(), 50)
        } finally {
            bitmap.recycle()
        }
        val corruptId = "e2e-corrupt-2"
        val corruptRecord = MeasurementRecord(
            id = corruptId,
            timestamp = 1_764_586_800_000L,
            mode = MeasurementMode.ANGLE,
            value = 45.0,
            unit = DistanceUnit.METERS,
            angleUnit = AngleUnit.DEGREES,
            points = MeasurementPresets.sloped.points,
            label = "Roof pitch",
            hasPhoto = true,
        )
        val extras = List(23) { i ->
            MeasurementRecord(
                id = "e2e-extra-$i",
                timestamp = 1_764_580_000_000L - i * 60_000L,
                mode = MeasurementMode.DISTANCE,
                value = 1.0 + i * 0.1,
                unit = DistanceUnit.METERS,
                angleUnit = AngleUnit.DEGREES,
                points = listOf(Point3D.ZERO, Point3D(1.0 + i * 0.1, 0.0, 0.0)),
                label = "Sample $i",
                hasPhoto = false,
            )
        }
        store.saveHistory(listOf(photoRecord, corruptRecord) + extras, 50)
        // Corrupt file on disk to test unavailable fallback & share_photo_error dialog
        File(targetContext.noBackupFilesDir, "measurement-photos/$corruptId.jpg").apply {
            parentFile?.mkdirs()
            writeText("not-a-jpeg")
        }

        launchPracticeActivity().use {
            waitForText("Tap the grid to place a point")

            // 1. HistorySheet: photo modal, rename (blank disables Save + 80-char cap), overflow menu, error alert, delete, clear
            compose.onNodeWithContentDescription("Saved measurements").performClick()
            waitForText("Saved on this device · 25 of 50")

            compose.onNodeWithContentDescription("Kitchen table: 2.5 m").performClick()
            waitForText("Close photo")
            Espresso.pressBack()

            // Rename via overflow menu
            compose.onAllNodesWithText("Share photo")[0].assertExists()
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More actions"))[0].performClick()
            compose.onNodeWithText("Rename").performClick()
            val input = compose.onNode(hasSetTextAction())
            input.performTextClearance()
            val renameSaveButton = hasText("Save") and hasAnyAncestor(
                isDialog() and hasAnyDescendant(hasText("Rename measurement"))
            )
            compose.onNode(renameSaveButton).assertIsNotEnabled()
            input.performTextInput("A".repeat(90))
            compose.onNode(renameSaveButton).assertIsEnabled().performClick()
            waitForText("A".repeat(80))

            // Corrupt photo -> Share photo -> error dialog
            waitForText("Photo unavailable")
            compose.onAllNodesWithText("Share photo")[1].performClick()
            waitForText("Could not share photo")
            compose.onNodeWithText("OK").performClick()

            // Delete second item via overflow menu -> 24 of 50
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More actions"))[1].performClick()
            compose.onNodeWithText("Delete 45°").performClick()
            waitForText("Saved on this device · 24 of 50")

            // Back closes HistorySheet
            Espresso.pressBack()
            waitForText("Tap the grid to place a point")

            // 2. UnitsSheet: Angle mode puts Angle units above Distance units
            compose.onNodeWithText("Angle").performClick()
            compose.onNodeWithText("°  ▾").performClick()
            waitForText("Measurement units")
            val degreesY = compose.onNodeWithText("Degrees °").fetchSemanticsNode().boundsInRoot.top
            val metersY = compose.onNodeWithText("Meters").fetchSemanticsNode().boundsInRoot.top
            assertTrue("Expected Angle units before Distance units", degreesY < metersY)
            compose.onNodeWithText("Radians").performClick()
            waitForText("rad  ▾")

            // 3. Settings: history_limit shrink confirmation + developer sample preset
            compose.onNodeWithContentDescription("Settings and help").performClick()
            waitForText("History limit")
            compose.onNodeWithText("20").performScrollTo().performClick()
            waitForText("Delete older measurements")
            compose.onNodeWithText("Delete older measurements").performClick()
            waitForText("Keep the latest 20 measurements and their photos. Older saves are removed when full.")

            compose.onNodeWithText("Room · 4 × 3 m").performScrollTo().performClick()
            waitForText("12 m²")

            // Reopen History and Clear history with confirmation
            compose.onNodeWithContentDescription("Saved measurements").performClick()
            waitForText("Saved on this device · 20 of 20")
            compose.onNodeWithText("Clear history").performClick()
            waitForText("Clear saved measurements?")
            compose.onNode(
                hasText("Clear history") and hasAnyAncestor(
                    isDialog() and hasAnyDescendant(hasText("Clear saved measurements?"))
                )
            ).performClick()
            waitForText("No saved measurements")
        }
    }
}
