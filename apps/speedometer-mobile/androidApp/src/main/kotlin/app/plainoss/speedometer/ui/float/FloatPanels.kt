package app.plainoss.speedometer.ui.float

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.data.FloatShape
import app.plainoss.speedometer.data.FloatSize
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.action_done
import app.plainoss.speedometer.resources.over_by
import app.plainoss.speedometer.resources.speak_no_speed
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.gauge.GaugeModel
import app.plainoss.speedometer.ui.gauge.SPEED_TWEEN_MS
import app.plainoss.speedometer.ui.gauge.SpeedBar
import app.plainoss.speedometer.ui.gauge.animatedSpeed
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val FLOAT_CARD_TAG = "float_card"
const val FLOAT_STYLE_TAG = "float_style"
const val FLOAT_CLOSE_TARGET_TAG = "float_close_target"

private val PanelColor = Color(0xFF0E1113)
private val PanelLine = Color(0xFF2A3035)
private val PanelShape = RoundedCornerShape(22.dp)

/** Pops a panel in: scale from the widget's side and fade, quick and springy. */
@Composable
private fun Modifier.popIn(originX: Float): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) }
    return graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        val s = 0.9f + 0.1f * p
        scaleX = s
        scaleY = s
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(originX, 0f)
    }
}

/**
 * Tap on the widget: a small card with the speed, limit bar, limit and trip distance, and
 * Close / Open app. Stays under 200 dp wide. [anchorEnd] pops it from the right edge.
 */
@Composable
fun FloatCard(
    model: GaugeModel,
    tripDistance: String,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    anchorEnd: Boolean = true,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val blank = model.speed == null || model.dimmed
    val over = model.over && !blank
    val shown = animatedSpeed(model.speed)
    val text = if (model.speed == null) SpeedFormat.BLANK else format.int(shown)
    val digits by animateColorAsState(
        when {
            blank -> colors.dim
            over -> colors.red
            else -> colors.ink
        },
        tween(SPEED_TWEEN_MS),
        label = "card-digits",
    )
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(Res.string.speak_no_speed)
    val cardLabel = stringResource(R.string.float_card_description)
    val limitText = model.limit?.let { stringResource(R.string.float_card_limit, format.speed(it, model.unit)) }
        ?: stringResource(R.string.float_card_no_limit)

    Column(
        modifier
            .padding(FLOAT_SHADOW_PAD)
            .popIn(if (anchorEnd) 1f else 0f)
            .shadow(7.dp, PanelShape, clip = false)
            .width(196.dp)
            .background(PanelColor, PanelShape)
            .border(1.dp, if (over) colors.red.copy(alpha = 0.7f) else PanelLine, PanelShape)
            .padding(14.dp)
            .testTag(FLOAT_CARD_TAG)
            .semantics { paneTitle = cardLabel },
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FixedText(
                text,
                46.dp,
                digits,
                numeral = true,
                modifier = Modifier
                    .alignByBaseline()
                    .testTag(FLOAT_DIGITS_TAG)
                    .semantics { contentDescription = spoken },
            )
            Text(
                format.speedSymbol(model.unit).uppercase(format.locale),
                Modifier.alignByBaseline().clearAndSetSemantics { },
                color = if (blank) colors.dim else colors.muted,
                style = LabelStyle.copy(fontSize = 13.sp, letterSpacing = 0.8.sp),
                maxLines = 1,
            )
            if (over) {
                Text(
                    stringResource(Res.string.over_by, format.int(model.overBy)),
                    Modifier
                        .alignByBaseline()
                        .background(colors.red, RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = colors.onRed,
                    style = LabelStyle.copy(fontSize = 12.sp),
                    maxLines = 1,
                )
            }
        }
        SpeedBar(model, Modifier.padding(top = 10.dp).fillMaxWidth().height(10.dp), barHeight = 4.dp)
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(limitText, color = colors.muted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(
                stringResource(R.string.float_card_trip, tripDistance),
                Modifier.padding(start = 8.dp),
                color = colors.muted,
                style = MaterialTheme.typography.labelMedium.merge(NumeralStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize)),
                maxLines = 1,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val padding = PaddingValues(horizontal = 6.dp)
            FilledTonalButton(onClick = onClose, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = padding) {
                Text(stringResource(R.string.float_card_close), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(onClick = onOpen, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = padding) {
                Text(stringResource(R.string.float_card_open), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Long-press on the widget: shape, size and opacity, applied live. */
@Composable
fun FloatStylePanel(
    settings: AppSettings,
    onShape: (FloatShape) -> Unit,
    onSize: (FloatSize) -> Unit,
    onOpacity: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SpeedTheme.colors
    val title = stringResource(R.string.float_style_title)
    Column(
        modifier
            .padding(FLOAT_SHADOW_PAD)
            .popIn(0.5f)
            .shadow(7.dp, RoundedCornerShape(24.dp), clip = false)
            .fillMaxWidth()
            .background(PanelColor, RoundedCornerShape(24.dp))
            .border(1.dp, PanelLine, RoundedCornerShape(24.dp))
            .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)
            .testTag(FLOAT_STYLE_TAG)
            .semantics { paneTitle = title },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp), color = colors.ink)
            TextButton(onClick = onDone, Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.action_done)) }
        }
        Column(Modifier.padding(end = 10.dp)) {
            PanelLabel(stringResource(R.string.float_style_shape))
            Segmented(
                options = listOf(
                    Choice(stringResource(R.string.float_shape_pill), null, settings.floatShape == FloatShape.Pill) { onShape(FloatShape.Pill) },
                    Choice(stringResource(R.string.float_shape_round), null, settings.floatShape == FloatShape.Round) { onShape(FloatShape.Round) },
                ),
            )
            PanelLabel(stringResource(R.string.float_style_size))
            Segmented(
                options = listOf(
                    Choice(stringResource(R.string.float_size_small), stringResource(R.string.float_size_small_description), settings.floatSize == FloatSize.Small) { onSize(FloatSize.Small) },
                    Choice(stringResource(R.string.float_size_medium), stringResource(R.string.float_size_medium_description), settings.floatSize == FloatSize.Medium) { onSize(FloatSize.Medium) },
                    Choice(stringResource(R.string.float_size_large), stringResource(R.string.float_size_large_description), settings.floatSize == FloatSize.Large) { onSize(FloatSize.Large) },
                ),
            )
            val percent = FloatStyle.opacityPercent(settings.floatOpacity)
            val opacityLabel = stringResource(R.string.float_style_opacity)
            val value = stringResource(R.string.float_opacity_value, rememberSpeedFormat().int(percent))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(opacityLabel, color = colors.muted, style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = FloatStyle.opacity(settings.floatOpacity),
                    onValueChange = { onOpacity(FloatStyle.opacity(it)) },
                    valueRange = AppSettings.MIN_FLOAT_OPACITY..1f,
                    steps = FloatStyle.opacitySteps,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = opacityLabel },
                    colors = SliderDefaults.colors(
                        thumbColor = colors.amber,
                        activeTrackColor = colors.amber,
                        inactiveTrackColor = colors.surface3,
                        activeTickColor = colors.onAmber.copy(alpha = 0.4f),
                        inactiveTickColor = colors.muted.copy(alpha = 0.4f),
                    ),
                )
                Text(
                    value,
                    Modifier.width(44.dp),
                    color = colors.ink,
                    style = NumeralStyle.copy(fontSize = 16.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

private data class Choice(val label: String, val description: String?, val selected: Boolean, val onSelect: () -> Unit)

@Composable
private fun PanelLabel(text: String) {
    Text(
        text,
        Modifier.padding(top = 8.dp, bottom = 6.dp),
        color = SpeedTheme.colors.muted,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun Segmented(options: List<Choice>) {
    val colors = SpeedTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surface1, RoundedCornerShape(14.dp))
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { option ->
            val bg by animateColorAsState(if (option.selected) colors.amber else Color.Transparent, label = "seg-bg")
            val fg by animateColorAsState(if (option.selected) colors.onAmber else colors.ink, label = "seg-fg")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .background(bg, RoundedCornerShape(11.dp))
                    .selectable(selected = option.selected, role = Role.RadioButton, onClick = option.onSelect)
                    .then(if (option.description != null) Modifier.semantics { contentDescription = option.description } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(option.label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** The round × at the bottom while Float is dragged; red and larger while the widget is over it. */
@Composable
fun FloatCloseTarget(visible: Boolean, hot: Boolean, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val shown = remember { Animatable(0f) }
    val heat = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        shown.animateTo(if (visible) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium))
    }
    LaunchedEffect(hot) {
        heat.animateTo(if (hot) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium))
    }
    val label = stringResource(R.string.float_close_target)
    Box(modifier.size(FLOAT_CLOSE_WINDOW_DP.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(60.dp)
                .graphicsLayer {
                    val s = shown.value
                    alpha = s.coerceIn(0f, 1f)
                    val scale = (0.8f + 0.2f * s) * (1f + 0.22f * heat.value)
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - s) * 20.dp.toPx()
                }
                .testTag(FLOAT_CLOSE_TARGET_TAG)
                .semantics { contentDescription = label },
        ) {
            val r = size.minDimension / 2
            val fill = androidx.compose.ui.graphics.lerp(Color(0xCC0A0C0E), colors.red, heat.value.coerceIn(0f, 1f))
            drawCircle(fill, r)
            drawCircle(Color.White.copy(alpha = 0.22f * (1f - heat.value.coerceIn(0f, 1f))), r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            val arm = 9.dp.toPx()
            val c = center
            val stroke = 2.4.dp.toPx()
            drawLine(Color.White, Offset(c.x - arm, c.y - arm), Offset(c.x + arm, c.y + arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(c.x + arm, c.y - arm), Offset(c.x - arm, c.y + arm), stroke, StrokeCap.Round)
        }
    }
}

/** Side of the close target's square window, in dp (room for the hot scale-up). */
const val FLOAT_CLOSE_WINDOW_DP = 96
