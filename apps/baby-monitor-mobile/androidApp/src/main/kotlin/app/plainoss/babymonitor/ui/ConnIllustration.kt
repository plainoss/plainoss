package app.plainoss.babymonitor.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin

/** Which picture of the two phones a state screen shows. */
enum class ConnLook {
    /** Dots travelling from the baby phone to this one: asking the server. */
    CHECKING,
    /** A sleeping, dimmed baby phone: it was stopped (or this phone was unpaired). */
    ASLEEP,
    /** This phone has no connection: its side of the link is cut. */
    OFFLINE,
    /** The link broke in the middle, still trying: the alarm is counting down. */
    DROPPED,
    /** The link is broken: the alarm, or (amber) a baby phone that went away before it was monitored. */
    LOST,
}

/**
 * The baby phone and this phone with the link between them, for the parent's state screens, drawn in the state's
 * [tint]. With reduced motion nothing moves: the travelling dots and the pulse hold still.
 */
@Composable
fun ConnIllustration(look: ConnLook, tint: Color, modifier: Modifier = Modifier) {
    val c = Bm.c
    val still = reducedMotion()
    val flow: Float
    val pulse: Float
    val zs: Float
    if (still) {
        flow = 0.5f
        pulse = 1f
        zs = 0.35f
    } else {
        val t = rememberInfiniteTransition()
        flow = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing))).value
        pulse = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse)).value
        zs = t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing))).value
    }

    Canvas(modifier) {
        val s = size.width / 260f // design on a 260×180 grid
        val phoneW = 66 * s
        val phoneH = 112 * s
        val y = (size.height - phoneH) / 2
        val left = Offset(22 * s, y)
        val right = Offset(size.width - 22 * s - phoneW, y)
        val asleep = look == ConnLook.ASLEEP
        val breaks = look == ConnLook.DROPPED || look == ConnLook.LOST

        val babyOutline = when (look) {
            ConnLook.DROPPED, ConnLook.LOST -> tint.copy(alpha = 0.5f + 0.5f * pulse)
            ConnLook.ASLEEP -> tint.copy(alpha = 0.6f)
            else -> c.accent
        }
        drawPhone(left, phoneW, phoneH, s, c.surface, babyOutline)
        drawMiniBaby(left + Offset(phoneW / 2, phoneH / 2 - 4 * s), s, asleep, c.accent, c.night)
        if (asleep) drawSleepZs(left + Offset(phoneW - 14 * s, 22 * s), s, zs, c.muted)

        val offline = look == ConnLook.OFFLINE
        val parentOutline = if (offline) tint.copy(alpha = 0.5f + 0.5f * pulse) else c.accent
        drawPhone(right, phoneW, phoneH, s, c.surface, parentOutline)
        drawEar(right + Offset(phoneW / 2, phoneH / 2 - 4 * s), s, if (offline) c.muted else c.accent)

        // The link.
        val a = Offset(left.x + phoneW + 10 * s, size.height / 2)
        val b = Offset(right.x - 10 * s, size.height / 2)
        val n = 9
        for (i in 0 until n) {
            val f = i / (n - 1f)
            val p = Offset(a.x + (b.x - a.x) * f, a.y + sin(f * PI).toFloat() * -10 * s)
            val gap = when (look) {
                ConnLook.DROPPED, ConnLook.LOST -> f in 0.36f..0.64f
                ConnLook.OFFLINE -> f > 0.62f
                else -> false
            }
            if (gap) continue
            val (color, r) = when (look) {
                ConnLook.CHECKING -> {
                    // A bright dot travelling from the baby phone to this one.
                    val hot = (1f - kotlin.math.abs(f - flow) * 4f).coerceIn(0f, 1f)
                    tint.copy(alpha = 0.25f + 0.75f * hot) to (2.6f + 2.4f * hot) * s
                }
                ConnLook.ASLEEP -> c.muted.copy(alpha = 0.35f) to 2.4f * s
                else -> tint.copy(alpha = 0.6f) to 2.6f * s
            }
            drawCircle(color, r, p)
        }
        if (breaks || offline) {
            val cx = if (breaks) (a.x + b.x) / 2 else a.x + (b.x - a.x) * 0.8f
            val cy = size.height / 2 - 8 * s
            val k = 7 * s
            val w = 3.4f * s
            drawLine(tint, Offset(cx - k, cy - k), Offset(cx + k, cy + k), w, StrokeCap.Round)
            drawLine(tint, Offset(cx - k, cy + k), Offset(cx + k, cy - k), w, StrokeCap.Round)
        }
    }
}

internal fun DrawScope.drawPhone(o: Offset, w: Float, h: Float, s: Float, fill: Color, outline: Color) {
    drawRoundRect(fill, topLeft = o, size = Size(w, h), cornerRadius = CornerRadius(14 * s))
    drawRoundRect(outline, topLeft = o, size = Size(w, h), cornerRadius = CornerRadius(14 * s), style = Stroke(2.6f * s))
    drawRoundRect(outline.copy(alpha = outline.alpha * 0.6f), topLeft = Offset(o.x + w / 2 - 9 * s, o.y + 7 * s), size = Size(18 * s, 3.5f * s), cornerRadius = CornerRadius(2 * s))
}

/** A tiny sleeping baby face on the nursery phone. */
internal fun DrawScope.drawMiniBaby(c: Offset, s: Float, dim: Boolean, accent: Color, night: Boolean) {
    val skin = if (night) Color(0xFF5A2A1E) else Color(0xFFF6D2B4)
    val ink = if (night) Color(0xFF2A0D08) else Color(0xFF3A2A33)
    val alpha = if (dim) 0.45f else 1f
    val blanket = if (night) Color(0xFF3B1710) else Color(0xFF8D8BD8)
    drawOval(blanket.copy(alpha = alpha), topLeft = Offset(c.x - 22 * s, c.y + 6 * s), size = Size(44 * s, 30 * s))
    drawCircle(skin.copy(alpha = alpha), radius = 16 * s, center = c)
    for (side in listOf(-1f, 1f)) {
        val ex = c.x + side * 6 * s
        val path = Path().apply {
            moveTo(ex - 3 * s, c.y - 1 * s)
            quadraticTo(ex, c.y + 2.5f * s, ex + 3 * s, c.y - 1 * s)
        }
        drawPath(path, ink.copy(alpha = alpha), style = Stroke(1.8f * s, cap = StrokeCap.Round))
    }
}

/** An ear with sound waves on the parent phone. */
internal fun DrawScope.drawEar(c: Offset, s: Float, color: Color) {
    val ear = Path().apply {
        moveTo(c.x - 8 * s, c.y - 4 * s)
        cubicTo(c.x - 8 * s, c.y - 18 * s, c.x + 12 * s, c.y - 18 * s, c.x + 10 * s, c.y - 2 * s)
        cubicTo(c.x + 9 * s, c.y + 6 * s, c.x + 2 * s, c.y + 6 * s, c.x + 2 * s, c.y + 12 * s)
        cubicTo(c.x + 2 * s, c.y + 18 * s, c.x - 6 * s, c.y + 18 * s, c.x - 7 * s, c.y + 12 * s)
    }
    drawPath(ear, color, style = Stroke(2.6f * s, cap = StrokeCap.Round))
}

internal fun DrawScope.drawSleepZs(o: Offset, s: Float, t: Float, color: Color) {
    for (i in 0 until 2) {
        val k = (t + i / 2f) % 1f
        val z = (5f + 3f * k) * s
        val x = o.x + 6 * s * k
        val y = o.y - 16 * s * k
        val alpha = sin(k * PI).toFloat()
        val path = Path().apply {
            moveTo(x - z / 2, y - z / 2); lineTo(x + z / 2, y - z / 2); lineTo(x - z / 2, y + z / 2); lineTo(x + z / 2, y + z / 2)
        }
        drawPath(path, color.copy(alpha = alpha), style = Stroke(1.8f * s, cap = StrokeCap.Round))
    }
}
