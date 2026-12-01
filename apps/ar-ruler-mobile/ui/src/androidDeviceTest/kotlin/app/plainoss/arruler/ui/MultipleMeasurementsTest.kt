package app.plainoss.arruler.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.*
import app.plainoss.arruler.platform.MemoryMeasurementStore
import app.plainoss.arruler.platform.StaticPlatform
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MultipleMeasurementsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun addingTwoIndependentDistancesSavesBothAndUndoRestoresThePreviousPair() {
        val store = MemoryMeasurementStore()
        compose.setContent {
            TestTheme(StaticPlatform(store)) {
                RulerApp(ArFrame(), cameraGranted = true, cameraError = null,
                    practiceEnabled = true, onPermissionResult = {}, onPracticeChange = {}, onRetryCamera = {})
            }
        }
        fun place(x: Float, y: Float) {
            compose.onNodeWithContentDescription("Practice measurement canvas").performTouchInput {
                click(Offset(width * x, height * y))
            }
        }
        place(.25f, .35f)
        place(.75f, .35f)
        compose.onNodeWithText("Save").assertIsEnabled()
        place(.25f, .55f)
        compose.onNodeWithText("Save").assertIsNotEnabled()
        place(.75f, .55f)
        compose.onNodeWithText("2 distances").assertExists()
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithContentDescription("Undo last point").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Undo last point").performClick()
        compose.onNodeWithText("Save").assertIsEnabled()
        place(.25f, .55f)
        place(.75f, .55f)
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { store.loadHistory().size == 1 }
        val entry = store.loadHistory().single()
        assertEquals(4, entry.points.size)
        assertEquals(2, measuredSegments(entry.mode, entry.points).size)
        assertTrue(entry.formatted.startsWith("1: "))
        assertTrue(entry.formatted.contains(" · 2: "))
        compose.onNodeWithContentDescription("Clear measurement").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun pathPanelShowsTotalWhileExpandedDetailsShowEachSegment() {
        val path = MeasurementSnapshot(MeasurementMode.PATH,
            listOf(Point3D.ZERO, Point3D(3.0, 0.0, 0.0), Point3D(3.0, 4.0, 0.0)))
        compose.setContent {
            TestTheme {
                MetricCard(path, path, DistanceUnit.METERS, AngleUnit.DEGREES,
                    hasPreview = false, tracking = true, editing = false, copy = {}, save = {},
                    closeArea = {}, selectPoint = {}, cancelMove = {}, expanded = true,
                    toggleExpanded = {}, onModeChange = {})
            }
        }
        compose.onNodeWithText("Path · total", substring = true).assertExists()
        compose.onNodeWithText("7 m").assertExists()
        compose.onNodeWithText("1–2  3 m").assertExists()
        compose.onNodeWithText("2–3  4 m").assertExists()
    }
}
