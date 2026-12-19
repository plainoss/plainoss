package app.plainoss.speedometer.ui.pip

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.speak_no_speed
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.float.FixedText
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.SPEED_TWEEN_MS
import app.plainoss.speedometer.ui.gauge.SpeedBar
import app.plainoss.speedometer.ui.gauge.animatedSpeed
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val PIP_TAG = "pip_content"
const val PIP_DIGITS_TAG = "pip_digits"

/** Average advance of a condensed digit in em. */
private const val DIGIT_EM = 0.56f

/**
 * The main activity in picture-in-picture: a short, wide window with only the digits, the
 * unit and a thin limit bar, sized to the window so it reads at the smallest size. Red over
 * the limit, dim when the fix is stale, "–" without a speed. No other chrome.
 */
@Composable
fun PipContent(state: SpeedState, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val model = GaugeModel.from(state)
    val blank = model.speed == null || model.dimmed
    val shown = animatedSpeed(model.speed)
    val text = if (model.speed == null) SpeedFormat.BLANK else format.int(shown)
    val digitsColor by animateColorAsState(
        when {
            blank -> colors.dim
            model.over -> colors.red
            else -> colors.ink
        },
        tween(SPEED_TWEEN_MS),
        label = "pip-digits",
    )
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(Res.string.speak_no_speed)
    val unit = format.speedSymbol(model.unit).uppercase(format.locale)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(PIP_TAG),
        contentAlignment = Alignment.Center,
    ) {
        val barSpace = 10.dp
        val unitSize = min(maxHeight * 0.17f, 20.dp)
        val unitWidth = unitSize * (unit.length * 0.52f) + 6.dp
        val digits = maxOf(2, text.length)
        val digitSize = min((maxHeight - barSpace) * 0.82f, (maxWidth * 0.92f - unitWidth) / (digits * DIGIT_EM))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FixedText(text, digitSize, digitsColor, numeral = true, modifier = Modifier.alignByBaseline().testTag(PIP_DIGITS_TAG).semantics { contentDescription = spoken })
                FixedText(unit, unitSize, if (blank) colors.dim else colors.muted, numeral = false, modifier = Modifier.alignByBaseline().clearAndSetSemantics { })
            }
            SpeedBar(model, Modifier.fillMaxWidth().height(barSpace).padding(top = 3.dp), barHeight = 3.dp)
        }
    }
}
