package app.plainoss.suntracker.ui.ar

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunEvent
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.SkyProjection
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Everything the overlay draws apart from the live pose. It changes with the selected time or
 * place, never per frame.
 *
 * @property nowSun the real-time sun, when it differs from the selected one.
 * @property paintedSky when set, a drawn sky replaces the camera image.
 */
@Immutable
data class OverlayModel(
    val path: SunPath,
    val sun: Direction,
    val sunLabel: String,
    val nowSun: Direction?,
    val pole: PoleScene?,
    val paintedSky: PaintedSky?,
)

private val SunColor = PhaseColors.Sun
private val HorizonEventColor = PhaseColors.ofEvent(SunEvent.Sunrise)
private val LabelShadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f)
private val LabelStyle = TextStyle(color = Color.White, fontSize = 12.sp, shadow = LabelShadow, fontFeatureSettings = "tnum")
private val EventStyle = LabelStyle.copy(color = HorizonEventColor, fontWeight = FontWeight.SemiBold)
private val SunLabelStyle = LabelStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold)

/** Text measured once per day's path so frames only place it. */
private class OverlayLabels(private val measurer: TextMeasurer, path: SunPath, resources: Resources) {
    private fun measure(text: String, style: TextStyle = LabelStyle) = measurer.measure(text, style)

    val compass: Map<Int, TextLayoutResult> = (0 until 360 step 15).associateWith { az ->
        if (az % 45 == 0) {
            measure(Format.compass(az.toDouble()), LabelStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold))
        } else {
            measure("$az°", LabelStyle.copy(color = Color.White.copy(alpha = 0.8f)))
        }
    }
    val hours = path.hours.map { measure(it.label) }
    val sunrise = path.sunrise?.let { measure(resources.getString(R.string.ar_path_sunrise, it.label), EventStyle) }
    val sunset = path.sunset?.let { measure(resources.getString(R.string.ar_path_sunset, it.label), EventStyle) }
    val now = measure(resources.getString(R.string.ar_now), LabelStyle.copy(color = Color.White.copy(alpha = 0.8f)))
    val turns = Turn.entries.associateWith { measure(resources.getString(it.label), LabelStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)) }
}

/**
 * The AR overlay: horizon and compass tape, the day's sun path with hour ticks and
 * sunrise/sunset, the sun itself, an optional pole with its shadow, and an edge arrow when
 * the sun is out of view. [poses] and [pulse] are read only while drawing.
 *
 * @param verticalFov field of view in degrees for a canvas of the given width and height.
 * @param pulse 0..1 animation of the Find sun highlight.
 */
@Composable
fun ArOverlay(
    model: OverlayModel,
    poses: PoseSource,
    verticalFov: (width: Float, height: Float) -> Double,
    pulse: () -> Float,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val resources = LocalResources.current
    val labels = remember(model.path, measurer, resources) { OverlayLabels(measurer, model.path, resources) }
    val sunLabel = remember(model.sunLabel, measurer) { measurer.measure(model.sunLabel, SunLabelStyle) }
    val above = remember { Path() }
    val below = remember { Path() }

    Canvas(modifier) {
        val pose = poses.pose
        val fov = verticalFov(size.width, size.height)
        val horizon = pose?.let { Horizon.line(it, Horizon.focalPx(size.height.toDouble(), fov)) }
        model.paintedSky?.let { drawPaintedSky(it, pose, horizon) }
        if (pose == null) return@Canvas
        val frame = Frame(SkyProjection(size.width.toDouble(), size.height.toDouble(), fov), pose, this)
        val sun = frame.at(model.sun)
        if (model.paintedSky != null && sun != null && model.sun.altitude > -6) drawSkyGlow(model.paintedSky, sun)

        horizon?.let { drawHorizon(it, frame, labels) }
        drawSunPath(model.path, frame, labels, above, below)
        model.pole?.let { drawPole(it, frame) }
        model.nowSun?.let { now -> frame.at(now)?.let { drawNowRing(it, labels.now) } }
        val p = pulse()
        if (sun != null && sun.x in 0f..size.width && sun.y in 0f..size.height) {
            drawSun(sun, sunLabel, p)
        } else {
            drawEdgeArrow(frame.projection.directionAngle(pose, model.sun.azimuth, model.sun.altitude), labels, p)
        }
    }
}

/** One frame's projection. [at] is null for points behind the camera or far off screen. */
private class Frame(val projection: SkyProjection, val pose: CameraPose, scope: DrawScope) {
    private val limit = 4f * maxOf(scope.size.width, scope.size.height)

    fun at(azimuth: Double, altitude: Double): Offset? {
        val p = projection.project(pose, azimuth, altitude)
        if (!p.inFront) return null
        val x = p.x.toFloat()
        val y = p.y.toFloat()
        return if (abs(x) < limit && abs(y) < limit) Offset(x, y) else null
    }

    fun at(d: Direction): Offset? = at(d.azimuth, d.altitude)
}

private fun DrawScope.screenPoint(h: HorizonLine) = Offset(center.x + h.pointU.toFloat(), center.y + h.pointV.toFloat())

private fun DrawScope.drawHorizon(h: HorizonLine, frame: Frame, labels: OverlayLabels) {
    val p = screenPoint(h)
    val along = Offset(-h.skyV.toFloat(), h.skyU.toFloat())
    val sky = Offset(h.skyU.toFloat(), h.skyV.toFloat())
    val reach = size.width + size.height
    drawLine(Color.White.copy(alpha = 0.6f), p - along * reach, p + along * reach, strokeWidth = 1.5.dp.toPx())

    for (az in 0 until 360 step 5) {
        val point = frame.at(az.toDouble(), 0.0) ?: continue
        if (point.x !in -48f..size.width + 48f || point.y !in -48f..size.height + 48f) continue
        val length = when {
            az % 45 == 0 -> 14.dp.toPx()
            az % 15 == 0 -> 9.dp.toPx()
            else -> 5.dp.toPx()
        }
        drawLine(Color.White.copy(alpha = 0.85f), point, point + sky * length, strokeWidth = 1.5.dp.toPx())
        labels.compass[az]?.let { text ->
            val anchor = point - sky * (6.dp.toPx() + text.size.height / 2f)
            drawText(text, topLeft = anchor - Offset(text.size.width / 2f, text.size.height / 2f))
        }
    }
}

private fun DrawScope.drawSunPath(path: SunPath, frame: Frame, labels: OverlayLabels, above: Path, below: Path) {
    above.rewind()
    below.rewind()
    var lastAbove = -2
    var lastBelow = -2
    var previous = frame.at(path.azimuths[0], path.altitudes[0])
    for (i in 1 until path.size) {
        val current = frame.at(path.azimuths[i], path.altitudes[i])
        val a = previous
        if (a != null && current != null) {
            val isAbove = path.altitudes[i - 1] + path.altitudes[i] >= 0
            val target = if (isAbove) above else below
            val last = if (isAbove) lastAbove else lastBelow
            if (last != i - 1) target.moveTo(a.x, a.y)
            target.lineTo(current.x, current.y)
            if (isAbove) lastAbove = i else lastBelow = i
        }
        previous = current
    }
    drawPath(above, SunColor.copy(alpha = 0.25f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
    drawPath(above, SunColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx()))
    drawPath(below, Color.White.copy(alpha = 0.5f), style = Stroke(2.dp.toPx(), pathEffect = dash))

    path.hours.forEachIndexed { i, mark ->
        val p = frame.at(mark.direction) ?: return@forEachIndexed
        val up = mark.direction.altitude >= 0
        drawCircle(if (up) Color.White else Color.White.copy(alpha = 0.5f), 3.dp.toPx(), p)
        if (mark.direction.altitude > -12) {
            drawText(labels.hours[i], topLeft = p + Offset(6.dp.toPx(), -labels.hours[i].size.height - 2.dp.toPx()), alpha = if (up) 1f else 0.6f)
        }
    }
    listOfNotNull(path.sunrise?.to(labels.sunrise), path.sunset?.to(labels.sunset)).forEach { (mark, text) ->
        val p = frame.at(mark.direction) ?: return@forEach
        drawCircle(HorizonEventColor, 6.dp.toPx(), p)
        drawCircle(Color.White, 6.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
        if (text != null) drawText(text, topLeft = p + Offset(-text.size.width / 2f, 10.dp.toPx()))
    }
}

private fun DrawScope.drawPole(pole: PoleScene, frame: Frame) {
    val base = frame.at(pole.base) ?: return
    pole.shadowTip?.let(frame::at)?.let { tip ->
        drawLine(Color.Black.copy(alpha = 0.5f), base, tip, strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
    }
    frame.at(pole.top)?.let { top ->
        drawLine(Color.Black.copy(alpha = 0.4f), base, top, strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Color.White, base, top, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
    }
    drawCircle(Color.White, 4.dp.toPx(), base)
}

private fun DrawScope.drawNowRing(at: Offset, label: TextLayoutResult) {
    drawCircle(Color.White.copy(alpha = 0.75f), 12.dp.toPx(), at, style = Stroke(2.dp.toPx()))
    drawText(label, topLeft = at + Offset(-label.size.width / 2f, -12.dp.toPx() - label.size.height - 2.dp.toPx()))
}

private fun DrawScope.drawSun(at: Offset, label: TextLayoutResult, pulse: Float) {
    val glow = 48.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(SunColor.copy(alpha = 0.6f), Color.Transparent), at, glow), glow, at)
    val radius = 13.dp.toPx()
    if (pulse > 0f) {
        drawCircle(SunColor.copy(alpha = 1f - pulse), radius + pulse * 44.dp.toPx(), at, style = Stroke(3.dp.toPx()))
    }
    drawCircle(SunColor, radius, at)
    drawCircle(Color.White, radius, at, style = Stroke(2.dp.toPx()))
    drawText(label, topLeft = at + Offset(-label.size.width / 2f, radius + 8.dp.toPx()))
}

private fun DrawScope.drawEdgeArrow(angle: Double, labels: OverlayLabels, pulse: Float) {
    val margin = 40.dp.toPx()
    val arrow = SunGuidance.edgeArrow(size.width.toDouble(), size.height.toDouble(), margin.toDouble(), angle)
    val tip = Offset(arrow.x.toFloat(), arrow.y.toFloat())
    val grow = 1f + 0.4f * sin(pulse * PI).toFloat()
    val head = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x - 14.dp.toPx(), tip.y + 24.dp.toPx())
        lineTo(tip.x, tip.y + 17.dp.toPx())
        lineTo(tip.x + 14.dp.toPx(), tip.y + 24.dp.toPx())
        close()
    }
    rotate(arrow.angleDegrees.toFloat(), pivot = tip) {
        scale(grow, pivot = tip) {
            drawPath(head, Color.Black.copy(alpha = 0.45f), style = Stroke(5.dp.toPx()))
            drawPath(head, SunColor)
        }
    }
    val text = labels.turns.getValue(arrow.turn)
    val inward = (center - tip).let { it / it.getDistance().coerceAtLeast(1f) }
    val anchor = tip + inward * (44.dp.toPx() + text.size.width / 2f * abs(inward.x))
    drawText(text, topLeft = anchor - Offset(text.size.width / 2f, text.size.height / 2f))
}
