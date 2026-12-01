package app.plainoss.speedometer.core

/** What the GPS pill shows: Searching (no or stale fix), Weak, or Good. */
enum class FixQuality {
    Searching,
    Weak,
    Good,
    ;

    companion object {
        const val GOOD_MAX_ACCURACY_M = 12.0
        const val GOOD_MIN_SATS = 6

        /**
         * Good needs accuracy ≤ 12 m and at least 6 satellites in the fix. When the device
         * never reports satellites ([satsUsed] null, or 0 alongside a fix, which a real GNSS fix
         * cannot have and only emulators and some chipsets without GnssStatus report) accuracy
         * alone decides.
         */
        fun of(hAccM: Double?, satsUsed: Int?, stale: Boolean): FixQuality = when {
            stale || hAccM == null -> Searching
            hAccM <= GOOD_MAX_ACCURACY_M && (satsUsed == null || satsUsed <= 0 || satsUsed >= GOOD_MIN_SATS) -> Good
            else -> Weak
        }
    }
}
