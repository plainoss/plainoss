package app.plainoss.babymonitor

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.protocol.DeviceInfo
import app.plainoss.babymonitor.protocol.Role
import app.plainoss.babymonitor.session.NurseryRoom
import app.plainoss.babymonitor.session.ParentPairing
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app get() = context.applicationContext as MonitorApplication

    @Before
    fun setUp() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        perms.forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        resetState()
    }

    @After
    fun tearDown() {
        resetState()
    }

    private fun resetState() {
        composeRule.runOnUiThread {
            app.requestStop(false)
            app.controller.stopSession()
            app.controller.dismissInterrupted()
            app.controller.store.forgetPairings()
            app.controller.store.updatePairings { it.copy(nursery = null, parents = emptyList()) }
            app.controller.refresh()
            app.controller.setMode(null)
        }
        composeRule.waitForIdle()
    }

    private fun seedPairings(babyName: String = "Nursery") {
        composeRule.runOnUiThread {
            val serverUrl = app.controller.api.baseUrl
            val myId = app.controller.store.deviceId
            val nurseryRoom = NurseryRoom(
                serverUrl = serverUrl,
                roomId = "room-e2e-nursery",
                myDeviceId = myId,
                devices = listOf(
                    DeviceInfo(id = "parent-1", pub = "pub-p1", name = "Mom iPhone", role = Role.PARENT),
                ),
                createdAt = 1_700_000_000_000L,
            )
            val parentPairing = ParentPairing(
                serverUrl = serverUrl,
                roomId = "room-e2e-parent",
                myDeviceId = myId,
                babyDeviceId = "baby-1",
                babyName = babyName,
                pairKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                via = PairingVia.QR,
                devices = listOf(
                    DeviceInfo(id = "baby-1", pub = "pub-b1", name = "Nursery Pixel"),
                ),
                pairedAt = 1_700_000_000_000L,
            )
            app.controller.store.updatePairings {
                it.copy(nursery = nurseryRoom, parents = listOf(parentPairing))
            }
            app.controller.store.lastBabyPhone = parentPairing.roomId
            app.controller.refresh()
            app.controller.setMode(null)
        }
        composeRule.waitForIdle()
    }

    private fun str(id: Int, vararg args: Any): String =
        composeRule.activity.getString(id, *args)

    @Test
    fun optionBUnpairedBabyAndParentFlowsWithSystemBack() {
        composeRule.onNodeWithText(str(R.string.role_title)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.mode_baby)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.mode_parent)).assertIsDisplayed()

        // Baby: RoleChoice -> NurseryPair (mic granted -> skips NurserySetup)
        composeRule.onNodeWithText(str(R.string.mode_baby)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.pair_show_title)).assertIsDisplayed()
        // 6-digit code must remain hidden until "Show a code instead" is tapped.
        assert(composeRule.onAllNodesWithText(str(R.string.pair_or_code)).fetchSemanticsNodes().isEmpty())

        // If server is unreachable, either Retry or "Show a code instead" may be visible; tap "Show a code instead" if present.
        val showCodeNodes = composeRule.onAllNodesWithText(str(R.string.pair_show_code)).fetchSemanticsNodes()
        if (showCodeNodes.isNotEmpty()) {
            composeRule.onNodeWithText(str(R.string.pair_show_code)).performScrollTo().performClick()
            composeRule.waitForIdle()
        }

        // System back returns to RoleChoice.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.role_title)).assertIsDisplayed()

        // Parent: RoleChoice -> ParentScan -> ParentCode 6-box UI -> Back -> Back.
        composeRule.onNodeWithText(str(R.string.mode_parent)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.scan_title)).assertIsDisplayed()

        composeRule.onNodeWithText(str(R.string.scan_type_code)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.code_title)).assertIsDisplayed()

        // Enter partial digits on the 6-box keypad and verify delete works.
        composeRule.onNodeWithText("4").performClick()
        composeRule.onNodeWithText("7").performClick()
        composeRule.onNodeWithContentDescription(str(R.string.code_delete)).performClick()
        composeRule.onNodeWithText(str(R.string.code_scan_instead)).assertIsDisplayed()

        // Back from ParentCode -> ParentScan -> RoleChoice.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.scan_title)).assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.role_title)).assertIsDisplayed()
    }

    @Test
    fun seededResumeParentGateSettingsAndNightMode() {
        seedPairings(babyName = "Mila")

        composeRule.onNodeWithText(str(R.string.resume_baby_phone)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.resume_parent_phone)).assertIsDisplayed()

        // Explicit Connect/Start gate on ParentHome (never auto-connects).
        composeRule.onNodeWithText(str(R.string.resume_parent_phone)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.mode_parent)).assertIsDisplayed()
        assertNull(app.controller.state.value.parent)

        // Open Settings -> toggle Night colours to Always -> return via system back.
        composeRule.onNodeWithContentDescription(str(R.string.settings)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.set_alerts)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.set_night_mode)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.set_night_on)).performScrollTo().performClick()
        composeRule.waitForIdle()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.mode_parent)).assertIsDisplayed()

        // Back to RoleChoice.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.role_title)).assertIsDisplayed()
    }

    @Test
    fun seededNurseryControlsLightSheetDimAndStopConfirmDialog() {
        seedPairings(babyName = "Mila")

        // Resume Baby -> immediately starts NurserySessionScreen.
        composeRule.onNodeWithText(str(R.string.resume_baby_phone)).performClick()
        composeRule.waitForIdle()

        // Open LightSheet, pick Soft, then dismiss via system back.
        composeRule.onNodeWithText(str(R.string.act_glow)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.light_title)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.light_soft)).performClick()
        composeRule.waitForIdle()
        Espresso.pressBack()
        composeRule.waitForIdle()

        // Explicit Dim screen control -> shows dimmed tap hint -> tap wakes controls.
        composeRule.onNodeWithText(str(R.string.dim_screen)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.nursery_tap_hint)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.nursery_tap_hint)).performClick()
        composeRule.waitForIdle()

        // Stop listening confirmation dialog: Keep listening vs Stop.
        composeRule.onNodeWithText(str(R.string.stop_listening)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.stop_confirm_title)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.stop_confirm_no)).performClick()
        composeRule.waitForIdle()
        // Still listening.
        composeRule.onNodeWithText(str(R.string.stop_listening)).assertIsDisplayed()

        composeRule.onNodeWithText(str(R.string.stop_listening)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.stop_confirm_yes)).performClick()
        composeRule.waitForIdle()

        // Routed back to NurseryHome (Start listening).
        composeRule.onNodeWithText(str(R.string.start_listening)).assertIsDisplayed()
    }

    @Test
    fun unpairingLastPhoneFromSettingsRoutesBackToPairing() {
        // Parent unpairs last baby phone from Settings -> routes directly to ParentScan.
        seedPairings(babyName = "Mila")
        composeRule.onNodeWithText(str(R.string.resume_parent_phone)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(str(R.string.settings)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.set_unpair_short)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(str(R.string.set_unpair_short))[1].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.scan_title)).assertIsDisplayed()
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.role_title)).assertIsDisplayed()

        // Baby unpairs last parent phone from Settings -> routes directly to NurseryPair (mic granted).
        resetState()
        seedPairings(babyName = "Mila")
        composeRule.onNodeWithText(str(R.string.resume_baby_phone)).performClick()
        composeRule.waitForIdle()
        // Stop listening first so we land on NurseryHomeScreen where Settings lives.
        composeRule.onNodeWithText(str(R.string.stop_listening)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.stop_confirm_yes)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(str(R.string.settings)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.set_unpair_short)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(str(R.string.set_unpair_short))[1].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.pair_show_title)).assertIsDisplayed()
    }
}
