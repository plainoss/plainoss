package app.plainoss.tuner.ui.display

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.tuner.R
import app.plainoss.tuner.ui.rememberReducedMotion
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.state.PitchState
import app.plainoss.tuner.state.StrobeHint
import app.plainoss.tuner.state.TunerDisplayMath
import app.plainoss.tuner.state.TunerReading
import app.plainoss.tuner.ui.strobeHintText
import app.plainoss.tuner.ui.theme.LocalTunerColors
import app.plainoss.tuner.ui.theme.TunerType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Everything a display needs for one frame. */
data class DisplayModel(
    val reading: TunerReading,
    val hint: String,
    val strobeHint: String,
    val description: String,
    val toleranceCents: Int,
    val naming: NoteNaming,
    val history: FloatArray,
    /** Short space (landscape, split screen): smaller letter and graphics. */
    val compact: Boolean = false,
)

/** Big note letter with accidental and octave, coloured by state. */
@Composable
fun NoteReadout(
    reading: TunerReading,
    naming: NoteNaming,
    color: Color,
    modifier: Modifier = Modifier,
    size: Float = 96f,
) {
    val midi = reading.noteMidi
    val c = LocalTunerColors.current
    Row(modifier, verticalAlignment = Alignment.Top) {
        if (midi == null) {
            // Nothing heard yet: a quiet placeholder keeps the layout from jumping.
            Text("·", style = TunerType.note.copy(fontSize = size.sp), color = c.track)
            return@Row
        }
        val p = TunerDisplayMath.noteParts(midi, naming)
        Text(p.letter, style = TunerType.note.copy(fontSize = size.sp), color = color)
        Column(Modifier.padding(top = (size * 0.1f).dp, start = 2.dp)) {
            Text(p.accidental.ifEmpty { " " }, style = TunerType.note.copy(fontSize = (size * 0.42f).sp), color = color)
            Text(p.octave, style = TunerType.small.copy(fontSize = (size * 0.22f).sp), color = c.muted)
        }
    }
}

@Composable
private fun LtrContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

@Composable
private fun animatedStateColor(state: PitchState, reducedMotion: Boolean): Color {
    val c = LocalTunerColors.current
    val target = c.of(state)
    return if (reducedMotion) target else animateColorAsState(target, tween(180), label = "state").value
}

@Composable
private fun Readout(m: DisplayModel, color: Color) {
    val c = LocalTunerColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
        Text(TunerDisplayMath.centsText(m.reading, fine = m.toleranceCents == 1), style = TunerType.readout, color = color)
        m.reading.hz?.let { Text(TunerDisplayMath.hzText(it), style = TunerType.small, color = c.muted, modifier = Modifier.padding(bottom = 4.dp)) }
    }
}

/**
 * The hint always takes the height of two full-size lines, so the note, gauge and readout above
 * it never move when the hint changes while tuning. Long translations shrink step by step until
 * they fit that slot (three smaller lines if needed); only text that cannot fit even at the
 * smallest size is ellipsized.
 */
@Composable
internal fun Hint(text: String, color: Color, modifier: Modifier = Modifier, style: TextStyle = TunerType.hint) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.padding(horizontal = 16.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val slot = with(density) { (style.lineHeight.value * 2).sp.toPx() }
        val width = constraints.maxWidth
        val fitted = remember(text, style, width, slot) {
            var size = style.fontSize.value
            var fit = style.copy(textAlign = TextAlign.Center)
            while (true) {
                fit = style.copy(fontSize = size.sp, lineHeight = (size * HINT_LINE).sp, textAlign = TextAlign.Center)
                val layout = measurer.measure(text, fit, constraints = Constraints(maxWidth = width))
                if (layout.size.height <= slot + 0.5f || size <= HINT_MIN_SP) break
                size -= 1f
            }
            fit
        }
        val lines = with(density) { (slot / (fitted.lineHeight.value.sp.toPx())).toInt().coerceAtLeast(1) }
        Text(
            text,
            style = fitted,
            color = color,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().height(with(density) { slot.toDp() }),
        )
    }
}

private const val HINT_MIN_SP = 11f
private const val HINT_LINE = 1.25f

private val DIAL_TICKS = ((-50..-15 step 5) + (-10..10) + (15..50 step 5)).toIntArray()
private val DIAL_LABELS = arrayOf(-50 to "−50", -10 to "−10", 10 to "+10", 50 to "+50")
private val DIAL_ACCIDENTALS = arrayOf(-1 to "♭", 1 to "♯")
private val STROBE_BAND_WIDTHS_DP = floatArrayOf(10f, 20f, 40f)
private val TRACE_GRID_VALUES = intArrayOf(-50, -25, 0, 25, 50)
private val TRACE_GRID_LABELS = arrayOf("−50", "−25", "0", "+25", "+50")

private fun Modifier.describe(m: DisplayModel) = clearAndSetSemantics {
    contentDescription = m.description
    liveRegion = LiveRegionMode.Polite
}

/** Classic needle gauge: −50…+50 cents, green zone for the tolerance, damped needle. */
@Composable
fun DialDisplay(m: DisplayModel, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val color = animatedStateColor(m.reading.state, reducedMotion)
    val target = if (m.reading.hasSignal) TunerDisplayMath.dialAngle(m.reading.cents.toFloat()) else 0f
    val angle = if (reducedMotion) {
        target
    } else {
        animateFloatAsState(target, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "needle").value
    }
    val labelStyle = remember(c.muted) {
        TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = c.muted, textDirection = TextDirection.Ltr)
    }
    val accidentalStyle = remember(c.muted) {
        TextStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp, color = c.muted, textDirection = TextDirection.Ltr)
    }
    val measurer = rememberTextMeasurer()
    val labelLayouts = remember(measurer, labelStyle) {
        DIAL_LABELS.map { (cents, text) -> cents to measurer.measure(text, labelStyle, layoutDirection = LayoutDirection.Ltr) }
    }
    val accidentalLayouts = remember(measurer, accidentalStyle) {
        DIAL_ACCIDENTALS.map { (side, text) -> side to measurer.measure(text, accidentalStyle, layoutDirection = LayoutDirection.Ltr) }
    }
    Column(modifier.describe(m), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        LtrContent { NoteReadout(m.reading, m.naming, color, size = if (m.compact) 64f else 96f) }
        // Takes up to its preferred height but shrinks so the readout and hint stay visible.
        LtrContent {
            Box(
                Modifier.weight(1f, fill = false)
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .height(if (m.compact) 130.dp else 176.dp)
                    .padding(horizontal = 12.dp),
            ) {
                // Static dial face cached separately so only the needle redraws per audio tick.
                Spacer(
                    Modifier.fillMaxSize().drawWithCache {
                        val cx = size.width / 2
                        val cy = size.height - 14.dp.toPx()
                        val r = minOf(size.width / 2 - 28.dp.toPx(), size.height - 38.dp.toPx())
                        if (r <= 24.dp.toPx()) {
                            return@drawWithCache onDrawBehind {}
                        }
                        fun polar(cents: Float, radius: Float): Offset {
                            val a = TunerDisplayMath.dialAngle(cents) * PI.toFloat() / 180f
                            return Offset(cx + radius * sin(a), cy - radius * cos(a))
                        }
                        val tolDeg = TunerDisplayMath.dialAngle(m.toleranceCents.toFloat())
                        val arcTopLeft = Offset(cx - r - 5.dp.toPx(), cy - r - 5.dp.toPx())
                        val arcSize = Size(2 * (r + 5.dp.toPx()), 2 * (r + 5.dp.toPx()))
                        val arcStroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
                        val arcColor = c.tuned.copy(alpha = 0.38f)
                        val majorLen = 18.dp.toPx()
                        val midLen = 11.dp.toPx()
                        val minorLen = 6.dp.toPx()
                        val majorW = 2.dp.toPx()
                        val minorW = 1.5.dp.toPx()
                        val tickCount = DIAL_TICKS.size
                        val tickStarts = Array(tickCount) { Offset.Zero }
                        val tickEnds = Array(tickCount) { Offset.Zero }
                        val tickMajor = BooleanArray(tickCount)
                        for (i in 0 until tickCount) {
                            val t = DIAL_TICKS[i]
                            val major = abs(t) == 0 || abs(t) == 10 || abs(t) == 50
                            val inner = r - when {
                                major -> majorLen
                                t % 5 == 0 -> midLen
                                else -> minorLen
                            }
                            tickStarts[i] = polar(t.toFloat(), r)
                            tickEnds[i] = polar(t.toFloat(), inner)
                            tickMajor[i] = major
                        }
                        val labelRadius = r + 18.dp.toPx()
                        val labelPositions = labelLayouts.map { (cents, layout) ->
                            val p = polar(cents.toFloat(), labelRadius)
                            layout to Offset(p.x - layout.size.width / 2, p.y - layout.size.height / 2)
                        }
                        val endRad = 70f * PI.toFloat() / 180f
                        val endRadius = r + 2.dp.toPx()
                        val accidentalPositions = accidentalLayouts.map { (side, layout) ->
                            val px = cx + side * endRadius * sin(endRad)
                            val py = cy - endRadius * cos(endRad)
                            layout to Offset(px - layout.size.width / 2, py - layout.size.height / 2)
                        }
                        onDrawBehind {
                            drawArc(
                                arcColor,
                                startAngle = -90f - tolDeg,
                                sweepAngle = 2 * tolDeg,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = arcStroke,
                            )
                            for (i in 0 until tickCount) {
                                val major = tickMajor[i]
                                drawLine(if (major) c.muted else c.track, tickStarts[i], tickEnds[i], if (major) majorW else minorW)
                            }
                            for ((layout, pos) in labelPositions) {
                                drawText(layout, topLeft = pos)
                            }
                            for ((layout, pos) in accidentalPositions) {
                                drawText(layout, topLeft = pos)
                            }
                        }
                    },
                )
                Canvas(Modifier.fillMaxSize()) {
                    val cx = size.width / 2
                    val cy = size.height - 14.dp.toPx()
                    val r = minOf(size.width / 2 - 28.dp.toPx(), size.height - 38.dp.toPx())
                    if (r <= 24.dp.toPx()) return@Canvas
                    rotate(angle, pivot = Offset(cx, cy)) {
                        drawLine(color, Offset(cx, cy), Offset(cx, cy - r + 4.dp.toPx()), 3.5.dp.toPx(), cap = StrokeCap.Round)
                    }
                    drawCircle(color, 7.dp.toPx(), Offset(cx, cy))
                }
            }
        }
        LtrContent { Readout(m, color) }
        Hint(m.hint, color, Modifier.padding(top = 6.dp))
    }
}

/**
 * Strobe: three bands of stripes (1×, 2×, 4×) that drift at a speed proportional to the cents
 * error and stand still when in tune, revealing sub-cent drift that a needle hides.
 */
@Composable
fun StrobeDisplay(m: DisplayModel, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val color = animatedStateColor(m.reading.state, reducedMotion)
    val latest by rememberUpdatedState(m.reading)
    val phase = remember { mutableFloatStateOf(0f) }
    val stripePath = remember { Path() }
    // Animate only while there is sound; a silent strobe stands still and costs no frames.
    LaunchedEffect(m.reading.hasSignal, reducedMotion) {
        if (!m.reading.hasSignal || reducedMotion) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) {
                val dt = (now - last) / 1e9f
                val r = latest
                if (r.hasSignal) phase.floatValue = (phase.floatValue + r.cents.toFloat().coerceIn(-300f, 300f) * 1.1f * dt) % 1024f
            }
            last = now
        }
    }
    val glowTarget = if (m.reading.state == PitchState.InTune) 1f else 0f
    val glow = if (reducedMotion) glowTarget else animateFloatAsState(glowTarget, tween(250), label = "glow").value
    Column(modifier.describe(m), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        LtrContent { NoteReadout(m.reading, m.naming, color, size = if (m.compact) 56f else 76f) }
        LtrContent {
            Canvas(
                Modifier.weight(1f, fill = false)
                    .padding(horizontal = 20.dp, vertical = if (m.compact) 8.dp else 14.dp)
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
                    .height(if (m.compact) 96.dp else 150.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                drawRect(c.surface)
                val alpha = if (m.reading.hasSignal) 0.95f else 0.18f
                val bandH = size.height / 3
                val bandPad = 6.dp.toPx()
                val rectH = bandH - 2 * bandPad
                val currentPhase = phase.floatValue
                stripePath.reset()
                for (i in STROBE_BAND_WIDTHS_DP.indices) {
                    val w = STROBE_BAND_WIDTHS_DP[i].dp.toPx()
                    val period = 2f * w
                    val speedMul = 1 shl i
                    val shift = ((currentPhase * speedMul).dp.toPx()) % period
                    val top = i * bandH + bandPad
                    val bottom = top + rectH
                    var x = -period + shift
                    while (x < size.width + w) {
                        stripePath.addRect(Rect(x, top, x + w, bottom))
                        x += period
                    }
                }
                drawPath(stripePath, color.copy(alpha = alpha))
                if (glow > 0.01f) {
                    drawRoundRect(c.tuned.copy(alpha = glow), style = Stroke(3.dp.toPx()), cornerRadius = CornerRadius(16.dp.toPx()))
                }
            }
        }
        LtrContent { Readout(m, color) }
        Hint(m.strobeHint, color, Modifier.padding(top = 6.dp))
    }
}

/**
 * Field: the whole area is the signal. Colour says flat, sharp or in tune; a bright level line
 * rises above or falls below the centre line behind a crisp readout card. Readable from a mic stand.
 */
@Composable
fun FieldDisplay(m: DisplayModel, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val r = m.reading
    val stateColor = c.of(r.state)
    val alpha = TunerDisplayMath.fieldAccentAlpha(r)
    val bg = when {
        !r.hasSignal -> c.surface
        r.state == PitchState.InTune -> c.tuned.copy(alpha = alpha)
        r.cents < 0 -> c.flat.copy(alpha = alpha)
        else -> c.sharp.copy(alpha = alpha)
    }
    val animBg = if (reducedMotion) bg else animateColorAsState(bg, tween(220), label = "field").value
    val targetLevel = TunerDisplayMath.fieldLevelOffset(r)
    val level = if (reducedMotion) targetLevel else animateFloatAsState(targetLevel, spring(0.8f, 300f), label = "level").value
    val fg = c.onSurface
    Box(modifier.describe(m).clip(RoundedCornerShape(28.dp)).background(c.background).background(animBg)) {
        LtrContent {
            Box(Modifier.fillMaxSize()) {
                // Static dashed center line cached separately from the moving level line.
                Spacer(
                    Modifier.fillMaxSize().drawWithCache {
                        val y = size.height / 2
                        val margin = 18.dp.toPx()
                        val dash = 10.dp.toPx()
                        val effect = PathEffect.dashPathEffect(floatArrayOf(dash * 0.6f, dash * 0.4f))
                        val dashColor = fg.copy(alpha = 0.4f)
                        val strokeW = 2.dp.toPx()
                        onDrawBehind {
                            drawLine(
                                dashColor,
                                Offset(margin, y),
                                Offset(size.width - margin, y),
                                strokeWidth = strokeW,
                                pathEffect = effect,
                            )
                        }
                    },
                )
                Canvas(Modifier.fillMaxSize()) {
                    val y = size.height / 2
                    val ly = (y + level.dp.toPx()).coerceIn(12.dp.toPx(), size.height - 12.dp.toPx())
                    drawLine(fg.copy(alpha = if (r.hasSignal) 0.95f else 0.3f), Offset(8.dp.toPx(), ly), Offset(size.width - 8.dp.toPx(), ly), 5.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
        Column(
            Modifier.align(Alignment.Center)
                .padding(horizontal = 48.dp)
                .widthIn(min = 200.dp, max = 280.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(c.background.copy(alpha = 0.92f))
                .border(1.5.dp, stateColor.copy(alpha = if (r.hasSignal) 0.6f else 0.25f), RoundedCornerShape(24.dp))
                .padding(horizontal = 20.dp, vertical = if (m.compact) 12.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LtrContent { NoteReadout(r, m.naming, stateColor, size = if (m.compact) 72f else 112f) }
            Hint(m.hint, fg, style = TunerType.hint.copy(fontSize = if (m.compact) 18.sp else 21.sp, lineHeight = 26.sp))
            // Always laid out, so the note does not shift when a signal starts or stops.
            LtrContent {
                Text(
                    if (r.hasSignal) TunerDisplayMath.centsText(r) + (r.hz?.let { " · " + TunerDisplayMath.hzText(it) } ?: "") else " ",
                    style = TunerType.small,
                    color = fg.copy(alpha = 0.85f),
                    maxLines = 1,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Trace: cents over the last few seconds, so stability and slipping pegs become visible. */
@Composable
fun TraceDisplay(m: DisplayModel, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val color = animatedStateColor(m.reading.state, reducedMotion)
    val labelStyle = remember(c.muted) {
        TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = c.muted, textDirection = TextDirection.Ltr)
    }
    val measurer = rememberTextMeasurer()
    val gridLayouts = remember(measurer, labelStyle) {
        TRACE_GRID_LABELS.map { measurer.measure(it, labelStyle, layoutDirection = LayoutDirection.Ltr) }
    }
    val tunedPath = remember { Path() }
    val flatPath = remember { Path() }
    val sharpPath = remember { Path() }
    Column(modifier.describe(m).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        LtrContent {
            Row(Modifier.fillMaxWidth().widthIn(max = 420.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                NoteReadout(m.reading, m.naming, color, size = if (m.compact) 44f else 64f)
                Column(horizontalAlignment = Alignment.End) {
                    Text(TunerDisplayMath.centsText(m.reading, fine = m.toleranceCents == 1), style = TunerType.readout, color = color)
                    m.reading.hz?.let { Text(TunerDisplayMath.hzText(it), style = TunerType.small, color = c.muted) }
                }
            }
        }
        LtrContent {
            Box(
                Modifier.weight(1f, fill = false)
                    .padding(vertical = 10.dp)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .height(if (m.compact) 150.dp else 260.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                // Static surface, tolerance band, grid lines and labels cached separately from the curve.
                Spacer(
                    Modifier.fillMaxSize().drawWithCache {
                        val left = 32.dp.toPx()
                        val right = size.width - 8.dp.toPx()
                        val midY = size.height / 2
                        val half = midY - 12.dp.toPx()
                        fun yOf(cents: Float) = midY - cents.coerceIn(-50f, 50f) / 50f * half
                        val tol = m.toleranceCents.toFloat()
                        val tolTop = yOf(tol)
                        val tolHeight = yOf(-tol) - tolTop
                        val tolColor = c.tuned.copy(alpha = 0.14f)
                        val labelGap = 5.dp.toPx()
                        val strokeW = 1.dp.toPx()
                        val zeroColor = c.onSurface.copy(alpha = 0.25f)
                        val gridColor = c.onSurface.copy(alpha = 0.07f)
                        val gridYs = FloatArray(TRACE_GRID_VALUES.size) { i -> yOf(TRACE_GRID_VALUES[i].toFloat()) }
                        onDrawBehind {
                            drawRect(c.surface)
                            drawRect(tolColor, Offset(left, tolTop), Size(right - left, tolHeight))
                            for (i in TRACE_GRID_VALUES.indices) {
                                val gy = gridYs[i]
                                val isZero = TRACE_GRID_VALUES[i] == 0
                                drawLine(if (isZero) zeroColor else gridColor, Offset(left, gy), Offset(right, gy), strokeW)
                                val layout = gridLayouts[i]
                                drawText(layout, topLeft = Offset(left - labelGap - layout.size.width, gy - layout.size.height / 2))
                            }
                        }
                    },
                )
                Canvas(Modifier.fillMaxSize()) {
                    val left = 32.dp.toPx()
                    val right = size.width - 8.dp.toPx()
                    val midY = size.height / 2
                    val half = midY - 12.dp.toPx()
                    fun yOf(cents: Float) = midY - cents.coerceIn(-50f, 50f) / 50f * half
                    val tol = m.toleranceCents.toFloat()
                    val h = m.history
                    val n = h.size
                    if (n > 1) {
                        val step = (right - left) / (TunerDisplayMath.HISTORY_SIZE - 1)
                        tunedPath.reset()
                        flatPath.reset()
                        sharpPath.reset()
                        var prevX = 0f
                        var prevY = 0f
                        var hasPrev = false
                        for (i in 0 until n) {
                            val v = h[i]
                            if (v.isNaN()) {
                                hasPrev = false
                                continue
                            }
                            val px = right - (n - 1 - i) * step
                            val py = yOf(v)
                            if (hasPrev) {
                                val targetPath = when {
                                    abs(v) <= tol -> tunedPath
                                    v < 0 -> flatPath
                                    else -> sharpPath
                                }
                                targetPath.moveTo(prevX, prevY)
                                targetPath.lineTo(px, py)
                            }
                            prevX = px
                            prevY = py
                            hasPrev = true
                        }
                        val curveStroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
                        drawPath(tunedPath, c.tuned, style = curveStroke)
                        drawPath(flatPath, c.flat, style = curveStroke)
                        drawPath(sharpPath, c.sharp, style = curveStroke)
                        if (m.reading.hasSignal && !h[n - 1].isNaN()) {
                            drawCircle(color, 5.dp.toPx(), Offset(right, yOf(h[n - 1])))
                        }
                    }
                }
            }
        }
        Hint(m.hint, color)
    }
}

/** Small dot that pulses with the input level, so players see the microphone is live. */
@Composable
fun ListeningDot(levelDb: Float, hasSignal: Boolean, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val reducedMotion = rememberReducedMotion()
    val level = TunerDisplayMath.listeningDotLevel(levelDb)
    val targetScale = 0.55f + 0.45f * level
    val scale = if (reducedMotion) 0.85f else animateFloatAsState(targetScale, tween(90), label = "dot").value
    val label = stringResource(if (hasSignal) R.string.hearing_sound else R.string.listening)
    Canvas(modifier.size(10.dp).semantics { contentDescription = label }) {
        drawCircle(c.tuned.copy(alpha = 0.2f), radius = size.minDimension / 2)
        drawCircle(c.tuned.copy(alpha = if (reducedMotion) 1f else (0.5f + 0.5f * level)), radius = size.minDimension / 2 * scale)
    }
}

/** Labeled mic-status pill showing that the microphone is actively listening. */
@Composable
fun ListeningStatusPill(levelDb: Float, hasSignal: Boolean, modifier: Modifier = Modifier) {
    val c = LocalTunerColors.current
    val a11yLabel = stringResource(if (hasSignal) R.string.hearing_sound else R.string.listening)
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.surface)
            .then(if (!c.isDark) Modifier.border(1.dp, c.track.copy(alpha = 0.4f), RoundedCornerShape(50)) else Modifier)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clearAndSetSemantics { contentDescription = a11yLabel },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ListeningDot(levelDb = levelDb, hasSignal = hasSignal)
        Text(
            stringResource(R.string.listening),
            color = c.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
