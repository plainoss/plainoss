package app.plainoss.speedometer.ui.gauge

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.plainoss.speedometer.R
import app.plainoss.speedometer.data.GaugeStyle

/**
 * Draws [model] in [style]. Every style fills the box it is given, shows "–" without a
 * speed, dims while stale and turns red over the limit.
 *
 * Dial, Tape and Ambient render the Numeral digits until their own composables exist
 * (DialGauge, TapeGauge, AmbientGauge in this package).
 */
@Composable
fun Gauge(style: GaugeStyle, model: GaugeModel, modifier: Modifier = Modifier, digitsTag: String? = SPEED_DIGITS_TAG) {
    when (style) {
        GaugeStyle.Numeral -> DigitsGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Dial -> DigitsGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Tape -> DigitsGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Ambient -> DigitsGauge(model, modifier, digitsTag = digitsTag)
    }
}

/** Whether [style] draws the limit bar under itself (Numeral) or shows the limit in its own way. */
fun GaugeStyle.usesLimitBar(): Boolean = when (this) {
    GaugeStyle.Numeral -> true
    GaugeStyle.Dial, GaugeStyle.Tape, GaugeStyle.Ambient -> true
}

@StringRes
fun GaugeStyle.labelRes(): Int = when (this) {
    GaugeStyle.Numeral -> R.string.gauge_numeral
    GaugeStyle.Dial -> R.string.gauge_dial
    GaugeStyle.Tape -> R.string.gauge_tape
    GaugeStyle.Ambient -> R.string.gauge_ambient
}
