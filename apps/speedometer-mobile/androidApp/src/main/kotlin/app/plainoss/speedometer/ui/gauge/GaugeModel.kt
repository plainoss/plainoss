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
) {
    companion object {
        fun from(state: SpeedState): GaugeModel {
            val unit = state.settings.unit
            val peak = maxOf(state.tripStats.maxMps, state.recent.peakMps)
            return GaugeModel(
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
