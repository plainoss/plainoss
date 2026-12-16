package app.plainoss.babymonitor.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import app.plainoss.babymonitor.protocol.SessionState
import app.plainoss.foundation.compose.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Colours for the baby, following the theme: soft pastels at dusk, red-only at night so the screen stays dark. */
private class BabyPalette(night: Boolean) {
    val skin = if (night) Color(0xFFE08C6E) else Color(0xFFF6D2B4)
    val skinShade = if (night) Color(0xFFBC6A4F) else Color(0xFFE9BB98)
    val cheek = if (night) Color(0xFFFF7E6B) else Color(0xFFF4A3A0)
    val ink = if (night) Color(0xFF1A0705) else Color(0xFF3A2A33)
    val blanket = if (night) Color(0xFF9C4634) else Color(0xFF8D8BD8)
    val blanketLight = if (night) Color(0xFFC7644B) else Color(0xFFA9A7EA)
    val hat = if (night) Color(0xFF963D2A) else Color(0xFF7FC8C0)
    val hatBand = if (night) Color(0xFFD97254) else Color(0xFFA9E0DA)
    val pacifier = if (night) Color(0xFFFF9866) else Color(0xFFF4B968)
    val tear = if (night) Color(0xFFFFB59A) else Color(0xFF8FD0FF)
    val mouth = if (night) Color(0xFF2B0A06) else Color(0xFF7A2E3A)
    val glint = if (night) Color(0x88FFD5C2) else Color(0xE6FFFFFF)
}

/**
 * A swaddled cartoon baby in a knitted hat that shows the nursery's state at a glance:
 * - quiet: asleep with a pacifier, breathing slowly, z's drifting up;
 * - stirring: one eye blinking open, a small "o" mouth, wriggling;
 * - crying: eyes squeezed shut, wailing, tears falling, little hands waving.
 * [level] (0–1) swells the halo with the live sound so the parent can see it's live. Only shown while the nursery
 * is really heard; [BabyOutline] stands in when it isn't.
 */
@Composable
fun BabyIllustration(
    state: SessionState,
    level: Float,
    modifier: Modifier = Modifier,
    /** False: a still picture (the start screen, where nothing is heard yet). */
    animate: Boolean = true,
) {
    val c = Bm.c
    val p = BabyPalette(c.night)
    val reduced = rememberReducedMotion()
    val shouldAnimate = animate && !reduced
    val breath: Float
    val fast: Float
    val wig: Float
    val zs: Float
    val tears: Float
    val blinkT: Float
    if (shouldAnimate) {
        val t = rememberInfiniteTransition()
        breath = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(3800, easing = LinearEasing))).value
        fast = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(480, easing = LinearEasing))).value
        wig = t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing))).value
        zs = t.animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing))).value
        tears = t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing))).value
        blinkT = t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing))).value
    } else {
        breath = 0f; fast = 0f; wig = 0f; zs = 0.4f; tears = if (state == SessionState.ALERT) 0.45f else 0f; blinkT = 0f
    }
    val shown by animateFloatAsState(level, tween(if (reduced) 0 else 160))
    val mood by animateFloatAsState(
        when (state) {
            SessionState.QUIET -> 0f
            SessionState.STIRRING -> 1f
            SessionState.ALERT -> 2f
        },
        tween(if (reduced) 0 else 500, easing = FastOutSlowInEasing),
    )
    val glow by animateColorAsState(
        when (state) {
            SessionState.QUIET -> c.accent
            SessionState.STIRRING -> c.warn
            SessionState.ALERT -> c.alert
        },
        tween(if (reduced) 0 else 600),
    )

    Canvas(modifier) {
        val s = size.minDimension / 200f // drawn on a 200×200 grid
        val asleep = (1f - mood).coerceIn(0f, 1f)
        val stirring = (1f - abs(mood - 1f)).coerceIn(0f, 1f)
        val crying = (mood - 1f).coerceIn(0f, 1f)
        val center = Offset(size.width / 2, size.height / 2)

        // Halo: swells with the sound.
        val haloR = 92 * s * (1f + 0.1f * shown)
        drawCircle(
            Brush.radialGradient(listOf(glow.copy(alpha = 0.30f + 0.25f * shown), glow.copy(alpha = 0.05f), Color.Transparent), center, haloR),
            haloR, center,
        )

        val breathe = 1f + sin(breath) * 0.018f * (asleep + stirring * 0.5f)
        val angle = sin(wig) * 4f * stirring + sin(fast) * 3f * crying
        translate(size.width / 2 - 100 * s, size.height / 2 - 100 * s) {
            val pivot = Offset(100 * s, 150 * s)
            rotate(angle, pivot = pivot) {
                scale(breathe, pivot = pivot) {
                    drawSwaddle(s, p)
                    drawHead(s, p, asleep, stirring, crying, blinkT)
                    drawHands(s, p, crying, fast)
                }
            }
            if (crying > 0.05f) drawTears(s, p, tears, crying)
            if (asleep > 0.05f) drawZs(s, glow, zs, asleep)
        }
    }
}

/** A dashed outline of the baby: shown while the nursery isn't heard, so nothing looks calm by mistake. */
@Composable
fun BabyOutline(modifier: Modifier = Modifier) {
    val color = Bm.c.muted
    Canvas(modifier) {
        val s = size.minDimension / 200f
        val stroke = Stroke(2.2f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7 * s, 7 * s)), cap = StrokeCap.Round)
        translate(size.width / 2 - 100 * s, size.height / 2 - 100 * s) {
            drawCircle(color, 46 * s, Offset(100 * s, 86 * s), style = stroke)
            val body = Path().apply {
                moveTo(36 * s, 150 * s)
                quadraticTo(100 * s, 120 * s, 164 * s, 150 * s)
                quadraticTo(164 * s, 192 * s, 100 * s, 192 * s)
                quadraticTo(36 * s, 192 * s, 36 * s, 150 * s)
            }
            drawPath(body, color, style = stroke)
        }
    }
}

private fun DrawScope.drawSwaddle(s: Float, p: BabyPalette) {
    val body = Path().apply {
        moveTo(36 * s, 150 * s)
        cubicTo(36 * s, 124 * s, 164 * s, 124 * s, 164 * s, 150 * s)
        cubicTo(166 * s, 178 * s, 132 * s, 194 * s, 100 * s, 194 * s)
        cubicTo(68 * s, 194 * s, 34 * s, 178 * s, 36 * s, 150 * s)
        close()
    }
    drawPath(body, p.blanket)
    for ((x, y) in listOf(70f to 170f, 118f to 176f, 96f to 160f, 142f to 162f, 58f to 154f)) drawStar(x * s, y * s, 5.5f * s, p.blanketLight)
    val fold = Path().apply {
        moveTo(40 * s, 142 * s)
        quadraticTo(100 * s, 116 * s, 160 * s, 142 * s)
        quadraticTo(100 * s, 152 * s, 40 * s, 142 * s)
        close()
    }
    drawPath(fold, p.blanketLight)
}

private fun DrawScope.drawStar(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path()
    for (i in 0 until 10) {
        val a = -PI / 2 + i * PI / 5
        val rr = if (i % 2 == 0) r else r * 0.45f
        val x = cx + (cos(a) * rr).toFloat()
        val y = cy + (sin(a) * rr).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}

private fun DrawScope.drawHead(s: Float, p: BabyPalette, asleep: Float, stirring: Float, crying: Float, blinkT: Float) {
    drawCircle(p.skinShade, 11 * s, Offset(56 * s, 92 * s))
    drawCircle(p.skinShade, 11 * s, Offset(144 * s, 92 * s))
    drawCircle(p.skin, 46 * s, Offset(100 * s, 86 * s))
    // Knitted hat with a rolled band and a pom-pom.
    val hat = Path().apply {
        moveTo(55 * s, 76 * s)
        cubicTo(58 * s, 30 * s, 142 * s, 30 * s, 145 * s, 76 * s)
        quadraticTo(100 * s, 64 * s, 55 * s, 76 * s)
        close()
    }
    drawPath(hat, p.hat)
    for (i in 0 until 5) {
        val x = (72 + i * 14) * s
        drawLine(p.hatBand.copy(alpha = 0.55f), Offset(x, (44 + abs(i - 2) * 3) * s), Offset(x, 64 * s), 2 * s, StrokeCap.Round)
    }
    drawPath(Path().apply { moveTo(54 * s, 76 * s); quadraticTo(100 * s, 63 * s, 146 * s, 76 * s) }, p.hatBand, style = Stroke(8 * s, cap = StrokeCap.Round))
    drawCircle(p.hatBand, 9.5f * s, Offset(100 * s, 33 * s))
    // Cheeks, rosier when crying.
    val cheek = p.cheek.copy(alpha = 0.55f + 0.4f * crying)
    drawOval(cheek, Offset(63 * s, 95 * s), Size(18 * s, 11 * s))
    drawOval(cheek, Offset(119 * s, 95 * s), Size(18 * s, 11 * s))

    val eye = Stroke(3.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when {
        crying > 0.5f -> {
            drawPath(Path().apply { moveTo(70 * s, 80 * s); lineTo(81 * s, 86 * s); lineTo(70 * s, 92 * s) }, p.ink, style = eye)
            drawPath(Path().apply { moveTo(130 * s, 80 * s); lineTo(119 * s, 86 * s); lineTo(130 * s, 92 * s) }, p.ink, style = eye)
        }
        stirring > 0.5f -> {
            drawPath(Path().apply { moveTo(68 * s, 86 * s); quadraticTo(75 * s, 92 * s, 82 * s, 86 * s) }, p.ink, style = eye)
            // The open eye blinks now and then.
            val blink = if (blinkT in 0.92f..0.97f) 0.15f else 1f
            drawOval(p.ink, Offset(117 * s, 86 * s - 8 * s * blink), Size(14 * s, 16 * s * blink))
            if (blink > 0.5f) drawCircle(p.glint, 2.4f * s, Offset(126.5f * s, 83 * s))
        }
        else -> {
            drawPath(Path().apply { moveTo(66 * s, 86 * s); quadraticTo(75 * s, 94 * s, 84 * s, 86 * s) }, p.ink, style = eye)
            drawPath(Path().apply { moveTo(116 * s, 86 * s); quadraticTo(125 * s, 94 * s, 134 * s, 86 * s) }, p.ink, style = eye)
            for ((a, b) in listOf(Offset(70f, 90f) to Offset(68f, 94f), Offset(76f, 91f) to Offset(76f, 95f), Offset(130f, 90f) to Offset(132f, 94f), Offset(124f, 91f) to Offset(124f, 95f))) {
                drawLine(p.ink.copy(alpha = 0.55f * asleep), Offset(a.x * s, a.y * s), Offset(b.x * s, b.y * s), 1.6f * s, StrokeCap.Round)
            }
        }
    }
    // Mouth: pacifier asleep, small "o" stirring, wide open crying.
    when {
        crying > 0.05f -> {
            val k = 0.4f + 0.6f * crying
            drawOval(p.mouth, Offset(100 * s - 13 * s * k, 112 * s - 11 * s * k), Size(26 * s * k, 22 * s * k))
            drawOval(p.cheek, Offset(100 * s - 7 * s * k, 115 * s), Size(14 * s * k, 7 * s * k))
        }
        stirring > 0.5f -> drawOval(p.mouth, Offset(95 * s, 104 * s), Size(10 * s, 12 * s))
        else -> {
            drawOval(p.pacifier, Offset(89 * s, 104 * s), Size(22 * s, 14 * s))
            drawCircle(p.ink.copy(alpha = 0.3f), 3.5f * s, Offset(100 * s, 111 * s))
            drawOval(p.pacifier, Offset(95 * s, 115 * s), Size(10 * s, 6 * s))
        }
    }
}

private fun DrawScope.drawHands(s: Float, p: BabyPalette, crying: Float, fast: Float) {
    // Little hands over the blanket's edge; they wave while crying.
    val wave = sin(fast) * 12f * crying
    rotate(-wave, pivot = Offset(66 * s, 150 * s)) {
        drawCircle(p.skin, 10 * s, Offset(80 * s - 22 * s * crying, 146 * s - 6 * s * crying))
    }
    rotate(wave, pivot = Offset(134 * s, 150 * s)) {
        drawCircle(p.skin, 10 * s, Offset(120 * s + 22 * s * crying, 146 * s - 6 * s * crying))
    }
}

private fun DrawScope.drawTears(s: Float, p: BabyPalette, t: Float, amount: Float) {
    for (side in listOf(-1f, 1f)) {
        for (i in 0 until 2) {
            val k = (t + i * 0.5f) % 1f
            val x = 100 * s + side * (27 + i * 4) * s
            val y = (96 + 28 * k) * s
            val a = (amount * (1f - k)).coerceIn(0f, 1f)
            val drop = Path().apply {
                moveTo(x, y - 6 * s)
                quadraticTo(x - 4 * s, y + 1 * s, x, y + 3 * s)
                quadraticTo(x + 4 * s, y + 1 * s, x, y - 6 * s)
                close()
            }
            drawPath(drop, p.tear.copy(alpha = a))
        }
    }
}

private fun DrawScope.drawZs(s: Float, color: Color, t: Float, amount: Float) {
    for (i in 0 until 3) {
        val k = (t + i / 3f) % 1f
        val z = (8f + 6f * k + i * 1.5f) * s
        val x = (150 + 14 * k) * s
        val y = (42 - 30 * k) * s
        val a = (sin(k * PI).toFloat() * amount).coerceIn(0f, 1f)
        val path = Path().apply {
            moveTo(x - z / 2, y - z / 2); lineTo(x + z / 2, y - z / 2); lineTo(x - z / 2, y + z / 2); lineTo(x + z / 2, y + z / 2)
        }
        drawPath(path, color.copy(alpha = a), style = Stroke(2.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
