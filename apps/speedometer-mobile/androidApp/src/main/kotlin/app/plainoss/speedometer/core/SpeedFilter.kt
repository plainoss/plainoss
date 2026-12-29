package app.plainoss.speedometer.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One speed reading for the filter: [mps] with standard deviation [sigmaMps].
 * [doppler] tells whether it came from the receiver's Doppler speed (whose accuracy also
 * drives the zero clamp) or from the distance between two fixes.
 */
data class SpeedMeasurement(val mps: Double, val sigmaMps: Double, val doppler: Boolean) {
    val variance: Double get() = sigmaMps * sigmaMps

    companion object {
        /** Doppler speed is trusted up to this accuracy. */
        const val MAX_DOPPLER_ACC_MPS = 2.5
        /** Assumed accuracy when the device reports Doppler speed without one. */
        const val UNKNOWN_DOPPLER_ACC_MPS = 1.0
        const val MIN_SIGMA_MPS = 0.3
        const val MIN_DERIVE_MS = 500L
        const val MAX_DERIVE_MS = 5_000L
        const val MAX_DERIVE_ACC_M = 25.0

        /**
         * Picks the reading for [sample]: Doppler when it is accurate enough (or its accuracy
         * is unknown), otherwise the displacement since [previous] when 0.5–5 s passed and
         * both fixes are within 25 m. Returns null when neither is usable.
         *
         * A displacement no larger than the worse fix's accuracy radius is indistinguishable
         * from position jitter, so it reads as 0 m/s rather than as a positive speed; without
         * this a parked phone would "drive" on jitter alone.
         */
        fun from(sample: LocationSample, previous: LocationSample?): SpeedMeasurement? {
            val doppler = sample.speedMps
            val acc = sample.speedAccMps
            if (doppler != null && doppler.isFinite() && (acc == null || acc <= MAX_DOPPLER_ACC_MPS)) {
                val sigma = max(acc ?: UNKNOWN_DOPPLER_ACC_MPS, MIN_SIGMA_MPS)
                return SpeedMeasurement(doppler.coerceAtLeast(0.0), sigma, doppler = true)
            }
            previous ?: return null
            val dtMs = sample.elapsedMs - previous.elapsedMs
            if (dtMs !in MIN_DERIVE_MS..MAX_DERIVE_MS) return null
            if (sample.hAccM > MAX_DERIVE_ACC_M || previous.hAccM > MAX_DERIVE_ACC_M) return null
            val dt = dtMs / 1000.0
            val d = Geo.distanceM(previous.lat, previous.lon, sample.lat, sample.lon)
            val sigma = max((sample.hAccM + previous.hAccM) / dt, MIN_SIGMA_MPS)
            val mps = if (d <= max(sample.hAccM, previous.hAccM)) 0.0 else d / dt
            return SpeedMeasurement(mps, sigma, doppler = false)
        }
    }
}

/**
 * One-dimensional Kalman filter on speed with a random-walk model: process noise
 * q = (2 m/s²)²·Δt, measurement noise r = σ². No further smoothing: the UI animates.
 *
 * Readings over 120 m/s are dropped. A reading implying more than 15 m/s² beyond its own
 * uncertainty is treated as a spike and dropped too; three in a row mean the filter is
 * the one that is wrong, so it re-seeds from the third.
 */
data class SpeedFilter(
    val speedMps: Double = 0.0,
    val variance: Double = 0.0,
    /** Time of the last accepted reading; null until the first one. */
    val updatedAtMs: Long? = null,
    val rejectStreak: Int = 0,
) {
    val isReady: Boolean get() = updatedAtMs != null

    fun update(elapsedMs: Long, m: SpeedMeasurement): SpeedFilter {
        if (!m.mps.isFinite() || m.mps > MAX_SPEED_MPS) return this
        val last = updatedAtMs ?: return SpeedFilter(m.mps, m.variance, elapsedMs)
        if (elapsedMs <= last) return this
        val dt = (elapsedMs - last) / 1000.0
        val jump = abs(m.mps - speedMps)
        if (jump > MAX_ACCEL_MPS2 * dt + 2 * m.sigmaMps) {
            return if (rejectStreak + 1 >= RESEED_AFTER) SpeedFilter(m.mps, m.variance, elapsedMs)
            else copy(rejectStreak = rejectStreak + 1)
        }
        val predicted = variance + PROCESS_NOISE * dt
        val gain = predicted / (predicted + m.variance)
        return SpeedFilter(
            speedMps = (speedMps + gain * (m.mps - speedMps)).coerceAtLeast(0.0),
            variance = (1 - gain) * predicted,
            updatedAtMs = elapsedMs,
        )
    }

    /** Standard deviation of the estimate. */
    val sigmaMps: Double get() = sqrt(variance)

    companion object {
        const val MAX_SPEED_MPS = 120.0
        const val MAX_ACCEL_MPS2 = 15.0
        const val PROCESS_NOISE = 4.0 // (2 m/s²)² per second
        const val RESEED_AFTER = 3

        /** Below this the display shows 0. */
        const val ZERO_CLAMP_MPS = 0.8

        /**
         * The speed to show: 0 below 0.8 m/s or below the Doppler accuracy
         * ([dopplerAccMps], null when unknown or not Doppler), else [filtered].
         */
        fun clamp(filtered: Double, dopplerAccMps: Double?): Double =
            if (filtered < ZERO_CLAMP_MPS || (dopplerAccMps != null && filtered < dopplerAccMps)) 0.0 else filtered
    }
}
