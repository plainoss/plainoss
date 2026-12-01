package app.plainoss.speedometer.ui.pip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.gauge.DigitsGauge
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.LimitBar
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val PIP_TAG = "pip_content"

/** The main activity while in picture-in-picture: just the digits and the limit bar. */
@Composable
fun PipContent(state: SpeedState, modifier: Modifier = Modifier) {
    val model = GaugeModel.from(state)
    Column(modifier.fillMaxSize().background(SpeedTheme.colors.background).padding(8.dp).testTag(PIP_TAG)) {
        DigitsGauge(model, Modifier.weight(1f).fillMaxWidth())
        LimitBar(model, Modifier.fillMaxWidth())
    }
}
