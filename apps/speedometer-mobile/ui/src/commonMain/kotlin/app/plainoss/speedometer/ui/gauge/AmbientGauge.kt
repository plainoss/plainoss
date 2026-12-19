package app.plainoss.speedometer.ui.gauge

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.plainoss.speedometer.gauge.AmbientPalette
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.ambient_at_limit
import app.plainoss.speedometer.resources.ambient_over_limit
import app.plainoss.speedometer.resources.ambient_under_limit
import app.plainoss.speedometer.resources.speak_no_speed
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.theme.DigitAdvanceEm
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.PI
import kotlin.math.sin
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Test tag of the Ambient gauge's "N under limit" line. */
const val AMBIENT_DELTA_TAG = "ambient_delta"

/**
 * The Ambient gauge: speed as atmosphere. A soft colour field from [AmbientPalette] (teal
 * comfortably under, amber near the limit, red past it; without a limit it only warms
 * toward full scale) behind a large calm number and one line, "12 under limit". The field
 * is dimmer in True black so most pixels stay off on OLED, drifts very slowly and breathes
 * while over the limit; both stop with reduced motion. Colour is never the only signal:
 * the line says the same in words.
 */
@Composable
fun AmbientGauge(model: GaugeModel, modifier: Modifier = Modifier, digitsTag: String? = SPEED_DIGITS_TAG) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val trueBlack = colors.background == Color.Black
    val blank = model.speed == null

    val fieldTarget = if (blank || model.dimmed) {
        Color(AmbientPalette.MUTED).copy(alpha = 0.35f)
    } else {
        Color(AmbientPalette.color(model.speedMps, model.limitMps, model.scale))
    }
    val field by animateColorAsState(fieldTarget, if (reduced) snap() else tween(900), label = "ambient-field")
    val strength = if (trueBlack) FIELD_ALPHA_TRUE_BLACK else FIELD_ALPHA
    val drift = driftPhase(enabled = !reduced)
    val breathing = model.over && !model.dimmed && !blank && !reduced

    val shown = animatedSpeed(model.speed)
    // The field already turns red; white digits keep their contrast on it.
    val digitsColor = animatedColor(if (blank || model.dimmed) colors.dim else colors.ink)
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(Res.string.speak_no_speed)
    val limit = model.limit
    val speed = model.speed
    val deltaText = when {
        limit == null || speed == null || model.dimmed -> null
        speed == limit -> stringResource(Res.string.ambient_at_limit)
        speed > limit -> pluralStringResource(Res.plurals.ambient_over_limit, speed - limit, format.int(speed - limit))
        else -> pluralStringResource(Res.plurals.ambient_under_limit, limit - speed, format.int(limit - speed))
    }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val t = drift.value
            val wobble = if (reduced) 0f else sin(t * 2 * PI).toFloat() * 0.03f
            val breath = if (breathing) 0.08f * sin(t * 2 * PI * BREATHS_PER_DRIFT).toFloat() else 0f
            val a = (strength + breath).coerceIn(0f, 1f)
            // An ellipse fitted to the box so the field fades out before every edge.
            val c = Offset(size.width / 2, size.height * (0.54f + wobble))
            val radius = size.height * 0.5f
            scale(scaleX = size.width / size.height, scaleY = 1f, pivot = c) {
                drawCircle(
                    Brush.radialGradient(
                        0f to field.copy(alpha = a * field.alpha),
                        0.5f to field.copy(alpha = a * field.alpha * 0.4f),
                        1f to Color.Transparent,
                        center = c,
                        radius = radius,
                    ),
                    radius = radius,
                    center = c,
                )
            }
        }

        // Small boxes (settings previews) keep the number and unit and drop the line.
        val compact = maxHeight < 220.dp
        val unitFont = if (compact) 9.dp else 13.dp
        val reserve = if (compact) maxHeight * 0.3f else 92.dp
        val digits = maxOf(2, format.int(shown).length)
        val byHeight = (maxHeight - reserve) * 0.86f
        val byWidth = maxWidth * 0.74f / (digits * DigitAdvanceEm * AMBIENT_DIGIT_RATIO)
        val size = min(byHeight, byWidth).coerceAtLeast(1.dp)
        val fontSize = with(density) { size.toSp() }
        val boxWidth = maxWidth
        val boxHeight = maxHeight
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (blank) {
                BlankSpeed(
                    dashWidth = (size * 0.4f).coerceAtMost(boxWidth * 0.3f),
                    acquiring = model.acquiring,
                    spoken = spoken,
                    modifier = Modifier.size(boxWidth, size),
                    ringDiameter = min(min(boxWidth, boxHeight) * 0.7f, 260.dp),
                    color = colors.ink.copy(alpha = 0.35f),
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
                        fontSize = fontSize,
                        lineHeight = fontSize,
                        fontWeight = FontWeight.Normal,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = format.speedSymbol(model.unit).uppercase(format.locale),
                modifier = Modifier.padding(top = if (compact) 4.dp else 12.dp).clearAndSetSemantics { },
                color = colors.ink.copy(alpha = if (blank || model.dimmed) 0.35f else 0.7f),
                style = LabelStyle.copy(fontSize = with(density) { unitFont.toSp() }, letterSpacing = with(density) { 3.dp.toSp() }),
                maxLines = 1,
            )
            if (deltaText != null && !compact) {
                Spacer(Modifier.height(22.dp))
                Spacer(Modifier.width(24.dp).height(1.dp).background(colors.ink.copy(alpha = 0.4f)))
                Text(
                    text = deltaText,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .testTag(AMBIENT_DELTA_TAG)
                        .graphicsLayer { alpha = 0.9f },
                    color = if (model.over) colors.ink else colors.ink.copy(alpha = 0.86f),
                    style = LabelStyle.copy(fontWeight = FontWeight.Medium, fontSize = with(density) { 15.dp.toSp() }, letterSpacing = with(density) { 0.3.dp.toSp() }),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 0–1 over a slow cycle drives the drift and breathing; constant 0 with reduced motion. */
@Composable
private fun driftPhase(enabled: Boolean): State<Float> {
    if (!enabled) return remember { mutableFloatStateOf(0f) }
    val transition = rememberInfiniteTransition(label = "ambient-drift")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(DRIFT_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "ambient-drift-phase",
    )
}

/** Field strength at the centre: calmer on pure black so OLED pixels mostly stay dark. */
private const val FIELD_ALPHA = 0.5f
private const val FIELD_ALPHA_TRUE_BLACK = 0.3f
private const val DRIFT_MS = 16_000
/** Breaths per drift cycle while over the limit (about one every 1.3 s). */
private const val BREATHS_PER_DRIFT = 12

/** Ambient's lighter weight runs a little narrower than the Numeral gauge's digits. */
private const val AMBIENT_DIGIT_RATIO = 0.54f / 0.56f
