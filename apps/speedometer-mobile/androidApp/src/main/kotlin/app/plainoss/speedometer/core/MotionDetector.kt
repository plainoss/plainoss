package app.plainoss.speedometer.core

/**
 * Moving/stopped with hysteresis: moving after two consecutive fixes above 1.4 m/s,
 * stopped once speed stays below 0.8 m/s for 5 s. In between the state holds.
 */
data class MotionDetector(
    val moving: Boolean = false,
    /** Consecutive fixes above the start threshold while stopped. */
    val fastStreak: Int = 0,
    /** Since when speed has been below the stop threshold while moving. */
    val slowSinceMs: Long? = null,
) {
    fun update(elapsedMs: Long, speedMps: Double): MotionDetector = if (moving) {
        when {
            speedMps >= STOP_MPS -> MotionDetector(moving = true)
            slowSinceMs == null -> copy(slowSinceMs = elapsedMs)
            elapsedMs - slowSinceMs >= STOP_AFTER_MS -> MotionDetector(moving = false)
            else -> this
        }
    } else {
        val streak = if (speedMps > START_MPS) fastStreak + 1 else 0
        if (streak >= START_FIXES) MotionDetector(moving = true) else MotionDetector(fastStreak = streak)
    }

    companion object {
        const val START_MPS = 1.4
        const val START_FIXES = 2
        const val STOP_MPS = 0.8
        const val STOP_AFTER_MS = 5_000L
    }
}
