package app.plainoss.arruler

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.arruler.platform.AndroidMeasurementStore
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraPermissionCardE2ETest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun clearPrefs() {
        targetContext.getSharedPreferences("ar-ruler", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun restorePrefs() {
        targetContext.getSharedPreferences("ar-ruler", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun permissionCardShowsAllowCameraThenOpenSettingsAfterAsk() {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_UITEST_SKIP_PERMISSION_PROMPT, true)
        }
        ActivityScenario.launch<MainActivity>(intent).use {
            waitForText("Measure with your camera")
            compose.onNodeWithText("Allow camera").assertExists()
            compose.onNodeWithText("Open app settings").assertDoesNotExist()
            compose.onNodeWithText("Developer practice canvas").assertExists()
        }

        // Simulate user having been asked once (denied) -> "Open app settings" appears
        AndroidMeasurementStore(targetContext).permissionAsked = true
        ActivityScenario.launch<MainActivity>(intent).use {
            waitForText("Measure with your camera")
            compose.onNodeWithText("Allow camera").assertExists()
            compose.onNodeWithText("Open app settings").assertExists()
        }
    }
}
