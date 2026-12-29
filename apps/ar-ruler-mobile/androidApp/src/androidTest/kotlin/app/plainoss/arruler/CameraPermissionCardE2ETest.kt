package app.plainoss.arruler

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.platform.MemoryMeasurementStore
import app.plainoss.arruler.platform.StaticPlatform
import app.plainoss.arruler.ui.RulerApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraPermissionCardE2ETest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun permissionCardShowsAllowCameraThenOpenSettingsAfterAsk() {
        val store = MemoryMeasurementStore()
        val platform = StaticPlatform(store = store, cameraPermission = false)
        compose.setContent {
            CompositionLocalProvider(LocalRulerPlatform provides platform) {
                RulerApp(
                    frame = ArFrame(),
                    cameraGranted = false,
                    cameraError = null,
                    practiceEnabled = false,
                    onPermissionResult = {},
                    onPracticeChange = {},
                    onRetryCamera = {},
                    skipInitialPermissionPrompt = true,
                )
            }
        }

        compose.onNodeWithText("Measure with your camera").assertExists()
        compose.onNodeWithText("Allow camera").assertExists()
        compose.onNodeWithText("Open app settings").assertDoesNotExist()
        compose.onNodeWithText("Developer practice canvas").assertExists()

        // Tapping "Allow camera" when denied records permissionAsked and reveals "Open app settings".
        compose.onNodeWithText("Allow camera").performClick()
        assertTrue(store.permissionAsked)
        compose.onNodeWithText("Open app settings").assertExists().performClick()
        assertEquals(1, platform.settingsOpened)
    }

    @Test
    fun permissionCardShowsOpenSettingsImmediatelyWhenPreviouslyAsked() {
        val store = MemoryMeasurementStore().apply { permissionAsked = true }
        val platform = StaticPlatform(store = store, cameraPermission = false)
        compose.setContent {
            CompositionLocalProvider(LocalRulerPlatform provides platform) {
                RulerApp(
                    frame = ArFrame(),
                    cameraGranted = false,
                    cameraError = null,
                    practiceEnabled = false,
                    onPermissionResult = {},
                    onPracticeChange = {},
                    onRetryCamera = {},
                    skipInitialPermissionPrompt = true,
                )
            }
        }

        compose.onNodeWithText("Measure with your camera").assertExists()
        compose.onNodeWithText("Allow camera").assertExists()
        compose.onNodeWithText("Open app settings").assertExists()
    }
}
