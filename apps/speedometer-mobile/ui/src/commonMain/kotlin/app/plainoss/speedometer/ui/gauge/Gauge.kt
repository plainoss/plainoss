package app.plainoss.speedometer.ui.gauge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.gauge_ambient
import app.plainoss.speedometer.resources.gauge_dial
import app.plainoss.speedometer.resources.gauge_numeral
import app.plainoss.speedometer.resources.gauge_tape
import org.jetbrains.compose.resources.StringResource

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

fun GaugeStyle.labelRes(): StringResource = when (this) {
    GaugeStyle.Numeral -> Res.string.gauge_numeral
    GaugeStyle.Dial -> Res.string.gauge_dial
    GaugeStyle.Tape -> Res.string.gauge_tape
    GaugeStyle.Ambient -> Res.string.gauge_ambient
}
