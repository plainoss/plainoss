package app.plainoss.speedometer.ui.gauge

import app.plainoss.speedometer.R

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.plainoss.speedometer.core.LengthUnit
import app.plainoss.speedometer.gauge.GaugeScale
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedColors
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource

/**
 * The Tape gauge, in primary-flight-display grammar: a speed tape scrolling behind a fixed
 * boxed readout, a red striped band from the limit up, an amber trend vector to where the
 * speed will be in 10 s, a heading strip on top and an altitude tape on the right, with the
 * predicted speed and the limit between them. Small boxes drop the heading, altitude and
 * the middle column and keep the speed tape.
 *
 * Text sizes follow the box, not the font scale.
 */
@Composable
fun TapeGauge(model: GaugeModel, modifier: Modifier = Modifier, digitsTag: String? = SPEED_DIGITS_TAG) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val paths = remember { TapePaths() }
    val measurer = rememberTextMeasurer(cacheSize = 96)

    val speedValue = model.speedMps?.let { model.unit.fromMps(it).toFloat() }
    val tape = remember { Animatable(speedValue ?: 0f) }
    LaunchedEffect(speedValue, reduced) {
        if (speedValue == null) return@LaunchedEffect
        if (reduced) tape.snapTo(speedValue) else tape.animateTo(speedValue, tween(TAPE_TWEEN_MS, easing = LinearOutSlowInEasing))
    }
    val altUnit = model.unit.altitudeUnit
    val altValue = model.altitudeM?.let { altUnit.fromMeters(it).toFloat() }
    val alt = remember { Animatable(altValue ?: 0f) }
    LaunchedEffect(altValue, reduced) {
        if (altValue == null) return@LaunchedEffect
        if (reduced) alt.snapTo(altValue) else alt.animateTo(altValue, tween(TAPE_TWEEN_MS))
    }
    val heading = remember { Animatable(model.headingDeg?.toFloat() ?: 0f) }
    LaunchedEffect(model.headingDeg, reduced) {
        val target = model.headingDeg ?: return@LaunchedEffect
        val goal = heading.value + GaugeMath.shortestTurn(heading.value.toDouble(), target).toFloat()
        if (reduced) heading.snapTo(goal) else heading.animateTo(goal, tween(TAPE_TWEEN_MS))
    }

    val blank = model.speed == null
    val shown = animatedSpeed(model.speed)
    val digitsColor = animatedColor(
        when {
            blank || model.dimmed -> colors.dim
            model.over -> colors.red
            else -> colors.ink
        },
    )
    val boxStroke = animatedColor(if (model.over && !model.dimmed && !blank) colors.red else colors.ink)
    val spoken = model.speed?.let { format.spokenSpeed(it, model.unit) } ?: stringResource(R.string.speak_no_speed)
    val unitLabel = format.speedSymbol(model.unit).uppercase(format.locale)
    val altLabel = stringResource(R.string.tape_altitude, format.lengthSymbol(altUnit)).uppercase(format.locale)
    val in10Label = stringResource(R.string.tape_in_10_s).uppercase(format.locale)
    val limitLabel = stringResource(R.string.tape_limit).uppercase(format.locale)
    val compass = stringArrayResource(R.array.compass_points_8).toList()
    val base = remember(model.unit) { GaugeScale.of(model.unit, GaugeScale.fullScales(model.unit).first()) }
    val accel = model.accelMps2?.let { model.unit.fromMps(it) }
    val predicted = if (!blank && !model.dimmed && accel != null) GaugeMath.predicted(model.unit.fromMps(model.speedMps ?: 0.0), accel) else null
    val headingText = model.headingDeg?.let { format.int(it.roundToInt().mod(360)) + "°" } ?: SpeedFormat.BLANK
    val headingSpoken = model.headingDeg?.let { stringResource(R.string.gauge_heading_description, format.heading(it)) }
    val altSpoken = model.altitudeM?.let { stringResource(R.string.gauge_altitude_description, format.altitude(it, altUnit)) }
    val overText = if (model.over && !model.dimmed && !blank) stringResource(R.string.over_by, format.int(model.overBy)) else null

    BoxWithConstraints(modifier) {
        val compact = maxHeight < 220.dp || maxWidth < 200.dp
        val headingH = if (!compact && maxHeight >= 320.dp) 70.dp else 0.dp
        val labelH = if (compact) 0.dp else 18.dp
        val speedW = if (compact) maxWidth else min(maxWidth * 0.42f, 160.dp)
        val altW = if (compact) 0.dp else min(maxWidth * 0.24f, 92.dp)
        val tapeTop = headingH + labelH
        val tapeH = maxHeight - tapeTop
        val boxH = (tapeH * 0.17f).coerceIn(44.dp, 92.dp)
        fun Dp.px() = with(density) { toPx() }
        fun Dp.fixed(): TextUnit = with(density) { toSp() }
        val style = TextStyle(fontFamily = NumeralStyle.fontFamily, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
        val labelSize = (tapeH / 26).coerceIn(11.dp, 16.dp).fixed()
        val smallLabel = TextStyle(fontFamily = NumeralStyle.fontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.dp.fixed(), fontSize = 10.5.dp.fixed(), color = colors.muted)

        val geo = TapeGeometry(
            headingH = headingH.px(),
            labelH = labelH.px(),
            speedW = speedW.px(),
            altW = altW.px(),
            boxH = boxH.px(),
            dp = 1.dp.px(),
        )
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            // Instrument graphics: canvases are not mirrored, so the tapes read the same in RTL.
            if (geo.headingH > 0) {
                drawHeadingStrip(geo, heading.value, model.headingDeg != null && !model.headingStale, compass, headingText, format::int, measurer, style.copy(fontSize = 12.5.dp.fixed()), colors, paths)
            }
            if (!compact) {
                drawLabel(measurer, unitLabel, smallLabel, Offset(geo.dp * 2, geo.headingH + geo.dp))
                drawLabel(measurer, altLabel, smallLabel, Offset(size.width - geo.altW, geo.headingH + geo.dp))
            }
            drawSpeedTape(geo, tape.value, base, model.limit, predicted, format::int, measurer, style.copy(fontSize = labelSize), colors, blank, paths)
            if (geo.altW > 0) drawAltTape(geo, alt.value, altUnit, altValue != null, format::int, measurer, style.copy(fontSize = 12.dp.fixed()), colors, paths)
            if (!compact) {
                drawMiddle(geo, in10Label, predicted?.let { format.int(it.roundToInt()) } ?: SpeedFormat.BLANK, limitLabel, model.limit?.let { format.int(it) } ?: SpeedFormat.BLANK, overText, measurer, smallLabel, style.copy(fontSize = 18.dp.fixed()), colors)
            }
            // Readout box last, over the tape.
            drawReadoutBox(geo, boxStroke, colors.background, paths.readoutBox)
            if (!blank) {
                val digitStyle = style.copy(fontWeight = FontWeight.SemiBold, fontSize = (boxH * 0.74f).fixed(), color = digitsColor, letterSpacing = (-0.5).dp.fixed())
                val layout = measurer.measure(format.int(shown), digitStyle)
                val right = geo.boxRight - geo.dp * 10
                drawText(layout, topLeft = Offset(right - layout.size.width, geo.centerY(size.height) - layout.size.height / 2f))
            }
            if (geo.altW > 0) {
                val altText = altValue?.let { format.int(it.roundToInt()) } ?: SpeedFormat.BLANK
                drawAltBox(geo, altText, measurer, style.copy(fontSize = 17.dp.fixed(), color = if (altValue != null) colors.ink else colors.dim), colors, paths.altBox)
            }
        }

        // Semantics and test hooks over the drawn readouts.
        val boxWidth = with(density) { (geo.boxRight - geo.dp * 4).toDp() }
        val boxTop = tapeTop + tapeH / 2 - boxH / 2
        if (blank) {
            BlankSpeed(
                dashWidth = (boxH * 0.6f),
                acquiring = model.acquiring,
                spoken = spoken,
                modifier = Modifier.offset(x = 4.dp, y = boxTop).size(boxWidth, boxH),
                ringDiameter = boxH * 2.6f,
                thickness = 3.dp,
                digitsTag = digitsTag,
            )
        } else {
            Box(
                Modifier
                    .offset(x = 4.dp, y = boxTop)
                    .size(boxWidth, boxH)
                    .then(if (digitsTag != null) Modifier.testTag(digitsTag) else Modifier)
                    .semantics {
                        text = AnnotatedString(format.int(model.speed ?: 0))
                        contentDescription = spoken
                    },
            )
        }
        if (headingH > 0.dp && headingSpoken != null) {
            Box(Modifier.size(maxWidth, headingH).semantics { contentDescription = headingSpoken })
        }
        if (altW > 0.dp && altSpoken != null) {
            Box(Modifier.offset(x = maxWidth - altW, y = boxTop).size(altW, boxH).semantics { contentDescription = altSpoken })
        }
    }
}

/** Pixel layout of the tape gauge, shared by the draw helpers. */
private class TapeGeometry(
    val headingH: Float,
    val labelH: Float,
    val speedW: Float,
    val altW: Float,
    val boxH: Float,
    val dp: Float,
) {
    val tapeTop: Float get() = headingH + labelH
    /** Right edge of the speed tape; the readout box points past it. */
    val tapeRight: Float get() = speedW - 12 * dp
    val boxRight: Float get() = tapeRight - 6 * dp
    fun centerY(height: Float): Float = tapeTop + (height - tapeTop) / 2
}

private fun DrawScope.drawLabel(measurer: TextMeasurer, text: String, style: TextStyle, at: Offset) {
    drawText(measurer.measure(text, style), topLeft = at)
}

private class TapePaths {
    val speedMajor = Path()
    val speedMinor = Path()
    val barber = Path()
    val readoutBox = Path()
    val altMajor = Path()
    val altMinor = Path()
    val altBox = Path()
    val headingMajor = Path()
    val headingMinor = Path()
}

private fun DrawScope.drawSpeedTape(
    g: TapeGeometry,
    value: Float,
    base: GaugeScale,
    limit: Int?,
    predicted: Double?,
    digits: (Int) -> String,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    colors: SpeedColors,
    blank: Boolean,
    paths: TapePaths,
) {
    val top = g.tapeTop
    val bottom = size.height
    val h = bottom - top
    val right = g.tapeRight
    val cy = g.centerY(size.height)
    val span = base.fullScale * VISIBLE_SPAN
    val k = h / span
    fun y(v: Double) = cy - ((v - value) * k).toFloat()
    val radius = CornerRadius(10 * g.dp)
    drawRoundRect(colors.surface1, Offset(0f, top), Size(right, h), radius)
    clipRect(0f, top, right, bottom) {
        if (limit != null) {
            val bandTop = top
            val bandBottom = y(limit.toDouble()).coerceAtMost(bottom)
            if (bandBottom > bandTop) drawBarber(Rect(right - 7 * g.dp, bandTop, right, bandBottom), colors.red, paths.barber)
        }
        paths.speedMajor.rewind()
        paths.speedMinor.rewind()
        val ticks = GaugeMath.tapeTicks(value.toDouble(), span / 2 + base.labelStep, base.minorStep)
        for (v in ticks) {
            val yy = y(v.toDouble())
            val major = v % base.majorStep == 0
            val hot = limit != null && v >= limit
            val len = if (major) 16 * g.dp else 9 * g.dp
            val tickPath = if (major) paths.speedMajor else paths.speedMinor
            tickPath.moveTo(right - 7 * g.dp - len, yy)
            tickPath.lineTo(right - 7 * g.dp, yy)
            if (v % base.labelStep == 0) {
                val layout = measurer.measure(digits(v), labelStyle.copy(color = if (hot) colors.red else MAJOR_TICK))
                drawText(layout, topLeft = Offset(right - 7 * g.dp - len - 6 * g.dp - layout.size.width, yy - layout.size.height / 2f))
            }
        }
        if (!paths.speedMinor.isEmpty) drawPath(paths.speedMinor, MINOR_TICK, style = Stroke(1.1f * g.dp))
        if (!paths.speedMajor.isEmpty) drawPath(paths.speedMajor, MAJOR_TICK, style = Stroke(1.6f * g.dp))
    }
    drawRoundRect(colors.line, Offset(0f, top), Size(right, h), radius, style = Stroke(g.dp))
    // Trend vector: where the speed will be in 10 s, along the tape's right edge.
    if (!blank && predicted != null) {
        val len = ((predicted - value) * k).toFloat().coerceIn(-(h / 2 - 8 * g.dp), h / 2 - 8 * g.dp)
        if (abs(len) > 4 * g.dp) {
            val x = right + 4 * g.dp
            drawLine(colors.amber, Offset(x, cy), Offset(x, cy - len), 3 * g.dp, StrokeCap.Butt)
            drawLine(colors.amber, Offset(x - 5 * g.dp, cy - len), Offset(x + 5 * g.dp, cy - len), 3 * g.dp, StrokeCap.Butt)
        }
    }
}

/** Red/dark diagonal stripes, the aviation "barber pole" above the limit. */
private fun DrawScope.drawBarber(rect: Rect, red: Color, path: Path) {
    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
        drawRect(BARBER_DARK, rect.topLeft, rect.size)
        path.rewind()
        val step = rect.width * 1.4f
        var y = rect.top - rect.width
        while (y < rect.bottom + rect.width) {
            path.moveTo(rect.left, y + rect.width)
            path.lineTo(rect.right, y)
            path.lineTo(rect.right, y + step / 2)
            path.lineTo(rect.left, y + rect.width + step / 2)
            path.close()
            y += step
        }
        if (!path.isEmpty) drawPath(path, red)
    }
}

private fun DrawScope.drawReadoutBox(g: TapeGeometry, stroke: Color, fill: Color, path: Path) {
    val cy = g.centerY(size.height)
    val half = g.boxH / 2
    val notch = minOf(half * 0.45f, 10 * g.dp)
    path.rewind()
    path.moveTo(4 * g.dp, cy - half)
    path.lineTo(g.boxRight, cy - half)
    path.lineTo(g.boxRight, cy - notch)
    path.lineTo(g.boxRight + 12 * g.dp, cy)
    path.lineTo(g.boxRight, cy + notch)
    path.lineTo(g.boxRight, cy + half)
    path.lineTo(4 * g.dp, cy + half)
    path.close()
    drawPath(path, fill)
    drawPath(path, stroke, style = Stroke(1.6f * g.dp))
}

private fun DrawScope.drawAltTape(
    g: TapeGeometry,
    value: Float,
    unit: LengthUnit,
    known: Boolean,
    digits: (Int) -> String,
    measurer: TextMeasurer,
    style: TextStyle,
    colors: SpeedColors,
    paths: TapePaths,
) {
    val left = size.width - g.altW
    val top = g.tapeTop
    val h = size.height - top
    val cy = g.centerY(size.height)
    val (minor, major, span) = if (unit == LengthUnit.Feet) Triple(20, 100, 600.0) else Triple(10, 50, 200.0)
    val k = h / span
    val radius = CornerRadius(10 * g.dp)
    drawRoundRect(colors.surface1, Offset(left, top), Size(g.altW, h), radius)
    if (known) {
        clipRect(left, top, size.width, size.height) {
            paths.altMajor.rewind()
            paths.altMinor.rewind()
            for (v in GaugeMath.tapeTicks(value.toDouble(), span / 2 + major, minor, floor = Int.MIN_VALUE / 2)) {
                val yy = cy - ((v - value) * k).toFloat()
                val isMajor = v % major == 0
                val tickPath = if (isMajor) paths.altMajor else paths.altMinor
                tickPath.moveTo(left, yy)
                tickPath.lineTo(left + (if (isMajor) 12 else 7) * g.dp, yy)
                if (isMajor) {
                    val layout = measurer.measure(digits(v), style.copy(color = colors.muted))
                    drawText(layout, topLeft = Offset(left + 16 * g.dp, yy - layout.size.height / 2f))
                }
            }
            val stroke = Stroke(1.2f * g.dp)
            if (!paths.altMinor.isEmpty) drawPath(paths.altMinor, MINOR_TICK, style = stroke)
            if (!paths.altMajor.isEmpty) drawPath(paths.altMajor, MAJOR_TICK, style = stroke)
        }
    }
    drawRoundRect(colors.line, Offset(left, top), Size(g.altW, h), radius, style = Stroke(g.dp))
}

private fun DrawScope.drawAltBox(g: TapeGeometry, text: String, measurer: TextMeasurer, style: TextStyle, colors: SpeedColors, path: Path) {
    val left = size.width - g.altW
    val cy = g.centerY(size.height)
    val half = minOf(g.boxH * 0.36f, 18 * g.dp)
    path.rewind()
    path.moveTo(left - 10 * g.dp, cy)
    path.lineTo(left, cy - 7 * g.dp)
    path.lineTo(left, cy - half)
    path.lineTo(size.width - 2 * g.dp, cy - half)
    path.lineTo(size.width - 2 * g.dp, cy + half)
    path.lineTo(left, cy + half)
    path.lineTo(left, cy + 7 * g.dp)
    path.close()
    drawPath(path, colors.background)
    drawPath(path, colors.ink, style = Stroke(1.4f * g.dp))
    val layout = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(size.width - 8 * g.dp - layout.size.width, cy - layout.size.height / 2f))
}

private fun DrawScope.drawMiddle(
    g: TapeGeometry,
    in10Label: String,
    in10: String,
    limitLabel: String,
    limit: String,
    over: String?,
    measurer: TextMeasurer,
    label: TextStyle,
    value: TextStyle,
    colors: SpeedColors,
) {
    val left = g.speedW
    val right = size.width - g.altW
    if (right - left < 48 * g.dp) return
    val cx = (left + right) / 2
    val cy = g.centerY(size.height)
    val quarter = (size.height - g.tapeTop) / 4
    fun pair(k: String, v: String, y: Float, color: Color) {
        val kl = measurer.measure(k, label)
        val vl = measurer.measure(v, value.copy(color = color))
        drawText(kl, topLeft = Offset(cx - kl.size.width / 2f, y - kl.size.height - 2 * g.dp))
        drawText(vl, topLeft = Offset(cx - vl.size.width / 2f, y + 2 * g.dp))
    }
    pair(in10Label, in10, cy - quarter, colors.amber)
    pair(limitLabel, limit, cy + quarter - 24 * g.dp, colors.ink)
    if (over != null) {
        val ol = measurer.measure(over, label.copy(color = colors.red, fontSize = value.fontSize * 0.8f))
        drawText(ol, topLeft = Offset(cx - ol.size.width / 2f, cy + quarter + 22 * g.dp))
    }
}

private fun DrawScope.drawHeadingStrip(
    g: TapeGeometry,
    heading: Float,
    fresh: Boolean,
    compass: List<String>,
    headingText: String,
    digits: (Int) -> String,
    measurer: TextMeasurer,
    style: TextStyle,
    colors: SpeedColors,
    paths: TapePaths,
) {
    val stripH = g.headingH - 30 * g.dp
    val w = size.width
    val cx = w / 2
    val pxPerDeg = w / HEADING_SPAN_DEG
    val radius = CornerRadius(10 * g.dp)
    val alpha = if (fresh) 1f else 0.45f
    drawRoundRect(colors.surface1, Offset.Zero, Size(w, stripH), radius)
    clipRect(0f, 0f, w, stripH) {
        paths.headingMajor.rewind()
        paths.headingMinor.rewind()
        val from = ((heading - HEADING_SPAN_DEG / 2) / 5).toInt() * 5 - 5
        val to = (heading + HEADING_SPAN_DEG / 2).toInt() + 5
        var d = from
        while (d <= to) {
            val x = cx + (d - heading) * pxPerDeg
            val major = d % 15 == 0
            val tickPath = if (major) paths.headingMajor else paths.headingMinor
            tickPath.moveTo(x, stripH - (if (major) 10 else 6) * g.dp)
            tickPath.lineTo(x, stripH)
            if (d % 30 == 0) {
                val n = GaugeMath.wrapDeg(d)
                val cardinal = if (n % 90 == 0) compass.getOrNull(n / 45) else null
                val text = cardinal ?: digits(n)
                val layout = measurer.measure(
                    text,
                    style.copy(
                        color = (if (cardinal != null) colors.amber else colors.muted).copy(alpha = alpha),
                        fontWeight = if (cardinal != null) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                )
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, (stripH - 10 * g.dp) / 2 - layout.size.height / 2f))
            }
            d += 5
        }
        val stroke = Stroke(1.2f * g.dp)
        if (!paths.headingMinor.isEmpty) drawPath(paths.headingMinor, MINOR_TICK.copy(alpha = alpha), style = stroke)
        if (!paths.headingMajor.isEmpty) drawPath(paths.headingMajor, MAJOR_TICK.copy(alpha = alpha), style = stroke)
    }
    drawRoundRect(colors.line, Offset.Zero, Size(w, stripH), radius, style = Stroke(g.dp))
    drawLine(colors.amber, Offset(cx, stripH - 14 * g.dp), Offset(cx, stripH + 2 * g.dp), 2 * g.dp)
    val layout = measurer.measure(headingText, style.copy(color = colors.amber.copy(alpha = alpha), fontWeight = FontWeight.SemiBold))
    val boxW = layout.size.width + 16 * g.dp
    val boxTop = stripH + 4 * g.dp
    val boxH = layout.size.height + 4 * g.dp
    drawRoundRect(colors.background, Offset(cx - boxW / 2, boxTop), Size(boxW, boxH), CornerRadius(3 * g.dp))
    drawRoundRect(colors.amber.copy(alpha = alpha), Offset(cx - boxW / 2, boxTop), Size(boxW, boxH), CornerRadius(3 * g.dp), style = Stroke(1.2f * g.dp))
    drawText(layout, topLeft = Offset(cx - layout.size.width / 2f, boxTop + 2 * g.dp))
}

private const val TAPE_TWEEN_MS = 600

/** The speed tape shows this share of the unit's smallest gauge scale (84 km/h, 56 mph, 42 kn). */
private const val VISIBLE_SPAN = 1.4

/** Degrees of heading visible across the strip. */
private const val HEADING_SPAN_DEG = 110f

private val MAJOR_TICK = Color(0xFFC9D0CC)
private val MINOR_TICK = Color(0xFF5B6460)
private val BARBER_DARK = Color(0xFF2A0F0C)
