package app.plainoss.tuner

import android.Manifest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.plainoss.tuner.data.DataStoreSettingsStore
import app.plainoss.tuner.state.TunerSettings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityE2ETest {
    @get:Rule(order = 0)
    val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var settingsStore: DataStoreSettingsStore

    private fun str(resId: Int, vararg args: Any): String = ctx.getString(resId, *args)

    @Before
    fun resetStateBeforeTest() = runBlocking {
        settingsStore = DataStoreSettingsStore(ctx)
        settingsStore.saveSettings(TunerSettings())
        settingsStore.saveCustomTunings(emptyList())
    }

    @After
    fun restoreDefaultStateAfterTest() = runBlocking {
        settingsStore.saveSettings(TunerSettings())
        settingsStore.saveCustomTunings(emptyList())
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun coldLaunchMetersHeadstockTuningsCustomEditorReferenceAndSettings() {
        val autoLabel = str(R.string.mode_auto)
        val pickLabel = str(R.string.mode_pick)
        val chromaticLabel = str(R.string.mode_chromatic)
        val stdLabel = str(R.string.tuning_std)
        val settingsLabel = str(R.string.settings)
        val refTitle = str(R.string.ref_title)

        // 1. Cold launch opens directly on Tuner (no onboarding), Auto mode active
        waitForText(autoLabel)
        compose.onNodeWithText(pickLabel).assertExists()
        compose.onNodeWithText(chromaticLabel).assertExists()
        compose.onNodeWithText(stdLabel).assertExists()

        // 2. Switch all 4 meter styles via Settings and return with system Back
        for (styleRes in listOf(R.string.style_strobe, R.string.style_field, R.string.style_trace, R.string.style_dial)) {
            compose.onNodeWithContentDescription(settingsLabel).performClick()
            waitForText(str(R.string.set_display))
            compose.onNodeWithText(str(styleRes)).performClick()
            Espresso.pressBack()
            waitForText(autoLabel)
        }

        // 3. Headstock tap enters Manual (Pick) mode & long-press triggers reference tone
        val string6Cd = str(R.string.a11y_string, 6, "E2")
        compose.onNodeWithContentDescription(string6Cd).performClick()
        compose.onNodeWithText(pickLabel).assertIsSelected()
        compose.onNodeWithContentDescription(string6Cd).performTouchInput { longClick() }
        compose.onNodeWithText(autoLabel).performClick()

        // 4. TuningsSheet instrument tabs + CustomTuningEditor (cancel without saving, then save + delete + Undo)
        compose.onNodeWithText(stdLabel).performClick()
        waitForText(str(R.string.tuning_title))
        compose.onNodeWithText(str(R.string.instrument_ukulele)).performClick()
        waitForText(str(R.string.tuning_uke))
        compose.onNodeWithText(str(R.string.new_custom)).performClick()
        waitForText(str(R.string.custom_string, 4))
        compose.onNodeWithText(str(R.string.custom_string, 5)).assertDoesNotExist()
        Espresso.pressBack()
        waitForText(autoLabel)

        // Create a custom Bass tuning initialized from Bass tab, save, delete, and Undo
        compose.onNodeWithText(stdLabel).performClick()
        waitForText(str(R.string.tuning_title))
        compose.onNodeWithText(str(R.string.instrument_bass)).performClick()
        waitForText(str(R.string.tuning_bass4))
        compose.onNodeWithText(str(R.string.new_custom)).performClick()
        waitForText(str(R.string.custom_string_count))
        compose.onNode(hasSetTextAction()).performTextInput("My Bass")
        compose.onNodeWithText(str(R.string.save)).performClick()
        waitForText("My Bass")

        compose.onNodeWithText("My Bass").performClick()
        waitForText(str(R.string.your_tunings))
        val deleteMyBass = str(R.string.delete_tuning, "My Bass")
        compose.onNodeWithContentDescription(deleteMyBass).performClick()
        waitForText(str(R.string.deleted_tuning, "My Bass"))
        compose.onNodeWithText(str(R.string.undo)).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(
                SemanticsMatcher("cd Delete My Bass") { node ->
                    node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
                        .contains(deleteMyBass)
                },
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(str(R.string.instrument_guitar)).performClick()
        waitForText(str(R.string.tuning_dropd))
        compose.onNode(
            hasText(stdLabel) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
        ).performClick()
        waitForText(autoLabel)
        compose.onAllNodesWithText(stdLabel).onLast().assertExists()

        // 5. Reference tones + back navigation stops tone and returns to Tuner
        compose.onNodeWithContentDescription(refTitle).performClick()
        waitForText(str(R.string.ref_body))
        compose.onNodeWithText(str(R.string.custom_string, 6) + " · E2").performClick()
        Espresso.pressBack()
        waitForText(autoLabel)

        // 6. Settings: A4 calibration badge, Naming, Precision, Left-handed, Theme
        compose.onNodeWithContentDescription(settingsLabel).performClick()
        waitForText(str(R.string.set_a4))
        compose.onNodeWithText("432 Hz").performClick()
        compose.onNodeWithText(str(R.string.naming_german)).performClick()
        compose.onNodeWithText(str(R.string.precision_value, 1)).performClick()
        compose.onNodeWithText(str(R.string.set_left)).performScrollTo().performClick()
        compose.onNodeWithText(str(R.string.theme_light)).performScrollTo().performClick()
        Espresso.pressBack()

        val badgeText = str(R.string.set_a4_value, 432)
        waitForText(badgeText)
        // Tapping A4 badge opens Settings
        compose.onNodeWithText(badgeText).performClick()
        waitForText(str(R.string.set_a4))
        compose.onNodeWithText("440 Hz").performClick()
        compose.onNodeWithText(str(R.string.theme_dark)).performScrollTo().performClick()
        Espresso.pressBack()
        waitForText(autoLabel)
    }
}
