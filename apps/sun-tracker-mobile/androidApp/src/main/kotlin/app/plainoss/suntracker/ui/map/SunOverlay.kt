package app.plainoss.suntracker.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.i18n.summary
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private fun PointF.toOffset() = Offset(x, y)
private fun Offset.toPointF() = PointF(x, y)
private fun Rect.toBoundsF() = BoundsF(left, top, right, bottom)
private fun MapGeometry.polar(center: Offset, radius: Float, azimuth: Double, bearing: Double = 0.0): Offset =
    polar(center.toPointF(), radius, azimuth, bearing).toOffset()
private fun MapGeometry.clip(a: Offset, b: Offset, rect: Rect): Pair<Offset, Offset>? =
    clip(a.toPointF(), b.toPointF(), rect.toBoundsF())?.let { it.first.toOffset() to it.second.toOffset() }
private fun MapGeometry.ringRadius(center: Offset, visible: Rect, minPx: Float, maxPx: Float): Float =
    ringRadius(center.toPointF(), visible.toBoundsF(), minPx, maxPx)
private fun MapGeometry.spacedIndices(points: List<Offset>, minDistance: Float): List<Int> =
    spacedIndices(points.map { it.toPointF() }, minDistance)

/** Colours of the overlay, chosen per base map so labels read on it in either app theme. */
@Immutable
private data class OverlayColors(
    val ink: Color,
    val halo: Color,
    val shadow: Color,
    val pin: Color,
    val offlineGround: Color,
) {
    val sunrise = Color(0xFFF08A3C)
    val sunset = Color(0xFFE0607E)
    val sun = PhaseColors.Sun
}

@Composable
private fun overlayColors(style: MapStyle): OverlayColors {
    val offlineGround = MaterialTheme.colorScheme.surfaceContainer
    return when (style) {
        // Light vector maps: dark ink on a white halo.
        MapStyle.Streets -> OverlayColors(
            ink = Color(0xFF151A2B),
            halo = Color.White,
            shadow = Color(0xFF3B4BA8),
            pin = Color(0xFFB45F00),
            offlineGround = offlineGround,
        )
        MapStyle.Dark -> OverlayColors(
            ink = Color(0xFFEEF0F8),
            halo = Color(0xFF0B0F1E),
            shadow = Color(0xFFB6BEFF),
            pin = Color(0xFFFFB547),
            offlineGround = offlineGround,
        )
        // Photos vary in brightness: white text with a strong dark halo, light shadow line.
        MapStyle.Satellite -> OverlayColors(
            ink = Color.White,
            halo = Color(0xE6000000),
            shadow = Color(0xFFD6DCFF),
            pin = Color(0xFFFFB547),
            offlineGround = offlineGround,
        )
    }
}

/**
 * Sun geometry drawn above the map around the pin: a compass ring carrying the day path,
 * sunrise/sunset/sun/shadow rays, and the pole shadow with its hourly sweep at true scale.
 * Everything is recomputed in the draw phase on camera changes; [day] holds the costly math.
 *
 * @param followCamera draws the pin at the camera's focal point (move-pin mode).
 * @param pending a long-pressed point awaiting confirmation.
 * @param visible the part of the screen not covered by bars and cards, used to size the ring.
 */
@Composable
fun SunOverlay(
    controller: MapController,
    sun: SunState,
    day: DayOverlay,
    /** The style actually shown, after [MapStyles.resolve]. */
    mapStyle: MapStyle,
    followCamera: Boolean,
    pending: GeoPoint?,
    /** While the pin is being dragged, where it is; the whole overlay follows it. */
    dragPoint: GeoPoint?,
    /** Shows the grip below the pin that starts a drag. */
    showHandle: Boolean,
    visible: Rect,
    modifier: Modifier = Modifier,
) {
    val colors = overlayColors(mapStyle)
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val summary = DayOverlay.summary(sun, day)
    // N, E, S and W in the device language, from the shared compass abbreviations.
    val cardinals = listOf(0.0, 90.0, 180.0, 270.0).map { Format.compass(it) to it }
    Canvas(modifier.semantics { contentDescription = summary }) {
        if (controller.offline) drawRect(colors.offlineGround)
        val pinPoint = dragPoint ?: if (followCamera) controller.cameraTarget() ?: return@Canvas else sun.place.point
        val center = controller.toScreen(pinPoint) ?: return@Canvas
        val bearing = controller.bearing
        val ring = MapGeometry.ringRadius(center, visible, 72.dp.toPx(), 150.dp.toPx())
        val labels = LabelStyles(colors, measurer)

        compassRing(center, ring, bearing, cardinals, colors, labels)
        dayPath(center, ring, bearing, day, colors)
        rays(center, ring, bearing, sun, day, colors, labels)
        poleShadow(controller, pinPoint, center, sun, day, colors, labels)
        if (showHandle) pinHandle(center, colors)
        pin(center, colors)
        pending?.let { controller.toScreen(it) }?.let { pendingPin(it, colors) }
    }
}

private class LabelStyles(colors: OverlayColors, val measurer: TextMeasurer) {
    private val halo = Shadow(colors.halo, blurRadius = 8f)
    val cardinal = TextStyle(color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, shadow = halo)
    val north = cardinal.copy(color = colors.sunset)
    val time = TextStyle(color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", shadow = halo)
    val hour = TextStyle(color = colors.shadow, fontSize = 10.sp, fontFeatureSettings = "tnum", shadow = halo)
}

private fun DrawScope.label(text: String, at: Offset, style: TextStyle, labels: LabelStyles) {
    val layout = labels.measurer.measure(text, style)
    drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
}

private fun DrawScope.compassRing(
    center: Offset,
    ring: Float,
    bearing: Double,
    cardinals: List<Pair<String, Double>>,
    colors: OverlayColors,
    labels: LabelStyles,
) {
    drawCircle(colors.halo.copy(alpha = 0.35f), ring, center, style = Stroke(3.dp.toPx()))
    drawCircle(colors.ink.copy(alpha = 0.35f), ring, center, style = Stroke(1.dp.toPx()))
    for (deg in 0 until 360 step 15) {
        val major = deg % 90 == 0
        val length = if (major) 9.dp.toPx() else 4.dp.toPx()
        drawLine(
            colors.ink.copy(alpha = if (major) 0.7f else 0.35f),
            MapGeometry.polar(center, ring - length, deg.toDouble(), bearing),
            MapGeometry.polar(center, ring, deg.toDouble(), bearing),
            strokeWidth = (if (major) 1.5.dp else 1.dp).toPx(),
            cap = StrokeCap.Round,
        )
    }
    cardinals.forEach { (name, az) ->
        label(name, MapGeometry.polar(center, ring - 20.dp.toPx(), az, bearing), if (az == 0.0) labels.north else labels.cardinal, labels)
    }
}

/** The day path on the ring: thicker and more opaque the higher the sun, coloured by phase. */
private fun DrawScope.dayPath(center: Offset, ring: Float, bearing: Double, day: DayOverlay, colors: OverlayColors) {
    val range = (day.maxAltitude - day.minAltitude).takeIf { it > 0.1 } ?: 1.0
    day.path.forEach { run ->
        run.zipWithNext().forEach { (a, b) ->
            val f = (((a.altitude + b.altitude) / 2 - day.minAltitude) / range).toFloat().coerceIn(0f, 1f)
            val width = (2.dp + 6.dp * f).toPx()
            val from = MapGeometry.polar(center, ring, a.azimuth, bearing)
            val to = MapGeometry.polar(center, ring, b.azimuth, bearing)
            drawLine(Color.Black.copy(alpha = 0.18f), from, to, width + 2.dp.toPx(), StrokeCap.Round)
            drawLine(PhaseColors.of(a.phase).copy(alpha = 0.45f + 0.55f * f), from, to, width, StrokeCap.Round)
        }
    }
}

private fun DrawScope.rays(
    center: Offset,
    ring: Float,
    bearing: Double,
    sun: SunState,
    day: DayOverlay,
    colors: OverlayColors,
    labels: LabelStyles,
) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
    listOfNotNull(day.sunrise?.let { Triple(it, colors.sunrise, "↑") }, day.sunset?.let { Triple(it, colors.sunset, "↓") })
        .forEach { (event, color, arrow) ->
            drawLine(color, center, MapGeometry.polar(center, ring, event.azimuth, bearing), 2.dp.toPx(), StrokeCap.Round, dash)
            label("$arrow ${event.time}", MapGeometry.polar(center, ring + 22.dp.toPx(), event.azimuth, bearing), labels.time.copy(color = color), labels)
        }

    val position = sun.sun
    val sunDot = MapGeometry.polar(center, ring, position.azimuth, bearing)
    if (position.isUp) {
        drawLine(colors.sun, center, sunDot, 2.5.dp.toPx(), StrokeCap.Round)
        sun.shadow?.let { shadow ->
            drawLine(colors.shadow.copy(alpha = 0.6f), center, MapGeometry.polar(center, ring, shadow.azimuth, bearing), 1.5.dp.toPx(), StrokeCap.Round, dash)
        }
        drawCircle(colors.halo, 10.dp.toPx(), sunDot)
        drawCircle(colors.sun, 8.dp.toPx(), sunDot)
    } else {
        drawCircle(colors.sun.copy(alpha = 0.7f), 6.dp.toPx(), sunDot, style = Stroke(2.dp.toPx()))
    }
}

/** The shadow at true map scale, its hourly fan, and the trace of its tip through the day. */
private fun DrawScope.poleShadow(
    controller: MapController,
    pinPoint: GeoPoint,
    center: Offset,
    sun: SunState,
    day: DayOverlay,
    colors: OverlayColors,
    labels: LabelStyles,
) {
    val bounds = Rect(Offset.Zero, size)
    val tips = day.sweep.mapNotNull { s -> controller.toScreen(pinPoint.destination(s.azimuth, s.length)) }
    if (tips.size == day.sweep.size && tips.isNotEmpty()) {
        tips.forEach { tip ->
            MapGeometry.clip(center, tip, bounds)?.let { (a, b) -> drawLine(colors.shadow.copy(alpha = 0.18f), a, b, 1.5.dp.toPx()) }
        }
        val trace = Path().apply {
            moveTo(tips.first().x, tips.first().y)
            tips.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(trace, colors.shadow.copy(alpha = 0.65f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        MapGeometry.spacedIndices(tips, 22.dp.toPx()).forEach { i ->
            val tip = tips[i]
            if (bounds.contains(tip)) {
                drawCircle(colors.shadow, 2.5.dp.toPx(), tip)
                val away = hypot(tip.x - center.x, tip.y - center.y).coerceAtLeast(1f)
                val out = Offset((tip.x - center.x) / away, (tip.y - center.y) / away) * 12.dp.toPx()
                label(day.sweep[i].hourLabel, tip + out, labels.hour, labels)
            }
        }
    }

    val shadow = sun.shadow ?: return
    val tip = controller.toScreen(pinPoint.destination(shadow.azimuth, shadow.length)) ?: return
    val (start, end) = MapGeometry.clip(center, tip, bounds.deflate(16.dp.toPx())) ?: return
    drawLine(colors.halo.copy(alpha = 0.7f), start, end, 8.dp.toPx(), StrokeCap.Round)
    drawLine(colors.shadow, start, end, 5.dp.toPx(), StrokeCap.Round)
    if (end != tip) {
        // Longer than the screen: an arrowhead at the edge and the full length.
        arrowHead(end, atan2(tip.y - center.y, tip.x - center.x), colors.shadow)
        val inward = (center - end).let { it / it.getDistance().coerceAtLeast(1f) } * 28.dp.toPx()
        label(Format.length(shadow.length, sun.unit), end + inward, labels.time.copy(color = colors.shadow), labels)
    } else {
        drawCircle(colors.shadow, 4.dp.toPx(), tip)
    }
}

private fun DrawScope.arrowHead(at: Offset, angle: Float, color: Color) {
    val length = 12.dp.toPx()
    val spread = 0.5f
    val path = Path().apply {
        moveTo(at.x, at.y)
        lineTo(at.x - length * cos(angle - spread), at.y - length * sin(angle - spread))
        lineTo(at.x - length * cos(angle + spread), at.y - length * sin(angle + spread))
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.pin(center: Offset, colors: OverlayColors) {
    drawCircle(Color.Black.copy(alpha = 0.25f), 10.dp.toPx(), center + Offset(0f, 1.dp.toPx()))
    drawCircle(Color.White, 9.dp.toPx(), center)
    drawCircle(colors.pin, 6.dp.toPx(), center)
}

/** A grip below the pin, joined to it, so a finger dragging it never hides the pin. */
private fun DrawScope.pinHandle(center: Offset, colors: OverlayColors) {
    val grip = center + Offset(0f, PinHandleOffset.toPx())
    val r = 14.dp.toPx()
    drawLine(colors.halo, center, grip, 4.dp.toPx(), StrokeCap.Round)
    drawLine(colors.pin, center, grip, 2.dp.toPx(), StrokeCap.Round)
    drawCircle(Color.Black.copy(alpha = 0.25f), r + 1.dp.toPx(), grip + Offset(0f, 1.dp.toPx()))
    drawCircle(Color.White, r, grip)
    drawCircle(colors.pin, r, grip, style = Stroke(2.dp.toPx()))
    // Four-way arrows: "drag me".
    val a = 6.dp.toPx()
    val h = 2.5.dp.toPx()
    listOf(Offset(0f, -1f), Offset(0f, 1f), Offset(-1f, 0f), Offset(1f, 0f)).forEach { d ->
        val tip = grip + d * a
        val base = grip + d * (a - h)
        val side = Offset(-d.y, d.x) * h
        drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(base.x + side.x, base.y + side.y); lineTo(base.x - side.x, base.y - side.y); close() }, colors.pin)
    }
}

private fun DrawScope.pendingPin(at: Offset, colors: OverlayColors) {
    drawCircle(colors.halo.copy(alpha = 0.6f), 14.dp.toPx(), at)
    drawCircle(colors.pin, 14.dp.toPx(), at, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
    drawCircle(colors.pin, 3.dp.toPx(), at)
}
