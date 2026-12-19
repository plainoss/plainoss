package app.plainoss.speedometer.ui.gauge

import androidx.compose.runtime.Immutable
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.gauge.GaugeScale
import app.plainoss.speedometer.state.SpeedState

/**
 * What every gauge style draws, derived once from [SpeedState]. Gauges are pure functions
 * of this model, so Numeral, Dial, Tape, Ambient, Float, HUD and PiP stay consistent.
 */
@Immutable
data class GaugeModel(
    /** Whole units as the digits show them; null shows "–". */
    val speed: Int?,
    /** Unrounded speed for needles and bars; null without a speed. */
    val speedMps: Double?,
    val unit: SpeedUnit,
    /** Alert limit in whole units; null when the alert is off. */
    val limit: Int?,
    val limitMps: Double?,
    /** Over the limit (after the engine's 2 s confirmation): red digits, edge pulse. */
    val over: Boolean,
    /** "+N over" while [over]. */
    val overBy: Int,
    /** No fix for over 3 s: dim the digits. */
    val dimmed: Boolean,
    /** Dial and tape range, chosen from recent speeds so it does not jump. */
    val scale: GaugeScale,
    /**
     * No speed because the receiver is still looking for a fix (or lost it): gauges show a
     * thin dash with a slow ring instead of digits. Callers clear it when location is off.
     */
    val acquiring: Boolean = speed == null,
    /** Last good course in degrees; null before the first one. */
    val headingDeg: Double? = null,
    /** The course is old (slow or no fix): show it dimmed. */
    val headingStale: Boolean = true,
    /** Smoothed altitude above sea level in meters; null without a usable one. */
    val altitudeM: Double? = null,
    /** Speed trend in m/s per second over the last few seconds; null when unknown. */
    val accelMps2: Double? = null,
) {
    companion object {
        fun from(state: SpeedState): GaugeModel {
            val unit = state.settings.unit
            val peak = maxOf(state.tripStats.maxMps, state.recent.peakMps)
            return GaugeModel(
                headingDeg = state.headingDeg,
                headingStale = state.headingStale,
                altitudeM = state.altitudeM,
                accelMps2 = state.displaySpeedMps?.let { GaugeMath.accel(state.recent.points, state.nowMs) },
                speed = state.displaySpeed,
                speedMps = state.displaySpeedMps,
                unit = unit,
                limit = state.settings.limitInUnit,
                limitMps = state.settings.limitMps,
                over = state.alert.over,
                overBy = state.overBy,
                dimmed = state.dimmed,
                scale = GaugeScale.forSpeeds(unit, peak, state.settings.limitMps),
            )
        }
    }
}
