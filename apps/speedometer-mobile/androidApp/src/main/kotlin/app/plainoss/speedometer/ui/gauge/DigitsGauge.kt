package app.plainoss.speedometer.ui.gauge

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.format.SpeedFormat
import app.plainoss.speedometer.gauge.GaugeModel
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.spokenSpeed
import app.plainoss.speedometer.ui.theme.DigitAdvanceEm
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt

/** How long the digits take to reach a new speed. */
const val SPEED_TWEEN_MS = 300

/** Test tag of the speed digits on the visible gauge. */
const val SPEED_DIGITS_TAG = "speed_digits"

/**
 * The Numeral gauge: gigantic tabular digits filling the box, with the unit underneath.
 * Red while over the limit (with a slow pulse), dimmed while the fix is stale, "–" when
 * there is no speed. The number tweens over [SPEED_TWEEN_MS] between fixes.
 *
 * The digit size follows the box, not the font scale: the number is the whole point of the
 * screen and must always fit. The unit label does follow the font scale.
 */
@Composable
fun DigitsGauge(
    model: GaugeModel,
    modifier: Modifier = Modifier,
    showUnit: Boolean = true,
    digitsTag: String? = SPEED_DIGITS_TAG,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val shown = animatedSpeed(model.speed)
    val text = if (model.speed == null) SpeedFormat.BLANK else format.int(shown)
    val target = when {
        model.speed == null || model.dimmed -> colors.dim
        model.over -> colors.red
        else -> colors.ink
    }
    val color = animatedColor(target)
    val pulse = if (model.over && !model.dimmed && !rememberReducedMotion()) pulseScale() else 1f
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(R.string.speak_no_speed)
    val density = LocalDensity.current

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val unitFont = 16.sp
        val unitSpace: Dp = if (showUnit) with(density) { unitFont.toDp() } + 10.dp else 0.dp
        val digits = maxOf(2, text.length)
        val byHeight = (maxHeight - unitSpace) * 0.9f
        val byWidth = maxWidth * 0.94f / (digits * DigitAdvanceEm)
        val size = min(byHeight, byWidth).coerceAtLeast(1.dp)
        // Dp -> sp through the density undoes the font scale for the digits.
        val fontSize = with(density) { size.toSp() }
        val boxWidth = maxWidth
        val boxHeight = maxHeight
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (model.speed == null) {
                BlankSpeed(
                    dashWidth = (size * 0.42f).coerceAtMost(boxWidth * 0.3f),
                    acquiring = model.acquiring,
                    spoken = spoken,
                    modifier = Modifier.size(boxWidth, size),
                    ringDiameter = min(min(boxWidth, boxHeight) * 0.62f, 240.dp),
                    digitsTag = digitsTag,
                )
            } else {
                Text(
                    text = text,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                        }
                        .then(if (digitsTag != null) Modifier.testTag(digitsTag) else Modifier)
                        .semantics { contentDescription = spoken },
                    color = color,
                    style = NumeralStyle.copy(
                        fontSize = fontSize,
                        lineHeight = fontSize,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (showUnit) {
                Text(
                    text = format.speedSymbol(model.unit),
                    modifier = Modifier.clearAndSetSemantics { },
                    color = if (model.dimmed || model.speed == null) colors.dim else colors.muted,
                    style = LabelStyle.copy(fontSize = unitFont, letterSpacing = 0.6.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

/** The displayed whole number: snaps on the first value, then tweens between fixes. */
@Composable
fun animatedSpeed(target: Int?): Int {
    val anim = remember { Animatable(target?.toFloat() ?: 0f) }
    var hadValue by remember { mutableStateOf(target != null) }
    val reduced = rememberReducedMotion()
    LaunchedEffect(target, reduced) {
        if (target == null) {
            hadValue = false
            return@LaunchedEffect
        }
        if (!hadValue || reduced) {
            anim.snapTo(target.toFloat())
            hadValue = true
        } else {
            anim.animateTo(target.toFloat(), tween(SPEED_TWEEN_MS, easing = LinearOutSlowInEasing))
        }
    }
    return anim.value.roundToInt()
}

@Composable
internal fun animatedColor(target: Color): Color {
    val reduced = rememberReducedMotion()
    val anim = remember { Animatable(target) }
    LaunchedEffect(target, reduced) {
        if (reduced) anim.snapTo(target) else anim.animateTo(target, tween(SPEED_TWEEN_MS))
    }
    return anim.value
}

@Composable
private fun pulseScale(): Float {
    val transition = rememberInfiniteTransition(label = "over-pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.025f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "over-pulse-scale",
    )
    return scale
}
