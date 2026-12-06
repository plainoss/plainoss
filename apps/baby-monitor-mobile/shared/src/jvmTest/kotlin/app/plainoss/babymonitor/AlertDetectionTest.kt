package app.plainoss.babymonitor

import app.plainoss.babymonitor.night.NightEvent
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.protocol.Alert
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.NurseryProblem
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.babymonitor.protocol.SettingsMsg
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.session.NoticeStrings
import app.plainoss.babymonitor.session.NoticeTone
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.parentNotice
import app.plainoss.babymonitor.testkit.Scenario
import app.plainoss.babymonitor.testkit.Sounds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Alert detection through both engines, with the fake classifier standing in for YAMNet. */
class AlertDetectionTest {

    @Test
    fun theClassifierDecidesAlertsNotLoudness() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        val classifier = s.nurseryPlatform.classifier
        assertTrue(classifier.running)
        classifier.hears = { 0.05f }
        feed(s, Sounds.cry(5_500)) // ends mid-burst
        assertNull(parent.ui.value.alert, "loud, but the model doesn't call it a cry")
        assertTrue(s.nursery.state.value.nursery!!.ui.value.level > 0.5f, "the meter still shows it")
        classifier.hears = { 0.7f }
        feed(s, Sounds.room(1_000))
        assertNull(parent.ui.value.alert, "one cry window is not enough")
        feed(s, Sounds.room(1_000))
        assertNotNull(parent.ui.value.alert, "two of three windows raise the alert")
        classifier.hears = { 0.05f }
        feed(s, Sounds.room(10_000))
        assertNull(parent.ui.value.alert, "eight quiet seconds end it")
    }

    @Test
    fun cryingTheDefaultIgnoresBabbling() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        assertEquals(AlertMode.CRYING, s.nursery.state.value.nursery!!.ui.value.alertMode)
        s.nurseryPlatform.classifier.hears = { 0.02f }
        s.nurseryPlatform.classifier.alsoHears = { mapOf(BABBLING to 0.8f) }
        feed(s, Sounds.room(5_000))
        assertNull(parent.ui.value.alert, "babbling isn't crying")
    }

    @Test
    fun babySoundsAlertForBabblingButNotForADog() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        val nursery = s.nursery.state.value.nursery!!
        parent.setAlertMode(AlertMode.BABY_SOUNDS)
        runCurrent()
        assertEquals(AlertMode.BABY_SOUNDS, nursery.ui.value.alertMode)
        assertEquals(AlertMode.BABY_SOUNDS, s.nursery.store.settings.alerts, "the nursery keeps it")
        assertEquals(AlertMode.BABY_SOUNDS, s.parent.store.settings.alerts, "and so does the parent")
        val classifier = s.nurseryPlatform.classifier
        classifier.hears = { 0.02f }
        classifier.alsoHears = { mapOf(DOG to 0.9f) }
        feed(s, Sounds.room(5_000))
        assertNull(parent.ui.value.alert, "a dog isn't the baby")
        classifier.alsoHears = { mapOf(BABBLING to 0.8f) }
        feed(s, Sounds.room(3_000))
        val alert = assertNotNull(parent.ui.value.alert)
        assertEquals(AlertMode.BABY_SOUNDS, alert.mode)
        assertTrue(s.parentPlatform.notifier.shown.any { it.first == "Mila is making sounds" })
        classifier.alsoHears = { emptyMap() }
        feed(s, Sounds.room(10_000))
        assertNull(parent.ui.value.alert)
        val logged = parent.ui.value.events.filterIsInstance<NightEvent.Alert>().single()
        assertEquals(AlertMode.BABY_SOUNDS, logged.mode)
    }

    @Test
    fun anySoundAlertsForWhatIsLouderThanTheRoomWhateverTheModelSays() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        parent.setAlertMode(AlertMode.ANY_SOUND)
        runCurrent()
        s.nurseryPlatform.classifier.hears = { 0.02f } // the model hears no crying at all
        feed(s, Sounds.room(10_000))
        assertNull(parent.ui.value.alert, "a quiet room")
        feed(s, Sounds.cry(4_000))
        val alert = assertNotNull(parent.ui.value.alert, "loud: an alert, model or not")
        assertEquals(AlertMode.ANY_SOUND, alert.mode)
        assertTrue(s.parentPlatform.notifier.shown.any { it.first == "Sound in the nursery" })
        feed(s, Sounds.room(10_000))
        assertNull(parent.ui.value.alert, "quiet again: it ends")
    }

    @Test
    fun theNurseryStartsWithTheLastModeItWasSent() = runTest {
        val s = setUp()
        s.parent.state.value.parent!!.setAlertMode(AlertMode.BABY_SOUNDS)
        runCurrent()
        // The nursery restarts its session while the parent is away: it uses what it stored, before any parent says so.
        s.parent.stopSession()
        s.nursery.stopSession()
        runCurrent()
        s.nursery.startNursery()
        runCurrent()
        val nursery = s.nursery.state.value.nursery!!
        assertEquals(AlertMode.BABY_SOUNDS, nursery.ui.value.alertMode)
        s.nurseryPlatform.classifier.hears = { 0.02f }
        s.nurseryPlatform.classifier.alsoHears = { mapOf(BABBLING to 0.8f) }
        feed(s, Sounds.room(3_000))
        assertEquals(SessionState.ALERT, nursery.ui.value.state, "babbling alerts in the stored mode")
    }

    @Test
    fun theModeTravelsAndToleratesNewValues() {
        assertTrue("\"alertMode\":\"baby\"" in Codec.encode(SettingsMsg(AlertMode.BABY_SOUNDS)))
        assertEquals(AlertMode.CRYING, assertIs<SettingsMsg>(Codec.decode("""{"t":"settings","alertMode":"something_new"}""")).alertMode)
        assertEquals(AlertMode.CRYING, assertIs<Alert>(Codec.decode("""{"t":"alert","startedAt":1,"mode":"something_new"}""")).mode)
    }

    @Test
    fun aSoftCryShowsAsStirring() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        s.nurseryPlatform.classifier.hears = { 0.25f }
        feed(s, Sounds.room(2_000))
        assertEquals(SessionState.STIRRING, parent.ui.value.state)
        assertNull(parent.ui.value.alert)
        s.nurseryPlatform.classifier.hears = { 0.02f }
        feed(s, Sounds.room(4_000))
        assertEquals(SessionState.QUIET, parent.ui.value.state)
    }

    @Test
    fun aModelThatFailsToLoadIsAProblemOnBothPhones() = runTest {
        val s = setUp { s -> s.nurseryPlatform.classifier.loads = false }
        val nursery = s.nursery.state.value.nursery!!.ui.value
        assertEquals(NurseryProblem.DETECTION, nursery.problem)
        val parent = s.parent.state.value.parent!!
        assertEquals(NurseryProblem.DETECTION, parent.ui.value.nurseryProblem)
        val warnings = s.parentPlatform.notifier.shown.filter { it.second == AlarmKind.WARNING }
        assertEquals(listOf("The baby phone can't detect sounds"), warnings.map { it.first }, "warned once")
        assertEquals(listOf(AlarmKind.WARNING), s.parentPlatform.sound.chimes)
        feed(s, Sounds.room(5_000))
        assertEquals(1, s.parentPlatform.notifier.shown.count { it.second == AlarmKind.WARNING }, "not again with every status")
        val notice = parentNotice(parent.ui.value, "Mila", s.clock(), NoticeStrings()) { "" }
        assertEquals("The baby phone can't detect sounds", notice.title)
        assertEquals(NoticeTone.ALARM, notice.tone)
    }

    @Test
    fun aClassifierThatStopsAnsweringIsAProblemUntilItRecovers() = runTest {
        val s = setUp()
        val parent = s.parent.state.value.parent!!
        val classifier = s.nurseryPlatform.classifier
        feed(s, Sounds.room(3_000))
        assertNull(parent.ui.value.nurseryProblem)
        classifier.hangs = true
        feed(s, Sounds.room(9_000))
        assertNull(parent.ui.value.nurseryProblem, "a few slow windows are fine")
        feed(s, Sounds.room(3_000))
        assertEquals(NurseryProblem.DETECTION, parent.ui.value.nurseryProblem, "ten seconds of audio without a result")
        classifier.hangs = false
        feed(s, Sounds.room(2_000))
        assertNull(parent.ui.value.nurseryProblem, "results again: the problem clears")
        assertNull(s.nursery.state.value.nursery!!.ui.value.problem)
    }

    @Test
    fun aMicrophoneFailureIsReportedToTheParent() = runTest {
        val s = setUp { s -> s.nurseryPlatform.media.micAvailable = false }
        assertEquals(NurseryProblem.MICROPHONE, s.nursery.state.value.nursery!!.ui.value.problem)
        assertEquals(NurseryProblem.MICROPHONE, s.parent.state.value.parent!!.ui.value.nurseryProblem)
        assertTrue(s.parentPlatform.notifier.shown.any { it.first == "The baby phone can't use its microphone" })
    }

    @Test
    fun theProblemFieldIsOptionalAndToleratesNewValues() {
        assertNull(assertIs<Status>(Codec.decode("""{"t":"status","level":0.1}""")).problem)
        assertNull(assertIs<Status>(Codec.decode("""{"t":"status","problem":"something_new"}""")).problem, "a newer nursery's problem isn't a lost status")
        assertTrue("\"problem\":\"detection\"" in Codec.encode(Status(problem = NurseryProblem.DETECTION)))
        assertTrue("problem" !in Codec.encode(Status()))
    }

    private companion object {
        const val BABBLING = 4
        const val DOG = 69
    }

    private suspend fun TestScope.setUp(before: (Scenario) -> Unit = {}): Scenario {
        val s = Scenario(this)
        before(s)
        s.pair("Mila")
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_500)
        return s
    }

    /** Feeds [pcm] to the nursery microphone in 100 ms chunks, in real time. */
    private fun TestScope.feed(s: Scenario, pcm: ShortArray) {
        val chunk = Sounds.RATE / 10
        var i = 0
        while (i < pcm.size) {
            val end = minOf(pcm.size, i + chunk)
            s.nurseryPlatform.media.feed(pcm.copyOfRange(i, end))
            advanceTimeBy(100)
            i = end
        }
        runCurrent()
    }
}
