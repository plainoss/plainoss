package app.plainoss.speedometer.core

/**
 * One GNSS fix as the platform delivers it. Times are on the monotonic elapsed-realtime
 * clock in milliseconds, so wall-clock changes never disturb speed or durations.
 *
 * Optional values are null when the device did not report them. [satsUsed] and
 * [satsVisible] may also arrive separately through the satellite status callback; a null
 * here keeps the last count the engine has seen.
 */
data class LocationSample(
    val elapsedMs: Long,
    val lat: Double,
    val lon: Double,
    /** Horizontal accuracy radius (68 %) in meters. */
    val hAccM: Double,
    /** Doppler ground speed. */
    val speedMps: Double? = null,
    val speedAccMps: Double? = null,
    /** Course over ground, degrees clockwise from true north. */
    val bearingDeg: Double? = null,
    val bearingAccDeg: Double? = null,
    /** Altitude above mean sea level. */
    val altMslM: Double? = null,
    val vAccM: Double? = null,
    val satsUsed: Int? = null,
    val satsVisible: Int? = null,
)
