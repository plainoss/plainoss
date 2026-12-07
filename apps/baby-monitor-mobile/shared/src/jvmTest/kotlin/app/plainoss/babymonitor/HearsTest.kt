package app.plainoss.babymonitor

import app.plainoss.babymonitor.noise.SoundCategories
import app.plainoss.babymonitor.protocol.Codec
import app.plainoss.babymonitor.protocol.Command
import app.plainoss.babymonitor.protocol.Hangup
import app.plainoss.babymonitor.protocol.Heard
import app.plainoss.babymonitor.protocol.HeardSound
import app.plainoss.babymonitor.noise.YamnetLabels
import app.plainoss.babymonitor.protocol.Status
import app.plainoss.babymonitor.session.CallState
import app.plainoss.babymonitor.session.NurseryPairingState
import app.plainoss.babymonitor.session.ParentEngine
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

/** "What the nursery hears" on the parent's screen: asked for, sent on change and throttled, through both engines. */
class HearsTest {
    private val speech = mapOf(0 to 0.8f) // "Speech"
    private val music = mapOf(132 to 0.7f) // "Music"
    private val door = mapOf(348 to 0.6f) // "Door"

    @Test
    fun nothingIsSentUntilTheParentShowsIt() = runTest {
        val s = setUp()
        val parent = parent(s)
        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(5_000))
        assertTrue(hearsStatuses(s).isEmpty(), "statuses carry nothing about what's heard")
        assertNull(parent.ui.value.hears)

        parent.setHearsShown(true)
        runCurrent()
        assertTrue(s.server.relayed.any { s.open(it).let { m -> m is Command && m.name == Command.HEARS && m.on } })
        assertEquals(Heard.TALKING, parent.ui.value.hears, "answered at once with what it hears now")

        s.nurseryPlatform.classifier.alsoHears = { emptyMap() }
        s.nurseryPlatform.classifier.hears = { 0.32f }
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.CRYING, parent.ui.value.hears)
    }

    @Test
    fun anUnchangingRoomCausesNoExtraTraffic() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(2_000))
        val before = statuses(s).size
        feed(s, Sounds.room(14_000))
        assertTrue(statuses(s).size - before <= 1, "talking for 14 s: no new status but the regular quiet one (${statuses(s).size - before})")
        assertEquals(Heard.TALKING, parent.ui.value.hears)
    }

    @Test
    fun changesGoOutAtMostOnceASecond() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        // A new sound every window, and windows twice a second (20 s of audio fed in 10 s): twice as many changes as sends.
        var i = 0
        s.nurseryPlatform.classifier.alsoHears = { listOf(speech, music, door)[i++ % 3] }
        val sentAt = mutableListOf<Long>()
        var seen = s.server.relayed.size
        val pcm = Sounds.room(20_000)
        var at = 0
        while (at < pcm.size) {
            s.nurseryPlatform.media.feed(pcm.copyOfRange(at, minOf(pcm.size, at + 1_600)))
            advanceTimeBy(50)
            runCurrent()
            at += 1_600
            s.server.relayed.drop(seen).forEach { m -> if (isHearsStatus(s, m)) sentAt += s.clock() }
            seen = s.server.relayed.size
        }
        assertTrue(i >= 19, "about 20 windows ($i)")
        assertTrue(sentAt.size in 9..11, "about one send a second over 10 s: ${sentAt.size}")
        sentAt.zipWithNext { a, b -> assertTrue(b - a >= 1_000, "sends ${b - a} ms apart") }
        assertIs<Heard>(parent.ui.value.hears)
    }

    @Test
    fun theBackgroundOrLeavingStopsIt() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.TALKING, parent.ui.value.hears)

        parent.setInBackground(true)
        runCurrent()
        assertNull(parent.ui.value.hears)
        val before = hearsStatuses(s).size
        s.nurseryPlatform.classifier.alsoHears = { music }
        feed(s, Sounds.room(3_000))
        assertEquals(before, hearsStatuses(s).size, "a phone in a pocket asks for nothing")

        parent.setInBackground(false)
        runCurrent()
        assertEquals(Heard.MUSIC, parent.ui.value.hears, "back on screen: asked again")

        parent.setHearsShown(false)
        runCurrent()
        assertNull(parent.ui.value.hears)
        val after = hearsStatuses(s).size
        s.nurseryPlatform.classifier.alsoHears = { door }
        feed(s, Sounds.room(3_000))
        assertEquals(after, hearsStatuses(s).size, "the setting turned off (or the screen left)")
    }

    @Test
    fun aParentThatLeavesNoLongerGetsIt() = runTest {
        val s = setUp()
        parent(s).setHearsShown(true)
        runCurrent()
        s.parent.stopSession()
        runCurrent()
        val before = hearsStatuses(s).size
        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(4_000))
        assertEquals(before, hearsStatuses(s).size)
    }

    @Test
    fun aCallEndingDoesNotStopIt() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        parent.setWatching(true)
        advanceTimeBy(2_000)
        assertEquals(CallState.LIVE, parent.ui.value.call)
        parent.setWatching(false)
        advanceTimeBy(80_000) // past the call's linger: it hangs up
        runCurrent()
        assertEquals(CallState.OFF, parent.ui.value.call)
        assertTrue(s.server.relayed.any { s.open(it) is Hangup }, "the nursery was told the call ended")
        s.nurseryPlatform.classifier.alsoHears = { music }
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.MUSIC, parent.ui.value.hears, "the screen is still open")
    }

    @Test
    fun aRestartedNurseryIsAskedAgain() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        s.nursery.stopSession()
        advanceTimeBy(2_000)
        s.nursery.startNursery()
        advanceTimeBy(1_500)
        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.TALKING, parent.ui.value.hears)
    }

    @Test
    fun theDetailsGoOutOnlyWhileTheSheetIsOpen() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        runCurrent()
        s.nurseryPlatform.classifier.alsoHears = { whistling }
        feed(s, Sounds.room(2_000))
        assertEquals(Heard.NOISE, parent.ui.value.hears)
        assertNull(parent.ui.value.top)
        assertTrue(topStatuses(s).isEmpty(), "the Hears line alone sends no top sounds")

        parent.setHearsDetailShown(true)
        runCurrent()
        assertTrue(hearsCommands(s).last().detail == true, "the parent asks for the details")
        val top = assertNotNull(parent.ui.value.top, "answered at once")
        assertEquals(listOf(HeardSound(35, 0.7f), HeardSound(132, 0.1f), HeardSound(0, 0.05f)), top, "best first, in steps of 0.05, none at 0")
        assertEquals(listOf("Whistling", "Music", "Speech"), top.map { YamnetLabels.name(it.i) })

        s.nurseryPlatform.classifier.alsoHears = { speech }
        feed(s, Sounds.room(2_000))
        assertEquals(listOf(HeardSound(0, 0.8f)), parent.ui.value.top, "live")

        parent.setHearsDetailShown(false)
        runCurrent()
        assertEquals(null, hearsCommands(s).last().detail, "closed: asked for the Hears line alone again")
        assertTrue(hearsCommands(s).last().on)
        assertNull(parent.ui.value.top)
        val before = topStatuses(s).size
        s.nurseryPlatform.classifier.alsoHears = { whistling }
        feed(s, Sounds.room(3_000))
        assertEquals(before, topStatuses(s).size, "no top sounds once the sheet is closed")
        assertEquals(Heard.NOISE, parent.ui.value.hears, "the Hears line goes on")
    }

    @Test
    fun theDetailsAreThrottledAndSentOnlyOnChange() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        parent.setHearsDetailShown(true)
        runCurrent()
        // Jitter below the 0.05 steps changes nothing.
        var i = 0
        s.nurseryPlatform.classifier.alsoHears = { mapOf(35 to if (i++ % 2 == 0) 0.71f else 0.72f, 132 to 0.12f) }
        feed(s, Sounds.room(2_000))
        val before = statuses(s).size
        feed(s, Sounds.room(14_000))
        assertTrue(statuses(s).size - before <= 1, "an unchanged room: no new status but the regular quiet one (${statuses(s).size - before})")

        // A different top sound every window (all "other sounds", so only the details change), windows twice a
        // second: about one send a second.
        var j = 0
        s.nurseryPlatform.classifier.alsoHears = { mapOf(listOf(35, 348, 349)[j++ % 3] to 0.6f) }
        val sentAt = mutableListOf<Long>()
        var seen = s.server.relayed.size
        val pcm = Sounds.room(20_000)
        var at = 0
        while (at < pcm.size) {
            s.nurseryPlatform.media.feed(pcm.copyOfRange(at, minOf(pcm.size, at + 1_600)))
            advanceTimeBy(50)
            runCurrent()
            at += 1_600
            s.server.relayed.drop(seen).forEach { m -> if ((s.open(m) as? Status)?.top != null) sentAt += s.clock() }
            seen = s.server.relayed.size
        }
        assertTrue(sentAt.size in 9..11, "about one send a second over 10 s: ${sentAt.size}")
        sentAt.zipWithNext { a, b -> assertTrue(b - a >= 1_000, "sends ${b - a} ms apart") }
    }

    @Test
    fun theDetailsSurviveAReconnectingNursery() = runTest {
        val s = setUp()
        val parent = parent(s)
        parent.setHearsShown(true)
        parent.setHearsDetailShown(true)
        runCurrent()
        s.nursery.stopSession()
        advanceTimeBy(2_000)
        s.nursery.startNursery()
        advanceTimeBy(1_500)
        s.nurseryPlatform.classifier.hears = { 0f }
        s.nurseryPlatform.classifier.alsoHears = { whistling }
        feed(s, Sounds.room(2_000))
        assertEquals(35, parent.ui.value.top?.first()?.i, "a restarted nursery is asked for the details again")
    }

    @Test
    fun theFieldsAreOptionalAndTolerateNewCategories() {
        assertNull(assertIs<Status>(Codec.decode("""{"t":"status","level":0.1}""")).hears)
        assertNull(assertIs<Status>(Codec.decode("""{"t":"status","hears":"something_new"}""")).hears, "a newer nursery's category")
        val s = assertIs<Status>(Codec.decode(Codec.encode(Status(hears = Heard.BREATHING))))
        assertEquals(Heard.BREATHING, s.hears)
        assertTrue("\"hears\":\"breathing\"" in Codec.encode(s))
        assertTrue("hears" !in Codec.encode(Status()))
        assertEquals(SoundCategories.CLASSES, 521)
        // The details are optional on both messages: left out unless asked for.
        assertNull(assertIs<Status>(Codec.decode("""{"t":"status","hears":"music"}""")).top)
        assertEquals(
            listOf(HeardSound(35, 0.7f), HeardSound(132, 0.1f)),
            assertIs<Status>(Codec.decode("""{"t":"status","top":[{"i":35,"s":0.7},{"i":132,"s":0.1}]}""")).top,
        )
        assertTrue("top" !in Codec.encode(Status(hears = Heard.MUSIC)))
        assertTrue("detail" !in Codec.encode(Command(Command.HEARS, true)))
        assertEquals(true, assertIs<Command>(Codec.decode(Codec.encode(Command(Command.HEARS, true, detail = true)))).detail)
        assertEquals(null, assertIs<Command>(Codec.decode("""{"t":"cmd","name":"hears","on":true}""")).detail)
    }

    private fun parent(s: Scenario): ParentEngine = s.parent.state.value.parent!!

    /** Whistling 0.72, Music 0.12, Speech 0.05, and a trace of Child speech. */
    private val whistling = mapOf(35 to 0.72f, 132 to 0.12f, 0 to 0.05f, 1 to 0.01f)

    private fun hearsCommands(s: Scenario) =
        s.server.relayed.mapNotNull { s.open(it) as? Command }.filter { it.name == Command.HEARS }

    private fun topStatuses(s: Scenario) = s.server.relayed.filter { (s.open(it) as? Status)?.top != null }

    private fun statuses(s: Scenario) = s.server.relayed.filter { s.open(it) is Status }

    private fun isHearsStatus(s: Scenario, text: String) = (s.open(text) as? Status)?.hears != null

    private fun hearsStatuses(s: Scenario) = s.server.relayed.filter { isHearsStatus(s, it) }

    private suspend fun TestScope.setUp(): Scenario {
        val s = Scenario(this)
        s.pair("Mila")
        s.nursery.startNursery()
        s.parent.startParent(s.room)
        runCurrent()
        advanceTimeBy(1_500)
        // A quiet room: nothing cry-like, so the nursery stays "quiet" and only its regular statuses go out.
        s.nurseryPlatform.classifier.hears = { 0f }
        return s
    }

    /** Feeds [pcm] to the nursery microphone in 100 ms chunks, in real time. */
    private fun TestScope.feed(s: Scenario, pcm: ShortArray) {
        var i = 0
        while (i < pcm.size) {
            val end = minOf(pcm.size, i + Sounds.RATE / 10)
            s.nurseryPlatform.media.feed(pcm.copyOfRange(i, end))
            advanceTimeBy(100)
            i = end
        }
        runCurrent()
    }
}
