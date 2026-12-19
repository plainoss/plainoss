package app.plainoss.speedometer.ui.gauge

import app.plainoss.speedometer.R

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.res.stringResource

/**
 * The Dial gauge: a 270° instrument arc with fine ticks and labels re-cut for the unit
 * (from [GaugeModel.scale]), an amber progress arc, a needle on a light spring, the limit
 * as a red arc from the limit up with a marker on the rim, a round limit sign under the
 * hub, and the digits in the hub. Red past the limit, dim while stale, a dash without speed.
 *
 * Geometry follows a 290-unit square so every part scales with the box; text sizes come
 * from the box too, never from the font scale.
 */
@Composable
fun DialGauge(model: GaugeModel, modifier: Modifier = Modifier, digitsTag: String? = SPEED_DIGITS_TAG) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val tickPaths = remember { DialPaths() }
    val measurer = rememberTextMeasurer(cacheSize = 64)

    val needle = remember { Animatable(model.speedMps?.let { model.unit.fromMps(it).toFloat() } ?: 0f) }
    val target = model.speedMps?.let { model.unit.fromMps(it).toFloat() } ?: 0f
    LaunchedEffect(target, reduced) {
        if (reduced) needle.snapTo(target) else needle.animateTo(target, spring(NEEDLE_DAMPING, NEEDLE_STIFFNESS))
    }
    val fullScale by animateFloatAsState(
        model.scale.fullScale.toFloat(),
        if (reduced) snap() else tween(600),
        label = "dial-scale",
    )
    val blank = model.speed == null
    val accent = animatedColor(
        when {
            blank || model.dimmed -> colors.dim
            model.over -> colors.red
            else -> colors.amber
        },
    )
    val digitsColor = animatedColor(
        when {
            blank || model.dimmed -> colors.dim
            model.over -> colors.red
            else -> colors.ink
        },
    )
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(R.string.speak_no_speed)
    val shown = animatedSpeed(model.speed)
    val limit = model.limit
    val labels = remember(model.scale, format) { model.scale.ticks.filter { it.labelled }.associate { it.value to format.int(it.value) } }
    val limitText = limit?.let { format.int(it) }
    val overText = if (model.over && !model.dimmed && !blank) stringResource(R.string.over_by, format.int(model.overBy)) else null
    val unitText = format.speedSymbol(model.unit).uppercase(format.locale)

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        val u = with(density) { side.toPx() } / VIEW
        fun sp(units: Float) = with(density) { (units * u).toSp() }
        val labelStyle = TextStyle(
            fontFamily = NumeralStyle.fontFamily,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
            fontSize = sp(12.5f),
            color = colors.muted,
        )
        val signStyle = labelStyle.copy(fontWeight = FontWeight.SemiBold, fontSize = sp(14f), color = colors.ink)

        Canvas(Modifier.size(side).clearAndSetSemantics { }) {
            val c = center
            val fraction = (needle.value / fullScale).coerceIn(-0.01f, 1.02f)
            val limitFraction = limit?.let { (it / fullScale).coerceIn(0f, 1f) }
            drawArcs(c, u, fraction, limitFraction, accent, colors.track, colors.red)
            drawTicks(c, u, model, fullScale, limit, labels, measurer, labelStyle, colors.red, colors.muted, tickPaths)
            if (limitFraction != null && limitText != null) {
                drawLimitMarker(c, u, limitFraction, colors.red, tickPaths.marker)
                drawLimitSign(c, u, limitText, measurer, signStyle, colors.background, colors.red)
            }
            drawNeedle(c, u, GaugeMath.dialAngle(fraction), accent, tickPaths.needle)
            drawCircle(colors.surface1, HUB_R * u, c)
            drawCircle(colors.line, HUB_R * u, c, style = Stroke(1f * u))
        }

        // The hub: digits (or the dash) with the unit, or "+N over" while over the limit.
        Column(
            Modifier.size(side * (2 * HUB_R / VIEW)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val numberSize = sp(50f)
            if (blank) {
                BlankSpeed(
                    dashWidth = side * (34f / VIEW),
                    acquiring = model.acquiring,
                    spoken = spoken,
                    modifier = Modifier.size(side * (2 * HUB_R / VIEW), side * (50f / VIEW)),
                    ringDiameter = side * (150f / VIEW),
                    thickness = (side * (3f / VIEW)).coerceIn(2.dp, 4.dp),
                    digitsTag = digitsTag,
                )
            } else {
                Text(
                    text = format.int(shown),
                    modifier = Modifier
                        .then(if (digitsTag != null) Modifier.testTag(digitsTag) else Modifier)
                        .semantics { contentDescription = spoken },
                    color = digitsColor,
                    style = NumeralStyle.copy(
                        fontSize = numberSize,
                        lineHeight = numberSize,
                        fontWeight = FontWeight.SemiBold,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(Modifier.offset(y = side * (6f / VIEW)).clearAndSetSemantics { }) {
                Text(
                    text = overText ?: unitText,
                    color = if (overText != null) colors.red else colors.muted,
                    style = LabelStyle.copy(fontSize = sp(11f), letterSpacing = sp(1.6f)),
                    maxLines = 1,
                )
            }
        }
    }
}

private fun polar(c: Offset, r: Float, deg: Float): Offset {
    val a = deg.toDouble() * PI / 180.0
    return Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
}

private fun DrawScope.arc(c: Offset, r: Float, from: Float, sweep: Float, color: Color, width: Float, cap: StrokeCap = StrokeCap.Butt) {
    if (sweep <= 0f) return
    drawArc(color, from, sweep, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r), style = Stroke(width, cap = cap))
}

private fun DrawScope.drawArcs(c: Offset, u: Float, fraction: Float, limitFraction: Float?, accent: Color, track: Color, red: Color) {
    val r = ARC_R * u
    val w = 4f * u
    arc(c, r, GaugeMath.DIAL_START_DEG, GaugeMath.DIAL_SWEEP_DEG, track, w)
    if (limitFraction != null && limitFraction < 1f) {
        val from = GaugeMath.dialAngle(limitFraction)
        arc(c, r, from, GaugeMath.DIAL_START_DEG + GaugeMath.DIAL_SWEEP_DEG - from, red.copy(alpha = 0.32f), w)
    }
    arc(c, r, GaugeMath.DIAL_START_DEG, GaugeMath.DIAL_SWEEP_DEG * fraction.coerceIn(0f, 1f), accent, w)
}

private class DialPaths {
    val majorTicks = Path()
    val minorTicks = Path()
    val hotMajorTicks = Path()
    val hotMinorTicks = Path()
    val marker = Path()
    val needle = Path()
}

private fun DrawScope.drawTicks(
    c: Offset,
    u: Float,
    model: GaugeModel,
    fullScale: Float,
    limit: Int?,
    labels: Map<Int, String>,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    red: Color,
    muted: Color,
    paths: DialPaths,
) {
    paths.majorTicks.rewind()
    paths.minorTicks.rewind()
    paths.hotMajorTicks.rewind()
    paths.hotMinorTicks.rewind()
    for (tick in model.scale.ticks) {
        if (tick.value > fullScale + 0.01f) break
        val angle = GaugeMath.dialAngle(tick.value / fullScale)
        val hot = limit != null && tick.value >= limit
        val inner = if (tick.major) 114f else 121f
        val from = polar(c, inner * u, angle)
        val to = polar(c, 127f * u, angle)
        val targetPath = when {
            hot && tick.major -> paths.hotMajorTicks
            hot -> paths.hotMinorTicks
            tick.major -> paths.majorTicks
            else -> paths.minorTicks
        }
        targetPath.moveTo(from.x, from.y)
        targetPath.lineTo(to.x, to.y)
        val label = labels[tick.value] ?: continue
        val layout = measurer.measure(label, labelStyle.copy(color = if (hot) red else muted))
        val at = polar(c, 100f * u, angle)
        drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
    }
    val majorStroke = Stroke(1.8f * u)
    val minorStroke = Stroke(1f * u)
    if (!paths.minorTicks.isEmpty) drawPath(paths.minorTicks, MINOR_TICK, style = minorStroke)
    if (!paths.majorTicks.isEmpty) drawPath(paths.majorTicks, MAJOR_TICK, style = majorStroke)
    if (!paths.hotMinorTicks.isEmpty) drawPath(paths.hotMinorTicks, red.copy(alpha = 0.7f), style = minorStroke)
    if (!paths.hotMajorTicks.isEmpty) drawPath(paths.hotMajorTicks, red.copy(alpha = 0.9f), style = majorStroke)
}

private fun DrawScope.drawLimitMarker(c: Offset, u: Float, limitFraction: Float, red: Color, path: Path) {
    val angle = GaugeMath.dialAngle(limitFraction)
    path.rewind()
    val a = polar(c, 143f * u, angle - 2.6f)
    val b = polar(c, 143f * u, angle + 2.6f)
    val tip = polar(c, 134f * u, angle)
    path.moveTo(a.x, a.y)
    path.lineTo(b.x, b.y)
    path.lineTo(tip.x, tip.y)
    path.close()
    drawPath(path, red)
}

private fun DrawScope.drawLimitSign(c: Offset, u: Float, text: String, measurer: TextMeasurer, style: TextStyle, fill: Color, red: Color) {
    val at = Offset(c.x, c.y + 112f * u)
    val r = 18f * u
    drawCircle(fill, r, at)
    drawCircle(red, r - 1.6f * u, at, style = Stroke(3.2f * u))
    val layout = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
}

private fun DrawScope.drawNeedle(c: Offset, u: Float, angle: Float, color: Color, path: Path) {
    rotate(angle, pivot = c) {
        path.rewind()
        path.moveTo(c.x + HUB_R * u - 2f * u, c.y - 2.8f * u)
        path.lineTo(c.x + 124f * u, c.y - 0.8f * u)
        path.quadraticTo(c.x + 126f * u, c.y, c.x + 124f * u, c.y + 0.8f * u)
        path.lineTo(c.x + HUB_R * u - 2f * u, c.y + 2.8f * u)
        path.close()
        drawPath(path, color)
    }
}

/** Side of the square the dial is laid out in. */
private const val VIEW = 290f
private const val ARC_R = 132f
private const val HUB_R = 56f
private val MAJOR_TICK = Color(0xFFC9D0CC)
private val MINOR_TICK = Color(0xFF4E5753)

/** The prototype's needle spring: stiffness 90, damping ratio 0.62 (a light overshoot). */
private const val NEEDLE_DAMPING = 0.62f
private const val NEEDLE_STIFFNESS = 90f
