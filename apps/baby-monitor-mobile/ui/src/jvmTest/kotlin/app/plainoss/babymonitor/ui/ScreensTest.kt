package app.plainoss.babymonitor.ui

import kotlin.test.assertFalse
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isSelectable
import app.plainoss.babymonitor.protocol.AlertMode
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.pairing.Pairing
import app.plainoss.babymonitor.pairing.PairingInvite
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.CodeState
import app.plainoss.babymonitor.session.NurseryPairingFlow
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.OpenInvite
import app.plainoss.babymonitor.session.ParentPairing
import app.plainoss.babymonitor.session.ParentPairingFlow
import app.plainoss.babymonitor.testkit.Sounds
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Renders the main screens from real engine states (two phones on a fake server) and checks key interactions.
 * PNGs land in build/screens for review.
 */
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    private companion object {
        /** A small 360×640 dp phone at the same 2.625× density. */
        const val SMALL_W = 945
        const val SMALL_H = 1680
    }

    /** A stuck screen fails with the test thread's stack instead of holding CI until the job times out. */
    @get:org.junit.Rule
    val timeout: org.junit.rules.RuleChain = org.junit.rules.RuleChain
        .outerRule(object : org.junit.rules.TestWatcher() {
            override fun failed(e: Throwable, description: org.junit.runner.Description) {
                if (e !is org.junit.runners.model.TestTimedOutException) return
                System.err.println("Threads when ${description.methodName} timed out:")
                Thread.getAllStackTraces().forEach { (t, stack) ->
                    System.err.println("\"${t.name}\" ${t.state}")
                    stack.take(40).forEach { System.err.println("    at $it") }
                }
            }
        })
        .around(org.junit.rules.Timeout.builder().withTimeout(2, java.util.concurrent.TimeUnit.MINUTES).build())

    private val captureScreens = System.getProperty("bm.screens") != "false"
    private val dir = File(System.getProperty("bm.screensDir") ?: "build/screens").apply { if (captureScreens) mkdirs() }

    private fun SemanticsNodeInteractionsProvider.shot(name: String) {
        if (!captureScreens) return
        val img = onRoot().captureToImage().toAwtImage()
        ImageIO.write(img, "png", File(dir, "$name.png"))
    }

    @Test
    fun welcomeAndPairing() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); shot("01-mode")
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); shot("02-parent-scan")
        onNodeWithText("Type the code instead").performClick()
        waitForIdle(); shot("03-parent-code")
    }

    @Test
    fun backFromNurseryPairingReturnsToWelcome() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle()
        onNodeWithText("Baby phone").performClick()
        p.step(); waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Scan this with your phone").assertExists()
        onNodeWithText("Back").performClick()
        waitForIdle()
        onNodeWithText("Which phone is this?").assertExists()
    }

    @Test
    fun nurseryPairingShowsTheQrCodeAndACodeOnlyWhenAsked() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        setContent { Phone { BmTheme(Moonlight) { NurseryPairScreen(p.s.nursery, onPaired = {}, onBack = {}) } } }
        p.step(); waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("482 913", substring = true).assertDoesNotExist()
        assertTrue(p.s.server.secretsSeen.isEmpty())
        shot("04-nursery-pair")
        onNodeWithText("Show a code instead").performClick()
        p.step(); waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("482 913", substring = true).assertExists()
        shot("04a-nursery-pair-code")
    }

    @Test
    fun aParentAsksAndTheBabyPhoneAllowsIt() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        var paired: String? = null
        val flow = p.s.nursery.nurseryPairing()
        setContent { Phone { BmTheme(Moonlight) { NurseryPairScreen(p.s.nursery, onPaired = { paired = it }, onBack = {}, flow = flow) } } }
        p.step(); waitForIdle(); p.step(); waitForIdle()
        // The parent phone scanned the QR code: it waits, and the baby phone asks.
        val link = joinByLink(p, flow)
        p.step(); waitForIdle()
        onNodeWithText("Anna's iPhone wants to listen").assertIsDisplayed()
        onNodeWithText("Scanned the QR code").assertExists()
        val check = checkNumberText(p.s.nursery.parentRequests.requests.value.single().check)
        onNodeWithText("Allow only if that phone shows $check.").assertExists()
        shot("04b-nursery-approve")
        onNodeWithText("Allow").performClick()
        p.step(); waitForIdle()
        p.step(2_000); waitForIdle()
        assertTrue(link.isCompleted)
        assertEquals("Anna's iPhone", paired)
    }

    @Test
    fun denyingRemovesThePromptAndThePhone() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val flow = p.s.nursery.nurseryPairing()
        setContent { Phone { BmTheme(Moonlight) { NurseryPairScreen(p.s.nursery, onPaired = {}, onBack = {}, flow = flow) } } }
        p.step(); waitForIdle(); p.step(); waitForIdle()
        joinByLink(p, flow)
        p.step(); waitForIdle()
        onNodeWithText("Deny").performClick()
        p.step(); waitForIdle()
        onNodeWithText("Anna's iPhone wants to listen").assertDoesNotExist()
        assertTrue(p.s.server.pendingIn(p.s.nursery.store.pairings.nursery!!.roomId).isEmpty())
    }

    @Test
    fun theParentWaitsCalmlyForApproval() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val flow = p.s.nursery.nurseryPairing()
        flow.start(); p.step()
        val ready = flow.state.value as NurseryPairingState.Ready
        var paired: String? = null
        setContent { Phone { BmTheme(Moonlight) { ParentScanScreen(p.s.parent, FakeViews, onTypeCode = {}, onPaired = { paired = it }, onBack = {}) } } }
        waitForIdle()
        p.s.parent.offerPairingLink(ready.invite.link())
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Waiting for approval on the baby phone…").assertIsDisplayed()
        onNodeWithText("On the baby phone, check that it shows this number, then tap Allow.").assertExists()
        // The number this phone shows is the one the baby phone's request names.
        val request = p.s.nursery.parentRequests.requests.value.single()
        onNodeWithText(checkNumberText(request.check)).assertIsDisplayed()
        shot("03b-parent-waiting")
        p.s.nursery.approveParent(request.id)
        p.step()
        // The parent screen asks again every 2 s (on the UI's clock).
        mainClock.advanceTimeBy(ParentPairingFlow.APPROVAL_POLL_MS + 100); waitForIdle()
        assertEquals(p.s.nursery.store.pairings.nursery!!.roomId, paired)
        flow.stop()
    }

    @Test
    fun aDeniedParentIsToldSo() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val flow = p.s.nursery.nurseryPairing()
        flow.start(); p.step()
        flow.showCode(); p.step()
        val code = ((flow.state.value as NurseryPairingState.Ready).code as CodeState.Shown).code
        setContent { Phone { BmTheme(Moonlight) { ParentCodeScreen(p.s.parent, onScan = {}, onPaired = {}) } } }
        waitForIdle()
        code.forEach { onNodeWithText(it.toString()).performClick() }
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Waiting for approval on the baby phone…").assertIsDisplayed()
        onNodeWithText("Cancel").assertIsDisplayed()
        onNodeWithText("1").assertDoesNotExist()
        val request = p.s.nursery.parentRequests.requests.value.single()
        assertEquals(PairingVia.CODE, request.via)
        p.s.nursery.denyParent(request.id)
        p.step()
        val refreshed = ((flow.state.value as NurseryPairingState.Ready).code as CodeState.Shown).code
        assertTrue(refreshed != code, "a denied one-time code is automatically replaced ($code vs $refreshed)")
        mainClock.advanceTimeBy(3 * ParentPairingFlow.APPROVAL_POLL_MS + 100); waitForIdle()
        onNodeWithText("The baby phone didn't allow this phone. Try again.").assertIsDisplayed()
        flow.stop()
    }

    @Test
    fun aRequestWhileListeningWakesTheNurseryScreen() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        p.step(12_000); waitForIdle()
        // Another phone uses an invite this baby phone offers.
        val second = p.phone("Ben's phone")
        val room = p.s.nursery.store.pairings.nursery!!.roomId
        val invite = PairingInvite.create(room)
        kotlinx.coroutines.runBlocking {
            p.s.server.backend.openInvite(room, p.s.nurseryPlatform.keys.getOrCreate(), p.s.nursery.store.deviceId, "Old Pixel", invite.claimToken)
        }
        p.s.nursery.store.updatePairings { all ->
            all.copy(nursery = all.nursery!!.copy(invites = all.nursery!!.invites + OpenInvite(
                invite.claimToken, Pairing.pairKey(room, invite.secret).b64u(), PairingVia.QR, p.s.clock() + 600_000,
            )))
        }
        p.test.backgroundScope.launch { second.parentPairing().joinWithScan(invite.link(), "Mila") }
        p.step(); waitForIdle()
        onNodeWithText("Ben's phone wants to listen").assertIsDisplayed()
        assertEquals("Ben's phone wants to listen", p.s.nurseryPlatform.notifier.pairingRequest)
        shot("15b-nursery-approve-listening")
        onNodeWithText("Allow").performClick()
        p.step(); p.step(2_000); waitForIdle()
        onNodeWithText("Ben's phone wants to listen").assertDoesNotExist()
        assertNull(p.s.nurseryPlatform.notifier.pairingRequest)
        assertEquals(1, second.store.pairings.parents.size)
    }

    /** The parent phone scans the QR code [flow] shows and starts waiting; returns its join. */
    private fun joinByLink(p: Phones, flow: NurseryPairingFlow): Deferred<ParentPairing> {
        val link = (flow.state.value as NurseryPairingState.Ready).invite.link()
        return p.test.backgroundScope.async { p.s.parent.parentPairing().joinWithScan(link, "Mila") }
    }

    @Test
    fun parentMonitorQuietAlertVideoAndLost() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        p.feed(Sounds.room(3_000))
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); shot("05-parent-quiet")

        p.feed(Sounds.cry(4_500)); waitForIdle()
        assertNotNull(p.s.parent.state.value.parent!!.ui.value.alert)
        shot("06-parent-alert")
        onNodeWithText("I'm going").performClick()
        waitForIdle()

        onNodeWithText("Watch").performClick()
        p.step(1_100); waitForIdle()
        assertTrue(p.s.nursery.state.value.nursery!!.ui.value.cameraOn)
        shot("07-parent-video")
        onNodeWithText("Watch").performClick(); p.step(1_000)

        p.feed(Sounds.room(12_000)); waitForIdle()
        p.s.server.reachable = false
        p.s.server.dropSocket(p.s.nursery.store.deviceId, notifyClient = true)
        p.step(5_000); waitForIdle(); shot("08-parent-reconnecting")
        p.step(31_000); waitForIdle(); shot("09-parent-lost")
    }

    /** After an alert, while the nursery plays only because of it: one line says so, with "Turn off". */
    @Test
    fun theAlertsSoundSaysSoAndStops() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        p.feed(Sounds.room(3_000))
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        p.feed(Sounds.cry(4_500)); waitForIdle()
        onNodeWithText("I'm going").performClick(); waitForIdle()
        onNodeWithText("sound off here", substring = true).assertExists()
        onNodeWithText("you're hearing the nursery", substring = true).assertDoesNotExist()
        onNodeWithText("Playing because of the alert").assertDoesNotExist()
        onNodeWithText("Unmute").performClick(); waitForIdle()
        onNodeWithText("Playing because of the alert").assertExists()
        shot("05h-parent-alert-sound")
        onNodeWithText("Turn off").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Playing because of the alert").assertDoesNotExist()
        assertFalse(p.s.parent.state.value.parent!!.ui.value.hearing)
    }

    /** A howl drops the volume slider itself, with one line saying why and "Back up" to the parent's volume. */
    @Test
    fun aHowlMovesTheVolumeSliderDownWithAWayBack() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        val parent = p.s.parent.state.value.parent!!
        parent.setMode(app.plainoss.babymonitor.session.ListenMode.LIVE)
        p.step()
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        val volume = SemanticsMatcher("volume slider") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo) != null }
        fun sliderAt() = onNode(volume).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].current
        assertEquals(1.5f, sliderAt(), 0.01f)
        onNodeWithText("Turned down", substring = true).assertDoesNotExist()

        // A feedback howl comes back from the nursery: a 1375 Hz tone growing 12 dB a second.
        val peer = p.s.parentPlatform.media.created.single()
        val howl = ShortArray(Sounds.RATE * 2) { i ->
            val t = i.toDouble() / Sounds.RATE
            (Math.pow(10.0, minOf(-6.0, -45 + 12 * t) / 20) * 32767 * kotlin.math.sin(2 * Math.PI * 1375 * t)).toInt().toShort()
        }
        for (i in howl.indices step 320) { peer.receivedAudio?.invoke(howl.copyOfRange(i, i + 320), 320); p.step(20) }
        waitForIdle()
        assertNotNull(parent.ui.value.loweredVolume)
        assertEquals(0.5f, sliderAt(), 0.01f, "the slider shows it plays quieter (at its low end)")
        onNodeWithText("Turned down: the phones were howling").assertIsDisplayed()
        shot("05g-parent-howl-lowered")

        onNodeWithText("Back up").performClick()
        waitForIdle()
        assertNull(parent.ui.value.loweredVolume)
        assertEquals(1.5f, sliderAt(), 0.01f)
        onNodeWithText("Turned down", substring = true).assertDoesNotExist()
    }

    /** What the nursery hears, on a Pixel-sized phone and on a small 360×640 dp one. */
    @Test
    fun parentMonitorShowsWhatTheNurseryHears() = runDesktopComposeUiTest(1080, 2340) { hearsShots("05b-parent-hears", "05c-parent-hears-crying") }

    @Test
    fun parentMonitorFitsASmallPhone() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        hearsShots("05d-parent-hears-small", "05e-parent-hears-crying-small")
        // Nothing scrolls: the bottom row is fully on screen.
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        val tonight = onNodeWithText("Tonight").fetchSemanticsNode().boundsInRoot
        assertTrue(tonight.bottom <= root.bottom, "the Tonight row fits ($tonight in $root)")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.hearsShots(talking: String, meter: String) {
        val p = Phones()
        p.pairAndStart()
        val classifier = p.s.nurseryPlatform.classifier
        classifier.hears = { 0.05f }
        classifier.alsoHears = { mapOf(0 to 0.8f) } // "Speech"
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); p.step()
        p.feed(Sounds.room(3_000)); waitForIdle()
        onNodeWithText("Hears: talking").assertExists()
        // What alerts is set in Settings; the monitor names it.
        onNodeWithText("Alerts: Crying").assertExists()
        onNodeWithText("Alert me for").assertDoesNotExist()
        shot(talking)
        // A moment of crying, too short to alert (a cry must go on for 1.5 s).
        classifier.hears = { 0.25f }
        classifier.alsoHears = { emptyMap() }
        p.feed(Sounds.room(1_000)); waitForIdle()
        classifier.hears = { 0.05f }
        assertNull(p.s.parent.state.value.parent!!.ui.value.alert)
        onNodeWithText("Hears: crying").assertExists()
        mainClock.advanceTimeBy(1_000); waitForIdle()
        shot(meter)
        // The setting turns it off; the parent stops asking.
        p.s.parent.updateSettings { it.copy(showHears = false) }
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Hears:", substring = true).assertDoesNotExist()
        assertNull(p.s.parent.state.value.parent!!.ui.value.hears)
    }

    /**
     * "Tap for details" on the Hears line: the top sounds, live while the sheet is open (day colours).
     */
    @Test
    fun hearsDetailsSheet() = runDesktopComposeUiTest(1080, 2340) { hearsDetailShots("05f-parent-hears-details", night = false) }

    /** The same on a small 360×640 dp phone, in night colours. */
    @Test
    fun hearsDetailsSheetFitsASmallPhoneAtNight() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        hearsDetailShots("05g-parent-hears-details-small-night", night = true)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.hearsDetailShots(name: String, night: Boolean) {
        val p = Phones()
        p.pairAndStart()
        p.s.parent.updateSettings { it.copy(nightOverride = night, nightOverrideUntil = p.s.clock() + 3_600_000) }
        val classifier = p.s.nurseryPlatform.classifier
        classifier.hears = { 0.15f } // "Baby cry, infant cry": a faint cry score, short of the alert line
        classifier.alsoHears = { mapOf(35 to 0.72f, 132 to 0.12f, 0 to 0.05f) } // Whistling, Music, Speech
        val parent = p.s.parent.state.value.parent!!
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); p.step()
        p.feed(Sounds.room(3_000)); waitForIdle()
        assertNull(parent.ui.value.top, "nothing asked for before the tap")
        onNodeWithText("Hears: other sounds").performClick()
        waitForIdle(); p.step(); waitForIdle()
        p.feed(Sounds.room(2_000)); waitForIdle()
        onNodeWithText("What the nursery hears").assertExists()
        onNodeWithText("Whistling").assertExists()
        onNodeWithText("70%").assertExists()
        onNodeWithText("Baby cry, infant cry").assertExists()
        onNodeWithText("Music").assertExists()
        onNodeWithText("15%").assertExists()
        mainClock.advanceTimeBy(1_000); waitForIdle()
        shot(name)
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        val title = onNodeWithText("What the nursery hears").fetchSemanticsNode().boundsInRoot
        val note = onNodeWithText("Sound names are detected automatically", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue(title.top >= root.top && note.bottom <= root.bottom, "the whole sheet fits ($title … $note in $root)")
        // Closing it stops the details; the Hears line goes on.
        onNodeWithContentDescription("Done").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Whistling").assertDoesNotExist()
        assertNull(parent.ui.value.top)
        onNodeWithText("Hears: other sounds").assertExists()
    }

    @Test
    fun testAlertShowsTheAlertOverlay() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        p.s.nursery.state.value.nursery!!.testAlert()
        p.step(); waitForIdle()
        shot("06b-parent-test-alert")
        onNodeWithText("I'm going").assertExists()
    }

    /**
     * Stop on the monitor stops this phone at once: the start screen, the baby phone's state line saying it still
     * listens, with "Stop it too"; "Stop it too" stops the baby phone and says so, in the same place.
     */
    @Test
    fun stopShowsTheStartScreenWithTheOffer() = runDesktopComposeUiTest(1080, 2340) {
        val (p, start) = stoppedParent("17-parent-stopped")
        onNodeWithText("Stop it too").performClick()
        p.step(); waitForIdle()
        assertNull(p.s.nursery.state.value.nursery, "the baby phone stopped")
        onNodeWithText("Both phones stopped", substring = true).assertIsDisplayed()
        shot("17b-parent-stopped-both")
        p.step(3_000); waitForIdle()
        onNodeWithText("Both phones stopped", substring = true).assertDoesNotExist()
        onNodeWithText("Old Pixel").assertIsDisplayed()
        onNodeWithText("Not listening · since", substring = true).assertIsDisplayed()
        onNodeWithText("Open Baby Monitor on Old Pixel and tap “Start listening”.").assertIsDisplayed()
        // Start gives way to what it waits for, in the same circle: nothing moves, nothing to tap.
        val waiting = onNodeWithText("Waiting for Old Pixel").assertIsDisplayed().assertHasNoClickAction()
        onNodeWithText("Listen to Old Pixel").assertDoesNotExist()
        val after = waiting.fetchSemanticsNode().boundsInRoot
        assertEquals(start.top, after.top, 1f, "the start button didn't move ($start, $after)")
        assertEquals(start.height, after.height, 1f, "the same size ($start, $after)")
        shot("17f-parent-stopped-both-after")
    }

    /** The same on a small 360×640 dp phone; Start during the offer monitors again and ends the offer. */
    @Test
    fun stopOfferFitsASmallPhoneAndStartMonitorsAgain() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        val (p, _) = stoppedParent("17c-parent-stopped-small")
        onNodeWithText("Listen to Old Pixel").performClick()
        p.step(1_500); waitForIdle()
        assertNotNull(p.s.parent.state.value.parent, "monitoring again")
        assertNull(p.s.parent.state.value.parentStopped)
        onNodeWithText("Stopped here", substring = true).assertDoesNotExist()
    }

    /** In German with large text (1.3×) on a small phone the offer shows whole; when it ends, the state line is back. */
    @Test
    fun stopOfferInGermanWithLargeText() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        val previous = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            val (p, start) = stoppedParent("17d-parent-stopped-de-large", fontScale = 1.3f)
            p.step(5_000); waitForIdle()
            onNodeWithText("Hier beendet", substring = true).assertDoesNotExist()
            onNodeWithText("Hört zu").assertIsDisplayed()
            val after = onNodeWithText("Auf Old Pixel hören").fetchSemanticsNode().boundsInRoot
            assertEquals(start.top, after.top, 1f, "the start button didn't move ($start, $after)")
            shot("17e-parent-stopped-de-large-after")
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    /**
     * Monitors, taps Stop, and checks (and shoots) the start screen with the offer, 3 of its 8 seconds gone.
     * Returns the phones and the start button's bounds.
     */
    private fun androidx.compose.ui.test.ComposeUiTest.stoppedParent(name: String, fontScale: Float = 1f): Pair<Phones, androidx.compose.ui.geometry.Rect> {
        val de = java.util.Locale.getDefault().language == "de"
        val listenTo = if (de) "Auf Old Pixel hören" else "Listen to Old Pixel"
        val offerText = if (de) "Hier beendet · Old Pixel hört weiter zu" else "Stopped here · Old Pixel is still listening"
        val stopTooText = if (de) "Dort auch beenden" else "Stop it too"
        val p = Phones()
        p.pairAndStart()
        p.feed(Sounds.room(2_000))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.625f, fontScale = fontScale)) { BabyMonitorApp(p.s.parent, FakeViews) }
        }
        waitForIdle()
        onNodeWithText(if (de) "Beenden" else "Stop").performClick()
        p.step(); waitForIdle()
        assertNull(p.s.parent.state.value.parent, "stopped without asking")
        assertNotNull(p.s.nursery.state.value.nursery, "the baby phone still listens")
        onNodeWithText(listenTo).assertExists()
        onNodeWithText(offerText, substring = true).assertIsDisplayed()
        p.step(3_000); waitForIdle()
        shot(name)
        // In place of the state line, under the name and above the start button, whole and on screen.
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        val chip = onNodeWithText("Old Pixel").fetchSemanticsNode().boundsInRoot
        val message = onNodeWithText(offerText, substring = true).fetchSemanticsNode().boundsInRoot
        val stopToo = onNodeWithText(stopTooText).fetchSemanticsNode().boundsInRoot
        val start = onNodeWithText(listenTo).fetchSemanticsNode().boundsInRoot
        assertTrue(message.top >= chip.bottom && stopToo.bottom <= root.bottom, "the offer is under the name, on screen ($chip, $message … $stopToo in $root)")
        assertTrue(stopToo.bottom <= start.top, "the offer doesn't cover the start button ($stopToo, $start)")
        // Buttons a finger can hit.
        val density = 2.625f
        assertTrue(stopToo.height >= 48 * density - 1, "Stop it too is at least 48 dp tall")
        return p to start
    }

    /**
     * The start screen in German with large text (1.3×) on a small phone, two baby phones, both not listening: the chip,
     * the state, the instruction and the round "Warte auf …" all show whole, the circle reachable by scrolling; when the
     * baby phone starts, Start takes its place, the same size.
     */
    @Test
    fun parentHomeInGermanWithLargeTextOnASmallPhone() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        val previous = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            val p = Phones()
            val tablet = p.phone("Tablet at home")
            p.pair(p.s.nursery)
            p.pair(tablet)
            p.step(47 * 60_000L)
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2.625f, fontScale = 1.3f)) { BabyMonitorApp(p.s.parent, FakeViews) }
            }
            waitForIdle()
            onNodeWithText("Eltern-Handy").performClick()
            waitForIdle(); p.step(); waitForIdle()
            assertNull(p.s.parent.state.value.parent)
            onNodeWithText("Tablet at home").assertIsDisplayed()
            onNodeWithText("Hört nicht zu · seit", substring = true).assertIsDisplayed()
            onNodeWithText("Öffne Baby Monitor auf Tablet at home und tippe auf „Zuhören starten“.").assertIsDisplayed()
            shot("18b-parent-home-de-large")
            val waiting = onNodeWithText("Warte auf Tablet at home").performScrollTo().assertIsDisplayed().assertHasNoClickAction()
            val root = onRoot().fetchSemanticsNode().boundsInRoot
            val circle = waiting.fetchSemanticsNode().boundsInRoot
            assertTrue(circle.left >= root.left && circle.right <= root.right, "the circle fits across ($circle in $root)")
            shot("18c-parent-home-de-large-bottom")
            // The tablet starts: Start, in the same circle.
            tablet.startNursery()
            p.step(5_000); waitForIdle()
            val start = onNodeWithText("Auf Tablet at home hören").assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            assertEquals(circle.height, start.height, 1f, "the same size ($circle, $start)")
            shot("18d-parent-home-de-large-start")
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    /**
     * Every launch opens on the choice, even with a baby phone listening and a mode used before; nothing starts until
     * Start. The start screens lead back to the choice with their back arrow.
     */
    @Test
    fun aParentPhoneOpensOnTheChoiceAndNeverStartsByItself() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pair(p.s.nursery)
        p.step(47 * 60_000L)
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Which phone is this?").assertExists()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Old Pixel").assertExists()
        onNodeWithText("Not listening · since", substring = true).assertExists()
        onNodeWithText("Open Baby Monitor on Old Pixel and tap “Start listening”.").assertExists()
        // Nothing to start: the circle says what it waits for, and isn't a button.
        onNodeWithText("Waiting for Old Pixel").assertExists().assertHasNoClickAction()
        onNode(hasText("Waiting for Old Pixel") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).assertDoesNotExist()
        onNodeWithText("Start").assertDoesNotExist()
        // One baby phone: its name is no switch, and last night isn't here (it's in Tonight on the monitor).
        onNode(hasClickLabel("Switch baby phone")).assertDoesNotExist()
        onNodeWithText("Last night").assertDoesNotExist()
        shot("18-parent-home-off")
        // Settings no longer switch the mode: the start screen's back arrow does.
        onNodeWithContentDescription("Settings").performClick()
        waitForIdle()
        onNodeWithText("+ Add a baby phone").assertExists()
        onNodeWithText("Change").assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        // The baby phone starts listening: Start within 5 s, and still nothing starts here by itself.
        p.s.nursery.startNursery()
        p.step(5_000); waitForIdle()
        onNodeWithText("Listen to Old Pixel").assertExists().assertHasClickAction()
        onNodeWithText("Waiting for Old Pixel").assertDoesNotExist()
        shot("18e-parent-home-listening")
        p.step(60_000); waitForIdle()
        assertNull(p.s.parent.state.value.parent, "no automatic start")
        onNodeWithContentDescription("Baby phone or parent phone").performClick()
        waitForIdle()
        onNodeWithText("Which phone is this?").assertExists()
    }

    /**
     * A session that ended without a Stop is said on the choice screen at the next launch; Start again leads to the
     * start screen with that baby phone, where Start monitors it (as always, only while it listens).
     */
    @Test
    fun aSessionThatDiedIsSaidOnTheChoiceScreen() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val room = p.pair(p.s.nursery)
        p.s.nursery.startNursery()
        p.s.parent.startParent(room)
        p.step(2_000)
        // The process dies; the app is opened again later.
        val record = p.s.parent.store.session
        p.s.parent.state.value.parent!!.stop()
        p.s.parent.store.session = record
        p.step(60 * 60_000L)
        val again = AppController(
            p.test.backgroundScope, p.s.parentPlatform, p.s.server.baseUrl, keepCallInBackground = false, ws = p.s.server, backend = p.s.server.backend,
        )
        setContent { Phone { BabyMonitorApp(again, FakeViews) } }
        waitForIdle()
        onNodeWithText("Which phone is this?").assertExists()
        onNodeWithText("Monitoring stopped unexpectedly at", substring = true).assertExists()
        onNodeWithText("The app was closed or the phone restarted. Nothing is being monitored now.").assertExists()
        assertNull(again.state.value.parent)
        shot("01b-mode-interrupted")
        onNodeWithText("Start again").performClick()
        waitForIdle(); p.step(1_500); waitForIdle()
        assertNull(again.state.value.parent, "nothing starts without Start")
        assertEquals(room, again.state.value.homePick)
        onNodeWithText("Listen to Old Pixel").performClick()
        p.step(1_500); waitForIdle()
        assertEquals(room, again.state.value.parent?.roomId)
        onNodeWithText("Live").assertExists()
    }

    /**
     * Two baby phones listening: the one used last is offered, the chip's sheet picks the other; the button names it
     * and says the other won't alert. While monitoring, the header (baby phone's name ▾) changes baby phone without Stop.
     */
    @Test
    fun twoBabyPhonesListeningAndSwitching() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val tablet = p.phone("Tablet at home")
        val home = p.pair(p.s.nursery)
        val away = p.pair(tablet)
        p.s.nursery.startNursery(); tablet.startNursery()
        p.step(1_000)
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(); waitForIdle()
        assertNull(p.s.parent.state.value.parent, "no automatic start")
        // Both listening: the one used last (here: paired last) is offered, the other named as not alerting.
        onNodeWithText("Listen to Tablet at home").assertExists()
        onNodeWithText("You hear one baby phone at a time. Old Pixel won't alert you.").assertExists()
        shot("19-parent-home-two")
        onNode(hasClickLabel("Switch baby phone")).performClick()
        waitForIdle()
        onNodeWithText("Which baby phone?").assertExists()
        onNodeWithText("+ Add a baby phone").assertExists()
        shot("19b-parent-home-sheet")
        onNodeWithText("Old Pixel").performClick()
        waitForIdle()
        onNodeWithText("Which baby phone?").assertDoesNotExist()
        onNodeWithText("You hear one baby phone at a time. Tablet at home won't alert you.").assertExists()
        // The pick stays while the states refresh.
        p.step(30_000); waitForIdle()
        onNodeWithText("Listen to Old Pixel").performClick()
        p.step(1_500); waitForIdle()
        assertEquals(home, p.s.parent.state.value.parent?.roomId)
        onNode(hasClickLabel("Switch baby phone")).performClick()
        waitForIdle(); p.step(); waitForIdle()
        shot("20-parent-switch")
        onNodeWithText("Tablet at home").performClick()
        p.step(1_500); waitForIdle()
        assertEquals(away, p.s.parent.state.value.parent?.roomId)
        assertNull(p.s.parent.state.value.parentStopped, "switching is not a Stop")
        onNodeWithText("Tablet at home").assertExists()
        onNodeWithText("Live").assertExists()
        assertEquals(0, p.s.nursery.state.value.nursery!!.ui.value.listeners.size)
    }

    /**
     * Two baby phones with the same name are told apart by their pairing order everywhere; the one monitored shows in
     * the switch list as it stands (here: stopped there, so not listening), never as "Monitoring". Switching to one
     * that isn't listening shows the start screen with it instead.
     */
    @Test
    fun theSwitchListSaysTheTruthAndTellsSameNamedPhonesApart() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val first = p.phone("iPhone")
        val second = p.phone("iPhone")
        val firstRoom = p.pair(first, name = "")
        val room = p.pair(second, name = "")
        first.startNursery(); second.startNursery()
        p.step(1_000)
        p.s.parent.startParent(room)
        p.step(1_500)
        // The second one is stopped there: this phone waits for it.
        second.stopSession()
        p.step(1_000)
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("The baby phone stopped listening").assertExists()
        onNodeWithText("Baby phone (2)").assertExists()
        onNode(hasClickLabel("Switch baby phone")).performClick()
        waitForIdle(); p.step(); waitForIdle()
        shot("20b-parent-switch-not-listening")
        onNode(hasText("Not listening · since", substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).assertExists()
        onNodeWithText("Monitoring").assertDoesNotExist()
        // The header behind the sheet, and its row.
        assertEquals(2, onAllNodesWithText("Baby phone (2)").fetchSemanticsNodes().size)
        // The other one, listening, can be picked: monitored at once.
        onNodeWithText("Listening").performClick()
        p.step(1_500); waitForIdle()
        assertEquals(firstRoom, p.s.parent.state.value.parent?.roomId)
        onNode(hasClickLabel("Switch baby phone")).performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Monitoring").assertExists()
        // Tapping the one already monitored just closes the list: nothing to switch to, the session goes on.
        val monitored = p.s.parent.state.value.parent
        onNodeWithText("Monitoring").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Monitoring").assertDoesNotExist()
        assertTrue(monitored === p.s.parent.state.value.parent, "the same session, not a restart")
        // Switching to the one not listening: no session waits for it, the start screen shows it.
        onNode(hasClickLabel("Switch baby phone")).performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNode(hasText("Not listening", substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).performClick()
        p.step(1_000); waitForIdle()
        assertNull(p.s.parent.state.value.parent)
        assertNull(p.s.parent.state.value.parentStopped, "switching is not a Stop")
        onNodeWithText("Baby phone (2)").assertExists()
        onNodeWithText("Waiting for Baby phone (2)").assertExists()
    }

    /**
     * Started while the baby phone isn't listening (it stopped in the second after Start): no session waits for it,
     * the start screen shows it at once, says so and offers Start once it listens. Nothing starts by itself.
     */
    @Test
    fun startingABabyPhoneThatIsntListeningShowsTheStartScreen() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pair(p.s.nursery)
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(); waitForIdle()
        p.s.parent.startParent(p.s.room)
        p.step(1_000); waitForIdle()
        assertNull(p.s.parent.state.value.parent)
        onNodeWithText("Not listening", substring = true).assertExists()
        onNodeWithText("Open Baby Monitor on Old Pixel and tap “Start listening”.").assertExists()
        onNodeWithText("Waiting for Old Pixel").assertExists().assertHasNoClickAction()
        shot("21-parent-home-not-listening")
        p.s.nursery.startNursery()
        p.step(6_000); waitForIdle()
        onNodeWithText("Listen to Old Pixel").assertIsDisplayed().assertHasClickAction()
        assertNull(p.s.parent.state.value.parent, "no automatic start")
    }

    /** Done after pairing: the name is kept, and the start screen shows the new baby phone. */
    @Test
    fun pairingDoneLeadsToTheStartScreenWithTheNewBabyPhone() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val tablet = p.phone("Tablet at home")
        p.pair(p.s.nursery)
        val room = p.pair(tablet, name = "")
        var done = false
        setContent { Phone { BmTheme(Moonlight) { ParentPairedScreen(p.s.parent, room, onDone = { done = true }) } } }
        waitForIdle()
        onNodeWithText("Paired").assertExists()
        onNode(hasSetTextAction()).performTextInput("Noah")
        onNodeWithText("Done").assertIsDisplayed().performClick()
        p.step(); waitForIdle()
        assertTrue(done)
        assertEquals(room, p.s.parent.state.value.homePick)
        assertEquals("Noah", p.s.parent.store.pairings.parent(room)?.babyName)
        assertNull(p.s.parent.state.value.parent, "nothing starts without Start")
    }

    /** This phone offline: said as this phone's problem, the baby phone may still listen; nothing to start. */
    @Test
    fun theStartScreenWhileThisPhoneIsOffline() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pair(p.s.nursery)
        p.s.nursery.startNursery()
        p.step(1_000)
        p.s.parentPlatform.device.online.value = false
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("This phone is offline").assertIsDisplayed()
        onNodeWithText("Check Wi‑Fi or mobile data. Old Pixel may still be listening.").assertIsDisplayed()
        onNodeWithText("Waiting for a connection").assertIsDisplayed().assertHasNoClickAction()
        onNodeWithText("Listen to Old Pixel").assertDoesNotExist()
        shot("18f-parent-home-offline")
        // Back online: asked at once, and Start.
        p.s.parentPlatform.device.online.value = true
        p.step(1_000); waitForIdle()
        onNodeWithText("Listening").assertIsDisplayed()
        onNodeWithText("Listen to Old Pixel").assertIsDisplayed().assertHasClickAction()
        assertNull(p.s.parent.state.value.parent, "no automatic start")
    }

    /** Online, but the server doesn't answer: "Couldn't check", tried again every few seconds; nothing to start. */
    @Test
    fun theStartScreenWhenTheServerDoesntAnswer() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pair(p.s.nursery)
        p.s.nursery.startNursery()
        p.step(1_000)
        p.s.server.reachable = false
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(1_000); waitForIdle()
        onNodeWithText("Couldn't check").assertIsDisplayed()
        onNodeWithText("Baby Monitor's server didn't answer. Trying again…").assertIsDisplayed()
        onNodeWithText("Trying again…").assertIsDisplayed().assertHasNoClickAction()
        shot("18g-parent-home-unanswered")
        p.s.server.reachable = true
        p.step(5_000); waitForIdle()
        onNodeWithText("Listen to Old Pixel").assertIsDisplayed().assertHasClickAction()
        assertNull(p.s.parent.state.value.parent, "no automatic start")
    }

    /** The first look: "Checking…" on the state line and in the circle, not a Start that may turn out wrong. */
    @Test
    fun theStartScreenWhileChecking() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pair(p.s.nursery)
        p.s.nursery.startNursery()
        p.step(1_000)
        p.s.server.devicesDelayMs = 3_000
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("Parent phone").performClick()
        waitForIdle(); p.step(); waitForIdle()
        assertEquals(2, onAllNodesWithText("Checking…").fetchSemanticsNodes().size, "the state line and the circle")
        onAllNodes(hasText("Checking…")).assertAll(hasNoClickAction())
        onNodeWithText("Listen to Old Pixel").assertDoesNotExist()
        shot("18h-parent-home-checking")
        p.step(3_000); waitForIdle()
        onNodeWithText("Listen to Old Pixel").assertIsDisplayed()
    }

    @Test
    fun nurseryHomeAfterStopping() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        p.s.nursery.stopSession()
        p.step(1_000)
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle()
        onNodeWithText("Baby phone").performClick()
        waitForIdle()
        shot("14-nursery-home")
        onNodeWithText("Start listening").assertExists()
        assertNull(p.s.nursery.state.value.nursery, "nothing starts by itself")
        onNodeWithContentDescription("Baby phone or parent phone").performClick()
        waitForIdle()
        onNodeWithText("Which phone is this?").assertExists()
    }

    @Test
    fun nurseryNightScreenWakes() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle(); shot("10-nursery-night")
        // A tap wakes the screen and shows the nursery's own controls.
        onNodeWithText("Listening").performClick()
        waitForIdle()
        onNodeWithText("Light").assertExists()
        shot("11-nursery-awake")
    }

    /** Two parent phones with no useful name are told apart on the baby phone, in pairing order. */
    @Test
    fun twoUnnamedParentPhonesAreToldApartOnTheBabyPhone() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val parents = listOf(p.phone("iPhone"), p.phone("iPhone"))
        val room = parents.map { app.plainoss.babymonitor.testkit.pairPhones(p.test.backgroundScope, p::step, p.s.nursery, it, "Mila").roomId }.first()
        p.s.nursery.startNursery()
        parents.forEach { it.startParent(room) }
        p.step(1_500)
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Parent phone").assertExists()
        onNodeWithText("Parent phone (2)").assertExists()
    }

    @Test
    fun theNurseryHeadlineSaysListeningOnlyWhileItIsTrue() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle()
        onNodeWithText("Listening").assertExists()
        // The internet goes: alerts can't reach anyone.
        p.s.server.reachable = false
        p.s.server.dropSocket(p.s.nursery.store.deviceId, notifyClient = true)
        p.step(1_000)
        waitForIdle()
        onNodeWithText("Not connected").assertExists()
        onNodeWithText("Listening").assertDoesNotExist()
        shot("10b-nursery-offline")
        p.s.server.reachable = true
        p.step(20_000)
        waitForIdle()
        onNodeWithText("Listening").assertExists()
        // The microphone stops delivering sound.
        p.s.nurseryPlatform.media.micDelivers = false
        p.step(12_000)
        waitForIdle()
        onNodeWithText("Can't hear the room").assertExists()
        onNodeWithText("Listening").assertDoesNotExist()
    }

    @Test
    fun aNurseryThatCantDetectSoundsShowsOnBothPhones() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.s.nurseryPlatform.classifier.loads = false
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle()
        onNodeWithText("The baby phone can't detect sounds", substring = true).assertExists()
        shot("15-parent-no-detection")
    }

    @Test
    fun theNurseryShowsItCantDetectSounds() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.s.nurseryPlatform.classifier.loads = false
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle()
        onNodeWithText("Sound detection couldn't start", substring = true).assertExists()
        shot("16-nursery-no-detection")
    }

    /** Not monitoring: "Alert me for" is in Alerts, and stores the choice for next time. */
    @Test
    fun settingsScreen() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        p.s.parent.stopSession()
        setContent { Phone { BmTheme(Moonlight) { SettingsScreen(p.s.parent, onBack = {}) } } }
        waitForIdle(); shot("13-settings")
        onNodeWithText("Show what the nursery hears").assertExists()
        onNode(hasText("Crying") and isSelectable()).assertIsSelected()
        onNodeWithText("Only when your baby cries.", substring = true).assertExists()
        onNode(hasText("Baby sounds") and isSelectable()).assertIsNotSelected().performClick()
        waitForIdle()
        assertEquals(AlertMode.BABY_SOUNDS, p.s.parent.store.settings.alerts)
        onNode(hasText("Baby sounds") and isSelectable()).assertIsSelected()
        onNode(hasText("Crying") and isSelectable()).assertIsNotSelected()
    }

    /**
     * Monitoring: Settings changes what the baby phone alerts for at once. "Any sound" alerts for a loud sound the
     * model doesn't call crying, and the monitor and the alert say so.
     */
    @Test
    fun settingsWhileMonitoringOnASmallPhone() = runDesktopComposeUiTest(SMALL_W, SMALL_H) {
        val p = Phones()
        p.pairAndStart()
        p.s.nurseryPlatform.classifier.hears = { 0.02f } // the model hears no crying
        val parent = p.s.parent.state.value.parent!!
        val nursery = p.s.nursery.state.value.nursery!!
        setContent { Phone { BabyMonitorApp(p.s.parent, FakeViews) } }
        waitForIdle(); p.step()
        p.feed(Sounds.room(10_000)); waitForIdle()
        onNodeWithContentDescription("Settings").performClick()
        waitForIdle(); p.step(); waitForIdle()
        onNode(hasText("Any sound") and isSelectable()).performScrollTo().performClick()
        p.step(); waitForIdle()
        assertEquals(AlertMode.ANY_SOUND, nursery.ui.value.alertMode, "the nursery got it")
        mainClock.advanceTimeBy(1_000); waitForIdle()
        shot("13b-settings-monitoring-small")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithText("Alerts: Any sound").assertExists()
        p.feed(Sounds.cry(4_000)); waitForIdle()
        assertEquals(AlertMode.ANY_SOUND, assertNotNull(parent.ui.value.alert).mode, "a loud sound alerts, whatever the model says")
        onNodeWithText("Sound in the nursery").assertExists()
        shot("06c-parent-alert-any-sound")
    }

    /** Paired screens keep their primary button visible on screen even when ReliabilityCard shows. */
    @Test
    fun pairedScreensKeepPrimaryActionOnScreen() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        val room = p.pair(p.s.nursery, name = "")
        p.s.parentPlatform.permissions.batteryOpt = true
        setContent { Phone { BmTheme(Moonlight) { ParentPairedScreen(p.s.parent, room, onDone = {}) } } }
        waitForIdle()
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        val done = onNodeWithText("Done").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(done.bottom <= root.bottom, "Done fits without scrolling ($done in $root)")
    }

    /** A second parent phone can be paired right from the listening screen without stopping monitoring. */
    @Test
    fun nurseryCanAddAnotherParentWhileListening() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        setContent { Phone { BabyMonitorApp(p.s.nursery, FakeViews) } }
        waitForIdle()
        onNodeWithText("Listening").performClick()
        waitForIdle()
        onNodeWithText("Add another phone").performClick()
        p.step(); waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Show a code instead").assertIsDisplayed().performClick()
        p.step(); waitForIdle(); p.step(); waitForIdle()
        onNodeWithText("Get a new code").assertIsDisplayed()
        assertNotNull(p.s.nursery.state.value.nursery, "nursery keeps listening while showing the code")
    }

    /** Settings can rename paired parent phones and baby phones inline. */
    @Test
    fun settingsRenamesPairedPhones() = runDesktopComposeUiTest(1080, 2340) {
        val p = Phones()
        p.pairAndStart()
        p.s.nursery.stopSession()
        p.s.nursery.setMode(app.plainoss.babymonitor.session.PhoneMode.BABY)
        val parentId = p.s.nursery.store.pairings.nursery!!.parents.single().id
        setContent { Phone { BmTheme(Moonlight) { SettingsScreen(p.s.nursery, onBack = {}) } } }
        waitForIdle()
        onNodeWithText("Rename").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextInput("Mom's phone")
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals("Mom's phone", p.s.nursery.store.pairings.nursery!!.parentNames[parentId])
        onNodeWithText("Mom's phone").assertIsDisplayed()
    }
}

/** A node whose tap is announced with [label], like the header's "Switch baby phone". */
private fun hasClickLabel(label: String) = SemanticsMatcher("click label = $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
