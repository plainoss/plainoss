package app.plainoss.speedometer.service

/** Speed-alert side effects; the session fires them when the engine's alert counters grow. */
interface AlertSink {
    /** Two short pulses, once per crossing. */
    fun vibrate()

    /** A soft tone that ducks music, at most every 30 s (the engine enforces the interval). */
    fun chime()
}
