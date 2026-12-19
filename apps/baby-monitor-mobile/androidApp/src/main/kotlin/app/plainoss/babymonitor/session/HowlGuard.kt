package app.plainoss.babymonitor.session

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The parent phone's answer to a howl ([app.plainoss.babymonitor.noise.HowlDetector]): it is near the nursery, its
 * speaker feeds the nursery microphone, and the loop gain is above 1. Any loop gain below 1 stops a howl, so the
 * guard cuts the playback gain at once, by [FIRST_CUT_DB] (never above [CAPPED_GAIN] while cut), holds it for
 * [HOLD_MS] after the last howl, then ramps back over [RAMP_MS]. A howl again within [RECUR_MS] cuts [STEP_DB]
 * deeper (down to [MAX_CUT_DB]); howls within [GRACE_MS] of a cut are the old one dying away. The parent can restore
 * the sound at once, and setting the volume by hand ends the cut too; this never changes their listening volume. Only
 * the parent's speaker is affected: alerts, alarms and the nursery's detection are not. Time is passed in, so it is
 * deterministic.
 */
class HowlGuard {
    private var depthDb = 0f
    private var lastHowlAt = Long.MIN_VALUE / 2
    private var lastCutAt = Long.MIN_VALUE / 2

    /** How far the playback is lowered now, in dB (0 = not at all). */
    var cutDb = 0f
        private set

    val active: Boolean get() = cutDb > 0f

    /** A howl was heard. Returns true when the cut changed. */
    fun onHowl(now: Long): Boolean {
        if (now - lastCutAt < GRACE_MS) return false
        depthDb = if (now - lastHowlAt < RECUR_MS) min(MAX_CUT_DB, max(depthDb, FIRST_CUT_DB) + STEP_DB) else FIRST_CUT_DB
        lastHowlAt = now
        lastCutAt = now
        cutDb = depthDb
        return true
    }

    /** Moves the ramp back on; call about once a second. Returns true when the cut changed. */
    fun tick(now: Long): Boolean {
        if (!active) return false
        val since = now - lastHowlAt - HOLD_MS
        if (since < 0) return false
        val next = depthDb * (1 - since.toFloat() / RAMP_MS)
        cutDb = if (next <= 0f) 0f else next
        return true
    }

    /** The parent wants full sound back now. */
    fun restore() {
        cutDb = 0f
    }

    /** [gain] (the listening volume) with the cut applied. */
    fun apply(gain: Float): Float = if (!active) gain else min(gain * 10f.pow(-cutDb / 20), CAPPED_GAIN)

    companion object {
        const val FIRST_CUT_DB = 12f
        const val STEP_DB = 6f
        const val MAX_CUT_DB = 30f
        /** While cut, the playback never plays louder than as received. */
        const val CAPPED_GAIN = 1f
        const val GRACE_MS = 2_000L
        const val HOLD_MS = 30_000L
        const val RAMP_MS = 10_000L
        const val RECUR_MS = 2 * 60_000L
    }
}
