package app.plainoss.speedometer.ui.gauge

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.theme.SpeedTheme

/**
 * True when the user switched animations off (animator duration scale 0): gauges then
 * snap instead of tweening and drop their ambient loops (rings, breathing, pulses).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    if (LocalInspectionMode.current) return false
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * Stands in for the digits while there is no speed: a thin drawn dash (a font's "–" at gauge
 * size turns into a heavy grey slab) and, while [acquiring], two slow amber rings expanding
 * from the centre to say the receiver is working. Never a fake 0.
 *
 * Carries the same semantics as the digits: [digitsTag], the text "–" and [spoken].
 */
@Composable
fun BlankSpeed(
    dashWidth: Dp,
    acquiring: Boolean,
    spoken: String,
    modifier: Modifier = Modifier,
    ringDiameter: Dp = dashWidth * 2.4f,
    thickness: Dp = (dashWidth / 18).coerceIn(2.dp, 5.dp),
    color: Color = SpeedTheme.colors.dim,
    digitsTag: String? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (acquiring) AcquireRings(Modifier.size(ringDiameter))
        Canvas(
            Modifier
                .size(dashWidth, thickness * 4)
                .then(if (digitsTag != null) Modifier.testTag(digitsTag) else Modifier)
                .semantics {
                    text = AnnotatedString(SpeedFormat.BLANK)
                    contentDescription = spoken
                },
        ) {
            val y = size.height / 2
            val stroke = thickness.toPx()
            drawLine(color, Offset(stroke / 2, y), Offset(size.width - stroke / 2, y), stroke, StrokeCap.Round)
        }
    }
}

/** Two rings that grow and fade out of phase; one quiet static ring with reduced motion. */
@Composable
private fun AcquireRings(modifier: Modifier) {
    val amber = SpeedTheme.colors.amber
    if (rememberReducedMotion()) {
        Canvas(modifier) { ring(amber, 0.9f, 0.28f) }
        return
    }
    val transition = rememberInfiniteTransition(label = "acquire")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(RING_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "acquire-phase",
    )
    Canvas(modifier) {
        for (offset in floatArrayOf(0f, 0.5f)) {
            val t = (phase + offset) % 1f
            val eased = FastOutSlowInEasing.transform(t)
            ring(amber, 0.55f + 0.6f * eased, 0.5f * (1f - t))
        }
    }
}

private fun DrawScope.ring(color: Color, scale: Float, alpha: Float) {
    val radius = size.minDimension / 2 * scale
    drawCircle(color.copy(alpha = alpha), radius, style = Stroke(1.5.dp.toPx()))
}

private const val RING_PERIOD_MS = 2_200
