package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.protocol.SessionState

/**
 * Turns the nursery's windows (one every half second, [WINDOW_MS]) into its state and alerts, for what the parent's
 * [mode] listens for. Time comes from the caller (monotonic), so results are deterministic. Not thread-safe: call from
 * one thread.
 *
 * - Crying: a window whose cry score ([ClassifierScores.cry]) reaches [CRY_THRESHOLD] is a hit. A cry alerts once two
 *   hits end at least [CRY_SPREAD_MS] apart within the last [CRY_WITHIN_MS]: a cry that goes on, while one stray sound
 *   (a door creak, a laugh, each scoring in two overlapping windows) doesn't.
 * - Baby sounds: crying as above, or a baby-sound score ([ClassifierScores.baby]) of [BABY_THRESHOLD] in [NEED] of
 *   [OF] windows a second apart.
 * - Any sound: [NEED] of the last [OF] seconds ([RoomLevel.takeSeconds], each counted once) [LOUDER_DB] above the
 *   room's usual level.
 *
 * An alert ends once nothing has been a hit for [QUIET_TO_END_MS]. Between alerts the state is
 * [SessionState.STIRRING] for [STIR_MS] after a hit (or, for Any sound, a second half as loud), else
 * [SessionState.QUIET].
 */
class AlertDetector(var mode: AlertMode = AlertMode.CRYING) {
    private class Window(val at: Long, val cry: Boolean, val baby: Boolean)

    private val recent = ArrayDeque<Window>()
    /** The last [OF] seconds of the room level: whether each was [LOUDER_DB] above the room. */
    private val seconds = ArrayDeque<Boolean>()
    private var lastHitAt = Long.MIN_VALUE / 2
    private var lastStirAt = Long.MIN_VALUE / 2
    private var now = 0L

    var alerting: Boolean = false
        private set

    val state: SessionState
        get() = when {
            alerting -> SessionState.ALERT
            now - lastStirAt < STIR_MS -> SessionState.STIRRING
            else -> SessionState.QUIET
        }

    enum class Change { STARTED, ENDED }

    /** One window at [nowMs]: the classifier's [scores] and the seconds of room level finished since the last window. */
    fun add(scores: ClassifierScores, newSeconds: FloatArray, nowMs: Long): Change? = add(scores.cry, scores.baby, newSeconds, nowMs)

    /**
     * One window at [nowMs] from its [cry] and [baby] scores ([ClassifierScores]) and [newSeconds]: the seconds finished
     * since the last window, each in dB above the room's usual level ([RoomLevel.takeSeconds]).
     */
    fun add(cry: Float, baby: Float, newSeconds: FloatArray, nowMs: Long): Change? {
        now = nowMs
        val w = Window(nowMs, cry >= CRY_THRESHOLD, baby >= BABY_THRESHOLD)
        recent.addLast(w)
        while (nowMs - recent.first().at > KEEP_MS) recent.removeFirst()
        for (above in newSeconds) {
            seconds.addLast(above >= LOUDER_DB)
            while (seconds.size > OF) seconds.removeFirst()
        }
        val hit = when (mode) {
            AlertMode.CRYING -> w.cry
            AlertMode.BABY_SOUNDS -> w.cry || w.baby
            AlertMode.ANY_SOUND -> newSeconds.any { it >= LOUDER_DB }
        }
        if (hit) lastHitAt = nowMs
        if (hit || (mode == AlertMode.ANY_SOUND && newSeconds.any { it >= LOUDER_DB / 2 })) lastStirAt = nowMs
        if (!alerting && starts()) {
            alerting = true
            return Change.STARTED
        }
        if (alerting && nowMs - lastHitAt >= QUIET_TO_END_MS) {
            alerting = false
            recent.clear()
            seconds.clear()
            return Change.ENDED
        }
        return null
    }

    private fun starts(): Boolean = when (mode) {
        AlertMode.CRYING -> crySpread()
        AlertMode.BABY_SOUNDS -> crySpread() || babySecondApart()
        AlertMode.ANY_SOUND -> seconds.count { it } >= NEED
    }

    /** Two cry hits at least [CRY_SPREAD_MS] apart, both within the last [CRY_WITHIN_MS]. */
    private fun crySpread(): Boolean {
        val hits = recent.filter { it.cry && now - it.at <= CRY_WITHIN_MS }
        return hits.size >= 2 && hits.last().at - hits.first().at >= CRY_SPREAD_MS
    }

    /** [NEED] baby-sound hits among the windows now, a second ago and two seconds ago (within a quarter window of each). */
    private fun babySecondApart(): Boolean =
        (0 until OF).count { k -> recent.any { abs(now - k * 1000L - it.at) < WINDOW_MS / 2 && it.baby } } >= NEED

    private fun abs(x: Long) = if (x < 0) -x else x

    companion object {
        /** The classifiers score a window this often (each window 0.975 s long, so they overlap by half). */
        const val WINDOW_MS = 500L

        /**
         * The cry score ([ClassifierScores.cry]) of a hit. Low, because a cry must hit twice [CRY_SPREAD_MS] apart:
         * the pair, not the line, keeps other sounds out (docs/noise-bench.md). YAMNet's class scores are
         * independent sigmoids; other sounds score near 0.
         */
        const val CRY_THRESHOLD = 0.2f
        const val CRY_SPREAD_MS = 1_500L
        const val CRY_WITHIN_MS = 2_500L

        /** The baby-sound score ([ClassifierScores.baby]) of a hit in [AlertMode.BABY_SOUNDS] (crying alerts too). */
        const val BABY_THRESHOLD = 0.15f

        /** How far above the room's usual level ([RoomLevel]) a second must be to count in [AlertMode.ANY_SOUND]. */
        const val LOUDER_DB = 15f

        const val NEED = 2
        const val OF = 3
        const val QUIET_TO_END_MS = 8_000L
        const val STIR_MS = 3_000L
        private const val KEEP_MS = 3_000L
    }
}
