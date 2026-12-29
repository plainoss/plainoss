package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertDetectorTest {
    private var t = 0L

    /** One window, every half second like the classifiers. */
    /** [second]: a second of room level finished since the last window, in dB above the room. */
    private fun AlertDetector.window(cry: Float = 0f, baby: Float = 0f, second: Float? = null) =
        add(cry, baby, second?.let { floatArrayOf(it) } ?: FloatArray(0), t).also { t += AlertDetector.WINDOW_MS }

    private fun AlertDetector.quiet(seconds: Int) = List(seconds * 2) { window() }

    @Test
    fun aCryAlertsOnceItHitsTwiceAtLeastASecondAndAHalfApart() {
        val d = AlertDetector()
        assertNull(d.window(cry = 0.9f), "one window is not enough")
        assertNull(d.window(cry = 0.9f), "nor two overlapping ones (one stray sound scores in both)")
        assertNull(d.window(cry = 0.9f), "nor a second apart")
        assertEquals(AlertDetector.Change.STARTED, d.window(cry = 0.3f), "1.5 s apart: a cry that goes on")
        assertTrue(d.alerting)
        assertEquals(SessionState.ALERT, d.state)
    }

    @Test
    fun hitsTooFarApartDontAlert() {
        val d = AlertDetector()
        d.window(cry = 0.9f)
        repeat(5) { assertNull(d.window()) }
        assertNull(d.window(cry = 0.9f), "3 s apart: two separate sounds")
        assertFalse(d.alerting)
    }

    @Test
    fun anAlertEndsAfterEightQuietSecondsAndAHitKeepsItGoing() {
        val d = AlertDetector()
        repeat(4) { d.window(cry = 0.9f) }
        assertTrue(d.alerting)
        repeat(30) { i -> assertNull(d.window(cry = if (i % 10 == 9) 0.9f else 0f), "a hit every five seconds keeps it") }
        assertTrue(d.alerting)
        val changes = d.quiet(8)
        assertEquals(AlertDetector.Change.ENDED, changes.last(), "eight seconds after the last hit")
        assertEquals(1, changes.count { it != null })
        assertFalse(d.alerting)
    }

    @Test
    fun belowTheLineIsNoHit() {
        val d = AlertDetector()
        repeat(10) { assertNull(d.window(cry = AlertDetector.CRY_THRESHOLD - 0.01f)) }
        assertEquals(SessionState.QUIET, d.state)
    }

    @Test
    fun aHitShowsAsStirringForThreeSeconds() {
        val d = AlertDetector()
        d.window()
        assertEquals(SessionState.QUIET, d.state)
        d.window(cry = 0.3f)
        assertEquals(SessionState.STIRRING, d.state)
        repeat(5) { d.window() }
        assertEquals(SessionState.STIRRING, d.state, "2.5 s later")
        d.window()
        assertEquals(SessionState.QUIET, d.state, "3 s later")
    }

    @Test
    fun babySoundsAlertForTwoOfThreeWindowsASecondApart() {
        val d = AlertDetector(AlertMode.BABY_SOUNDS)
        assertNull(d.window(baby = 0.5f))
        assertNull(d.window(baby = 0.5f), "half a second later: the same sound in an overlapping window")
        assertEquals(AlertDetector.Change.STARTED, d.window(baby = 0.5f), "a second after the first")
    }

    @Test
    fun eachModeListensForItsOwnSounds() {
        fun alerts(mode: AlertMode, cry: Float = 0f, baby: Float = 0f, above: Float = 0f): Boolean {
            val d = AlertDetector(mode)
            return List(8) { i -> d.window(cry, baby, if (i % 2 == 1) above else null) }.any { it == AlertDetector.Change.STARTED }
        }
        assertTrue(alerts(AlertMode.CRYING, cry = 0.5f))
        assertFalse(alerts(AlertMode.CRYING, baby = 0.6f), "crying ignores babbling")
        assertTrue(alerts(AlertMode.BABY_SOUNDS, cry = 0.5f), "baby sounds include crying")
        assertTrue(alerts(AlertMode.BABY_SOUNDS, baby = 0.6f))
        assertFalse(alerts(AlertMode.BABY_SOUNDS, above = 30f), "not other noises")
        assertTrue(alerts(AlertMode.ANY_SOUND, above = 20f), "any sound: loudness above the room")
        assertFalse(alerts(AlertMode.ANY_SOUND, cry = 0.9f, above = 5f), "even a cry, if it is barely louder than the room")
    }

    @Test
    fun theModeCanChangeBetweenWindows() {
        val d = AlertDetector(AlertMode.CRYING)
        repeat(4) { assertNull(d.window(baby = 0.6f)) }
        d.mode = AlertMode.BABY_SOUNDS
        assertEquals(AlertDetector.Change.STARTED, d.window(baby = 0.6f), "the babbling already heard counts once it's listened for")
    }

    @Test
    fun theScoresComeFromTheClassifier() {
        val d = AlertDetector(AlertMode.BABY_SOUNDS)
        val babbling = ClassifierScores(FloatArray(SoundCategories.CLASSES).also { it[4] = 0.6f })
        assertNull(d.add(babbling, FloatArray(0), 0))
        assertEquals(AlertDetector.Change.STARTED, d.add(babbling, FloatArray(0), 1_000))
    }

    @Test
    fun anySoundCountsEachSecondOnce() {
        val d = AlertDetector(AlertMode.ANY_SOUND)
        // One loud second, however many windows report on it (the classifier asks twice a second), is one second.
        assertNull(d.window(second = 25f))
        repeat(4) { assertNull(d.window()) }
        // Then seconds come one by one: loud, quiet, quiet, loud is never 2 of the last 3.
        assertNull(d.window(second = 3f)); d.window()
        assertNull(d.window(second = 3f)); d.window()
        assertNull(d.window(second = 25f)); d.window()
        assertEquals(AlertDetector.Change.STARTED, d.window(second = 25f), "two of the last three seconds")
    }
}
