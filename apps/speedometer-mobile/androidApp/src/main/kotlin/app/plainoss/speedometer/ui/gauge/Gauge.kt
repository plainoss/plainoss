package app.plainoss.speedometer.ui.gauge

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.plainoss.speedometer.R
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.gauge.GaugeModel

/**
 * Draws [model] in [style]. Every style fills the box it is given, shows a thin dash (with
 * the acquiring rings) without a speed, dims while stale and shows the limit state. The
 * main number always carries [digitsTag] and the spoken speed.
 */
@Composable
fun Gauge(style: GaugeStyle, model: GaugeModel, modifier: Modifier = Modifier, digitsTag: String? = SPEED_DIGITS_TAG) {
    when (style) {
        GaugeStyle.Numeral -> DigitsGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Dial -> DialGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Tape -> TapeGauge(model, modifier, digitsTag = digitsTag)
        GaugeStyle.Ambient -> AmbientGauge(model, modifier, digitsTag = digitsTag)
    }
}

/**
 * Whether the live screen draws the limit bar under [this] style. Only Numeral needs it: the
 * Dial has its red arc and limit sign, the Tape its striped band and limit readout, and
 * Ambient its colour and "N under limit" line. Long-press opens the alert on every style.
 */
fun GaugeStyle.usesLimitBar(): Boolean = when (this) {
    GaugeStyle.Numeral -> true
    GaugeStyle.Dial, GaugeStyle.Tape, GaugeStyle.Ambient -> false
}

@StringRes
fun GaugeStyle.labelRes(): Int = when (this) {
    GaugeStyle.Numeral -> R.string.gauge_numeral
    GaugeStyle.Dial -> R.string.gauge_dial
    GaugeStyle.Tape -> R.string.gauge_tape
    GaugeStyle.Ambient -> R.string.gauge_ambient
}
