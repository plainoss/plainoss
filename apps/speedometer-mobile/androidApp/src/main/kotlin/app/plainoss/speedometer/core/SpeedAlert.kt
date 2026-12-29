package app.plainoss.speedometer.core

/**
 * Speed-alert state. Compared in whole display units, so "over" always agrees with the
 * digits: it triggers once the shown speed has been above the limit for 2 s and clears
 * only below limit − [SpeedUnit.alertHysteresis] (3 km/h, 2 mph, 2 kn), so hovering at the
 * limit never flaps.
 *
 * Side effects are exposed as monotonically increasing counters rather than one-shot
 * flags: the app remembers the last value it acted on and fires when a counter grows.
 * That survives StateFlow conflation and several observers (UI, service, overlay).
 */
data class SpeedAlert(
    val over: Boolean = false,
    /** Shown speed minus limit in whole units while [over], never negative; 0 otherwise. */
    val overBy: Int = 0,
    val aboveSinceMs: Long? = null,
    val lastChimeMs: Long? = null,
    /** Times the alert has triggered (for TalkBack's immediate announcement). */
    val crossings: Int = 0,
    /** Grows once per crossing when vibration is on. */
    val vibrations: Int = 0,
    /** Grows on a crossing when the chime is on and the last chime is ≥ 30 s ago. */
    val chimes: Int = 0,
) {
    /**
     * Next state for [speedMps] (null when there is no current speed) against [limitMps]
     * (null = alert off).
     */
    fun update(
        nowMs: Long,
        speedMps: Double?,
        limitMps: Double?,
        unit: SpeedUnit,
        vibrate: Boolean,
        chime: Boolean,
    ): SpeedAlert {
        if (speedMps == null || limitMps == null) return quiet()
        val shown = unit.display(speedMps)
        val limit = unit.display(limitMps)
        if (over) {
            if (unit.fromMps(speedMps) < limit - unit.alertHysteresis) return quiet()
            return copy(overBy = (shown - limit).coerceAtLeast(0))
        }
        if (shown <= limit) return copy(aboveSinceMs = null)
        val since = aboveSinceMs ?: nowMs
        if (nowMs - since < TRIGGER_AFTER_MS) return copy(aboveSinceMs = since)
        val ring = chime && (lastChimeMs == null || nowMs - lastChimeMs >= CHIME_INTERVAL_MS)
        return copy(
            over = true,
            overBy = shown - limit,
            aboveSinceMs = since,
            lastChimeMs = if (ring) nowMs else lastChimeMs,
            crossings = crossings + 1,
            vibrations = if (vibrate) vibrations + 1 else vibrations,
            chimes = if (ring) chimes + 1 else chimes,
        )
    }

    /** Not over, keeping the counters and chime timer. */
    fun quiet(): SpeedAlert = copy(over = false, overBy = 0, aboveSinceMs = null)

    companion object {
        const val TRIGGER_AFTER_MS = 2_000L
        const val CHIME_INTERVAL_MS = 30_000L
    }
}
