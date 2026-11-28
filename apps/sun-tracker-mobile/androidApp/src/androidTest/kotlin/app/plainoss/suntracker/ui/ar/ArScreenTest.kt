package app.plainoss.suntracker.ui.ar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.FakeActions
import app.plainoss.suntracker.ui.Fixtures
import app.plainoss.suntracker.ui.theme.SunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A pose source the test steers by hand, so nothing depends on real sensors. */
private class FakePoses(pose: CameraPose?, unreliable: Boolean = false, override val available: Boolean = true) : PoseSource {
    override var pose by mutableStateOf(pose)
    override var compassUnreliable by mutableStateOf(unreliable)
    override var headingOffset by mutableStateOf(0.0)
    override fun applyHeadingOffset(degrees: Double) {
        headingOffset = degrees
    }
}

@RunWith(AndroidJUnit4::class)
class ArScreenTest {
    @get:Rule
    val compose = createComposeRule()

    // Munich, 28 Nov 2026 14:30: the sun is low in the south-west.
    private val ui = Fixtures.state()
    private val sun = ui.sun.sun

    private fun show(access: CameraAccess, poses: PoseSource) {
        compose.setContent {
            SunTheme(dark = true) {
                // The device's real camera permission must not leak into these tests.
                ArContent(ui, FakeActions(ui), poses, access, clock = { ui.sun.epochMillis }, hasCameraPermission = { false })
            }
        }
    }

    @Test
    fun explainsTheCameraBeforeAsking() {
        show(CameraAccess.NeedsExplanation, FakePoses(null))
        compose.onNodeWithTag("ar_screen").assertExists()
        compose.onNodeWithTag("ar_permission").assertIsDisplayed()
        compose.onNodeWithText("The camera image never leaves your phone.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
    }

    @Test
    fun skippingTheCameraShowsTheDrawnSky() {
        show(CameraAccess.NeedsExplanation, FakePoses(CameraPose.fromHeadingPitch(90.0, 0.0)))
        compose.onNodeWithText("Use a drawn sky instead").performClick()
        compose.onNodeWithTag("ar_permission").assertDoesNotExist()
        compose.onNodeWithText("Camera off · drawn sky").assertIsDisplayed()
        compose.onNodeWithText("Use camera").assertIsDisplayed()
        compose.onNodeWithTag("ar_find_sun").assertIsDisplayed()
    }

    @Test
    fun drawnSkyFollowsTheInjectedPose() {
        val poses = FakePoses(CameraPose.fromHeadingPitch(90.0, 0.0))
        show(CameraAccess.Declined, poses)
        // Facing east, the south-western sun is well to the right.
        compose.onNode(hasText("to your right", substring = true)).assertIsDisplayed()

        poses.pose = CameraPose.fromHeadingPitch(sun.azimuth, sun.altitude)
        compose.onNodeWithText("Sun is straight ahead and level with your view.").assertIsDisplayed()
        compose.onNodeWithTag("ar_find_sun").performClick()
        compose.onNodeWithText("Sun is straight ahead and level with your view.").assertIsDisplayed()
    }

    @Test
    fun hudReadsOutTheSelectedSun() {
        show(CameraAccess.Declined, FakePoses(null))
        compose.onNode(hasContentDescription("Sun altitude", substring = true)).assertIsDisplayed()
        compose.onNodeWithText("Sun at", substring = true).assertIsDisplayed()
    }

    @Test
    fun poleShadowToggleShowsTheReadout() {
        show(CameraAccess.Declined, FakePoses(CameraPose.fromHeadingPitch(sun.azimuth, 0.0)))
        compose.onNodeWithTag("ar_shadow_toggle").assertIsNotSelected().performClick()
        compose.onNodeWithTag("ar_shadow_toggle").assertIsSelected()
        compose.onNodeWithText("2.00 m pole", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("ar_shadow_toggle").performClick()
        compose.onNodeWithText("2.00 m pole", substring = true).assertDoesNotExist()
    }

    @Test
    fun blockedPermissionOffersSettings() {
        show(CameraAccess.Blocked, FakePoses(null))
        compose.onNodeWithText("Open settings").assertIsDisplayed()
    }

    @Test
    fun unreliableCompassShowsCalibrationHint() {
        show(CameraAccess.Declined, FakePoses(CameraPose.fromHeadingPitch(0.0, 0.0), unreliable = true))
        compose.onNodeWithText("Compass may be off", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Hide compass hint").performClick()
        compose.onNodeWithTag("ar_compass_hint").assertDoesNotExist()
    }

    @Test
    fun aligningWithTheSunCorrectsTheHeading() {
        // The compass says the centre points 30° east of the real sun.
        val poses = FakePoses(CameraPose.fromHeadingPitch(sun.azimuth + 30.0, sun.altitude), unreliable = true)
        show(CameraAccess.Declined, poses)
        compose.onNodeWithTag("ar_align").performClick()
        compose.onNodeWithTag("ar_align_panel").assertIsDisplayed()
        compose.onNodeWithTag("ar_align_set").assertIsEnabled().performClick()
        assertEquals(-30.0, poses.headingOffset, 0.01)
        compose.onNodeWithTag("ar_align_panel").assertDoesNotExist()
        // Once aligned, the compass warning is no longer relevant.
        compose.onNodeWithTag("ar_compass_hint").assertDoesNotExist()
        compose.onNodeWithText("Aligned").assertIsDisplayed()
    }

    @Test
    fun missingSensorsAreExplained() {
        show(CameraAccess.NoCamera, FakePoses(null, available = false))
        compose.onNodeWithText("No camera found · drawn sky").assertIsDisplayed()
        compose.onNodeWithText("no compass", substring = true).assertIsDisplayed()
    }
}
