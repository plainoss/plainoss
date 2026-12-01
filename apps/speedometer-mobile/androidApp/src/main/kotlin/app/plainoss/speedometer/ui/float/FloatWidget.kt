package app.plainoss.speedometer.ui.float

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.plainoss.speedometer.R
import app.plainoss.speedometer.data.FloatShape
import app.plainoss.speedometer.data.FloatSize
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.SPEED_TWEEN_MS
import app.plainoss.speedometer.ui.gauge.animatedSpeed
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

/** Test tag of the Float widget. */
const val FLOAT_WIDGET_TAG = "float_widget"

/** Test tag of the digits inside Float surfaces (widget, card). */
const val FLOAT_DIGITS_TAG = "float_digits"

/** Room around the widget inside its window for the soft shadow. */
val FLOAT_SHADOW_PAD: Dp = 8.dp

/** Average advance of a condensed digit in em, to fit the number into the widget. */
private const val DIGIT_EM = 0.56f

private val PillBackground = Color(0xF00A0C0E)
private val OverBackground = Color(0xF2280806)
private val RoundOverUnit = Color(0xFF3A0D0A)

/**
 * The Float widget drawn from [GaugeModel], so red, "+N", dim and "–" match the app.
 * Pill: big digits, small unit, a thin limit bar along the bottom edge. Round: digits over
 * the unit. Sizes are fixed in dp and ignore the font scale (the widget is a fixed-size
 * window over other apps). The semantics actions are for screen readers; touch is handled by
 * the overlay window (drag, tap, long-press).
 */
@Composable
fun FloatWidget(
    model: GaugeModel,
    shape: FloatShape,
    size: FloatSize,
    modifier: Modifier = Modifier,
    opacity: Float = 1f,
    lifted: Boolean = false,
    onExpand: (() -> Unit)? = null,
    onStyle: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val dimens = FloatStyle.dimens(shape, size)
    val w = dimens.widthDp.dp
    val h = dimens.heightDp.dp
    val round = shape == FloatShape.Round
    val blank = model.speed == null || model.dimmed
    val over = model.over && !blank
    val shown = animatedSpeed(model.speed)
    val text = if (model.speed == null) SpeedFormat.BLANK else format.int(shown)

    val background by animateColorAsState(
        when {
            over && round -> colors.red
            over -> OverBackground
            else -> PillBackground
        },
        tween(SPEED_TWEEN_MS),
        label = "float-bg",
    )
    val border by animateColorAsState(if (over) colors.red else colors.amber.copy(alpha = 0.7f), tween(SPEED_TWEEN_MS), label = "float-border")
    val digitsColor by animateColorAsState(
        when {
            blank -> colors.dim
            over && round -> colors.onRed
            over -> colors.red
            else -> colors.ink
        },
        tween(SPEED_TWEEN_MS),
        label = "float-digits",
    )
    val unitColor = when {
        blank -> colors.dim
        over && round -> RoundOverUnit
        else -> colors.muted
    }
    val lift by animateFloatAsState(if (lifted) 1.06f else 1f, label = "float-lift")

    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(R.string.speak_no_speed)
    val description = if (over) {
        stringResource(R.string.float_widget_description_over, spoken, format.int(model.overBy))
    } else {
        stringResource(R.string.float_widget_description, spoken)
    }
    val expandLabel = stringResource(R.string.float_action_expand)
    val styleLabel = stringResource(R.string.float_action_style)
    val closeLabel = stringResource(R.string.float_action_close)
    val outline = if (round) CircleShape else RoundedCornerShape(50)

    Box(
        modifier
            .padding(FLOAT_SHADOW_PAD)
            .graphicsLayer {
                scaleX = lift
                scaleY = lift
            }
            .size(w, h)
            // A soft halo drawn only outside the shape: an elevation shadow would show through
            // the see-through body as a dark polygon.
            .drawBehind { halo(if (lifted) 8.dp.toPx() else 5.dp.toPx(), opacity) }
            .graphicsLayer { alpha = opacity }
            .clip(outline)
            .background(background)
            .border(1.5.dp, border, outline)
            .testTag(FLOAT_WIDGET_TAG)
            .clearAndSetSemantics {
                contentDescription = description
                if (onExpand != null) onClick(expandLabel) { onExpand(); true }
                if (onStyle != null) onLongClick(styleLabel) { onStyle(); true }
                if (onClose != null) customActions = listOf(CustomAccessibilityAction(closeLabel) { onClose(); true })
            },
        contentAlignment = Alignment.Center,
    ) {
        val unit = format.speedSymbol(model.unit).uppercase(format.locale)
        val digits = maxOf(2, text.length)
        if (round) {
            val unitSize = h * 0.15f
            val digitSize = minOf(h * 0.44f, w * 0.74f / (digits * DIGIT_EM))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                FixedText(text, digitSize, digitsColor, numeral = true, modifier = Modifier.testTag(FLOAT_DIGITS_TAG))
                FixedText(unit, unitSize, unitColor, numeral = false, modifier = Modifier.padding(top = 1.dp))
            }
        } else {
            val unitSize = h * 0.2f
            val unitWidth = unitSize * (unit.length * 0.52f) + 4.dp
            val digitSize = minOf(h * 0.62f, (w * 0.84f - unitWidth) / (digits * DIGIT_EM))
            Row(
                Modifier.padding(bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FixedText(text, digitSize, digitsColor, numeral = true, modifier = Modifier.alignByBaseline().testTag(FLOAT_DIGITS_TAG))
                FixedText(unit, unitSize, unitColor, numeral = false, modifier = Modifier.alignByBaseline())
            }
            SpeedBar(
                model,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(6.dp),
                barHeight = 3.dp,
                track = Color.White.copy(alpha = 0.08f),
                squareEnds = true,
            )
        }
    }
}

/** Concentric rings outside the widget's rounded outline, fading out, a touch lower than the shape. */
private fun DrawScope.halo(spread: Float, opacity: Float) {
    val rings = 8
    val step = spread / rings
    val drop = spread * 0.1f
    for (k in 0 until rings) {
        val d = (k + 0.5f) * step
        val alpha = 0.16f * (1f - k / rings.toFloat()) * (1f - k / rings.toFloat()) * opacity
        drawRoundRect(
            color = Color.Black.copy(alpha = alpha),
            topLeft = Offset(-d, -d + drop),
            size = Size(size.width + 2 * d, size.height + 2 * d),
            cornerRadius = CornerRadius(size.height / 2 + d),
            style = Stroke(step),
        )
    }
}

/** Text sized in dp so the system font scale does not change a fixed-size surface. */
@Composable
internal fun FixedText(text: String, size: Dp, color: Color, numeral: Boolean, modifier: Modifier = Modifier) {
    val fontSize = with(LocalDensity.current) { size.coerceAtLeast(1.dp).toSp() }
    val base = if (numeral) {
        NumeralStyle.copy(
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            lineHeight = fontSize,
        )
    } else {
        LabelStyle.copy(letterSpacing = 0.06.em)
    }
    Text(text, modifier, color = color, style = base.copy(fontSize = fontSize), maxLines = 1, softWrap = false)
}

/**
 * Thin speed bar: amber up to the limit, red past it, an ink mark at the limit. Same scale as
 * the app's limit bar. Empty while there is no fresh speed.
 */
@Composable
fun SpeedBar(
    model: GaugeModel,
    modifier: Modifier = Modifier,
    barHeight: Dp = 4.dp,
    track: Color = SpeedTheme.colors.track,
    squareEnds: Boolean = false,
) {
    val colors = SpeedTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val blank = model.speedMps == null || model.dimmed
    val value = model.speedMps?.let { model.unit.fromMps(it) }
    val target = FloatStyle.bar(value, model.limit, model.scale.fullScale, blank)
    val fill by animateFloatAsState(target.fill, tween(SPEED_TWEEN_MS), label = "speedbar-fill")
    val over by animateFloatAsState(target.over, tween(SPEED_TWEEN_MS), label = "speedbar-over")
    Canvas(modifier) {
        val barH = barHeight.toPx()
        val top = size.height - barH
        val radius = if (squareEnds) CornerRadius.Zero else CornerRadius(barH / 2)
        fun span(from: Float, to: Float, color: Color) {
            if (to <= from) return
            val start = if (rtl) size.width * (1 - to) else size.width * from
            drawRoundRect(color, Offset(start, top), Size(size.width * (to - from), barH), radius)
        }
        span(0f, 1f, track)
        span(0f, fill, colors.amber)
        val mark = target.mark
        if (mark != null) {
            span(mark, mark + over, colors.red)
            val x = size.width * (if (rtl) 1 - mark else mark)
            val w = 1.5.dp.toPx()
            drawRect(colors.ink, Offset(x - w / 2, 0f), Size(w, size.height))
        }
    }
}

/** The widget's outer size in dp including the shadow room, for window placement. */
fun floatWindowSizeDp(shape: FloatShape, size: FloatSize): Pair<Float, Float> {
    val d = FloatStyle.dimens(shape, size)
    val pad = FLOAT_SHADOW_PAD.value * 2
    return (d.widthDp + pad) to (d.heightDp + pad)
}
