package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPosition
import app.plainoss.suntracker.sky.SkyColors
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlin.math.PI
import kotlin.math.max

/** Short enough to feel responsive while scrubbing, long enough to smooth a jump to another hour. */
private const val COLOR_FADE_MILLIS = 450

/** One full twinkle cycle; slow, so the sky stays calm. */
private const val TWINKLE_MILLIS = 9_000

/** Below this apparent altitude the disc is fully behind the hills; only its twilight glow shows. */
private const val DISC_HIDDEN_ALTITUDE = -1.5

/** Twilight glow on the horizon fades out as the sun sinks to astronomical twilight. */
private const val GLOW_FADE_ALTITUDE = -18.0

private val SunCore = Color(0xFFFFF6DA)
private val SunLow = Color(0xFFFF8A3D)

/** Pixel positions from the screen layout that the sky scene is drawn against. */
internal data class SkyLayout(
    /** Top margin of the arc, where the day's highest altitude is drawn. */
    val arcTop: Float,
    /** The 0° altitude line. */
    val horizon: Float,
    /** Depth of the visible landscape below the horizon, above the bottom controls. */
    val band: Float,
    /** Bottom edge of the hero text; a soft scrim keeps the text readable down to here. */
    val scrimBottom: Float,
)

/** The sky's colours, animated so scrubbing glides between them instead of stepping. */
@Stable
internal class AnimatedSky(zenith: State<Color>, horizon: State<Color>, glow: State<Color>, starAlpha: State<Float>) {
    val zenith by zenith
    val horizon by horizon
    val glow by glow
    val starAlpha by starAlpha
}

@Composable
internal fun animateSky(colors: SkyColors, reducedMotion: Boolean = false): AnimatedSky {
    val duration = if (reducedMotion) 0 else COLOR_FADE_MILLIS
    val spec = tween<Color>(duration)
    return AnimatedSky(
        zenith = animateColorAsState(Color(colors.zenith), spec, label = "zenith"),
        horizon = animateColorAsState(Color(colors.horizon), spec, label = "horizon"),
        glow = animateColorAsState(Color(colors.glow), spec, label = "glow"),
        starAlpha = animateFloatAsState(colors.starAlpha.toFloat(), tween(duration), label = "stars"),
    )
}

/** Sunrise or sunset point on the horizon, labelled with its local time. */
private data class HorizonLabel(val azimuth: Double, val text: String)

/**
 * The full-bleed sky: gradient, stars, the sun's glow, the day's arc with the sun on it and a
 * layered landscape. Tapping near the arc reports the nearest time on it through [onArcTap].
 */
@Composable
internal fun SkyCanvas(
    place: Place,
    sun: SunPosition,
    skyDay: SkyDay,
    sky: AnimatedSky,
    darkSky: Boolean,
    layout: SkyLayout?,
    frame: SkyFrame?,
    segments: List<ArcSegment>,
    description: String,
    reducedMotion: Boolean,
    onArcTap: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val labels = remember(skyDay) {
        skyDay.today.horizonEvents().map { e ->
            HorizonLabel(SolarCalculator.position(e.epochMillis, place.point.latitude, place.point.longitude).azimuth, SunCalendar.formatTime(e.epochMillis, place.zoneId))
        }
    }
    val twinkle: State<Float>? = if (!reducedMotion && sky.starAlpha > 0f) {
        rememberInfiniteTransition(label = "twinkle").animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(TWINKLE_MILLIS, easing = LinearEasing)),
            label = "twinkle",
        )
    } else {
        null
    }
    val currentSegments by rememberUpdatedState(segments)
    val currentLayout by rememberUpdatedState(layout)
    val currentOnArcTap by rememberUpdatedState(onArcTap)
    val sunrise = skyDay.today.sunrise
    val noon = skyDay.today.solarNoonMillis
    val sunset = skyDay.today.sunset
    val showSunrise = stringResource(R.string.sky_action_show_sunrise)
    val showNoon = stringResource(R.string.sky_action_show_solar_noon)
    val showSunset = stringResource(R.string.sky_action_show_sunset)
    // Compass letters in the device language, from the shared format labels.
    val cardinals = Format.labels.let { listOf(0.0 to it.north, 90.0 to it.east, 180.0 to it.south, 270.0 to it.west) }

    Canvas(
        modifier
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val l = currentLayout ?: return@detectTapGestures
                    nearestArcTime(currentSegments, tap.x, tap.y, maxDistance = 40.dp.toPx(), visibleBottom = l.horizon + l.band)
                        ?.let(currentOnArcTap)
                }
            }
            .semantics {
                contentDescription = description
                customActions = listOfNotNull(
                    sunrise?.let { CustomAccessibilityAction(showSunrise) { onArcTap(it); true } },
                    CustomAccessibilityAction(showNoon) { onArcTap(noon); true },
                    sunset?.let { CustomAccessibilityAction(showSunset) { onArcTap(it); true } },
                )
            },
    ) {
        val horizon = layout?.horizon ?: (size.height * 0.6f)
        drawRect(Brush.verticalGradient(0f to sky.zenith, 1f to sky.horizon, startY = 0f, endY = horizon))
        drawStars(horizon, sky.starAlpha, twinkle?.value)
        if (layout == null || frame == null) return@Canvas

        val sunX = frame.x(sun.azimuth)
        val sunY = frame.y(sun.altitude)
        drawSunGlow(sunX, sunY, sun.altitude, frame, sky.glow)
        drawScrim(layout.scrimBottom, darkSky)

        val arcStroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        segments.filter { it.aboveHorizon }.forEach { drawPath(it.toPath(), Color.White.copy(alpha = 0.7f), style = arcStroke) }
        if (sun.altitude > DISC_HIDDEN_ALTITUDE && frame.isInField(sun.azimuth)) drawSunDisc(Offset(sunX, sunY), sun.altitude)

        with(Landscape) { drawLandscape(horizon, layout.band, sky.horizon, nightness = ((sky.starAlpha - 0.2f) / 0.6f).coerceIn(0f, 1f)) }

        val dashed = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx())))
        // Below the horizon the path stays inside the landscape band, never under the controls.
        clipRect(bottom = horizon + layout.band) {
            segments.filterNot { it.aboveHorizon }.forEach { drawPath(it.toPath(), Color.White.copy(alpha = 0.28f), style = dashed) }
        }
        if (sun.altitude <= DISC_HIDDEN_ALTITUDE && frame.isInField(sun.azimuth) && sunY < horizon + layout.band) {
            drawCircle(Color.White.copy(alpha = 0.55f), 6.dp.toPx(), Offset(sunX, sunY), style = Stroke(1.5.dp.toPx()))
        }

        labels.forEach { drawHorizonLabel(measurer, it.text, frame.x(it.azimuth), horizon, frame.isInField(it.azimuth)) }
        // Compass letters just above the horizon: the view faces the sun (south in the northern
        // hemisphere, north in the southern), so east swaps sides between hemispheres.
        cardinals.forEach { (azimuth, letter) ->
            if (frame.isInField(azimuth)) drawCardinal(measurer, letter, frame.x(azimuth), horizon)
        }
        if (!frame.isInField(sun.azimuth)) drawEdgeMarker(sunX < size.width / 2, sunY.coerceIn(layout.arcTop, horizon))
    }
}

private fun ArcSegment.toPath() = Path().apply {
    moveTo(points.first().x, points.first().y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
}

/** A wide soft glow around the sun; below the horizon it becomes a fading twilight glow on the skyline. */
private fun DrawScope.drawSunGlow(x: Float, y: Float, altitude: Double, frame: SkyFrame, glow: Color) {
    val strength = if (altitude >= 0) 1f else (1 - altitude / GLOW_FADE_ALTITUDE).toFloat().coerceIn(0f, 1f)
    if (strength <= 0f) return
    val center = Offset(x.coerceIn(0f, size.width), if (altitude >= 0) y else frame.horizon)
    val radius = max(size.width, size.height) * 0.55f
    drawCircle(Brush.radialGradient(0f to glow.copy(alpha = 0.55f * strength), 1f to Color.Transparent, center = center, radius = radius), radius, center)
    val inner = 72.dp.toPx()
    drawCircle(Brush.radialGradient(0f to glow.copy(alpha = 0.7f * strength), 1f to Color.Transparent, center = center, radius = inner), inner, center)
}

/** Darkens (night) or brightens (day) the top of the sky a little so the hero text keeps its contrast. */
private fun DrawScope.drawScrim(bottom: Float, darkSky: Boolean) {
    val tone = if (darkSky) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.32f)
    drawRect(Brush.verticalGradient(0f to tone, 0.7f to tone.copy(alpha = tone.alpha * 0.5f), 1f to Color.Transparent, endY = bottom))
}

/** The sun disc, warming to orange near the horizon, with a bright core. */
private fun DrawScope.drawSunDisc(center: Offset, altitude: Double) {
    val warmth = (altitude / 12.0).toFloat().coerceIn(0f, 1f)
    val radius = 13.dp.toPx()
    drawCircle(lerp(SunLow, PhaseColors.Sun, warmth), radius, center)
    drawCircle(SunCore.copy(alpha = 0.85f), radius * 0.55f, center)
    drawCircle(Color.White.copy(alpha = 0.6f), radius, center, style = Stroke(1.5.dp.toPx()))
}

private val LabelStyle = TextStyle(
    color = Color.White,
    fontSize = 12.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
    shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), blurRadius = 3f),
)

private val CardinalStyle = TextStyle(color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)

private fun DrawScope.drawCardinal(measurer: TextMeasurer, letter: String, x: Float, horizon: Float) {
    val layout = measurer.measure(letter, CardinalStyle)
    val left = (x - layout.size.width / 2f).coerceIn(4.dp.toPx(), size.width - layout.size.width - 4.dp.toPx())
    drawText(layout, topLeft = Offset(left, horizon - layout.size.height - 8.dp.toPx()))
}

/** A tick on the horizon and the event time just below it, on the hills where it stays legible. */
private fun DrawScope.drawHorizonLabel(measurer: TextMeasurer, text: String, x: Float, horizon: Float, visible: Boolean) {
    if (!visible) return
    drawLine(Color.White.copy(alpha = 0.7f), Offset(x, horizon - 5.dp.toPx()), Offset(x, horizon + 3.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
    val layout = measurer.measure(text, LabelStyle)
    val left = (x - layout.size.width / 2f).coerceIn(4.dp.toPx(), size.width - layout.size.width - 4.dp.toPx())
    drawText(layout, topLeft = Offset(left, horizon + 6.dp.toPx()))
}

/** Points to the sun when it is outside the drawn field, e.g. behind the viewer at a midnight sun. */
private fun DrawScope.drawEdgeMarker(left: Boolean, y: Float) {
    val inset = 14.dp.toPx()
    val x = if (left) inset else size.width - inset
    val dir = if (left) -1f else 1f
    val arrow = 7.dp.toPx()
    drawCircle(PhaseColors.Sun, 6.dp.toPx(), Offset(x - dir * arrow, y))
    val path = Path().apply {
        moveTo(x + dir * arrow * 0.6f, y)
        lineTo(x - dir * arrow * 0.1f, y - arrow * 0.6f)
        lineTo(x - dir * arrow * 0.1f, y + arrow * 0.6f)
        close()
    }
    drawPath(path, Color.White.copy(alpha = 0.85f))
}
