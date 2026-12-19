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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.text.TextLayoutResult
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
internal fun animateSky(colors: SkyColors): AnimatedSky {
    val spec = tween<Color>(COLOR_FADE_MILLIS)
    return AnimatedSky(
        zenith = animateColorAsState(Color(colors.zenith), spec, label = "zenith"),
        horizon = animateColorAsState(Color(colors.horizon), spec, label = "horizon"),
        glow = animateColorAsState(Color(colors.glow), spec, label = "glow"),
        starAlpha = animateFloatAsState(colors.starAlpha.toFloat(), tween(COLOR_FADE_MILLIS), label = "stars"),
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
    val cardinals = remember(Format.labels) {
        Format.labels.let { listOf(0.0 to it.north, 90.0 to it.east, 180.0 to it.south, 270.0 to it.west) }
    }
    val cardinalLayouts = remember(cardinals, measurer) {
        cardinals.map { (az, letter) -> az to measurer.measure(letter, CardinalStyle) }
    }
    val horizonLayouts = remember(labels, measurer) {
        labels.map { it.azimuth to measurer.measure(it.text, LabelStyle) }
    }
    val abovePaths = remember(segments) { segments.filter { it.aboveHorizon }.map { it.toPath() } }
    val belowPaths = remember(segments) { segments.filterNot { it.aboveHorizon }.map { it.toPath() } }
    val landscapeCache = remember { arrayOfNulls<Landscape.Cached>(1) }
    val edgePath = remember { Path() }

    Box(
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
        // Sky gradient background.
        Canvas(Modifier.fillMaxSize()) {
            val horizon = layout?.horizon ?: (size.height * 0.6f)
            drawRect(Brush.verticalGradient(0f to sky.zenith, 1f to sky.horizon, startY = 0f, endY = horizon))
        }
        // Isolated star twinkle layer so twinkling never redraws the sky, arc, landscape or labels.
        StarLayer(layout?.horizon, sky.starAlpha, twinkle, Modifier.fillMaxSize())
        // Foreground sky: glow, scrim, sun arc, disc, hills, horizon labels, cardinals, edge marker.
        Canvas(Modifier.fillMaxSize()) {
            val l = layout ?: return@Canvas
            val f = frame ?: return@Canvas
            val horizon = l.horizon

            val sunX = f.x(sun.azimuth)
            val sunY = f.y(sun.altitude)
            drawSunGlow(sunX, sunY, sun.altitude, f, sky.glow)
            drawScrim(l.scrimBottom, darkSky)

            val arcStroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            abovePaths.forEach { drawPath(it, Color.White.copy(alpha = 0.7f), style = arcStroke) }
            if (sun.altitude > DISC_HIDDEN_ALTITUDE && f.isInField(sun.azimuth)) drawSunDisc(Offset(sunX, sunY), sun.altitude)

            val cached = landscapeCache[0]?.takeIf {
                it.width == size.width && it.height == size.height && it.horizon == horizon && it.band == l.band && it.density == density
            } ?: Landscape.build(size.width, size.height, horizon, l.band, density).also { landscapeCache[0] = it }
            with(Landscape) { drawCached(cached, sky.horizon, nightness = ((sky.starAlpha - 0.2f) / 0.6f).coerceIn(0f, 1f)) }

            val dashed = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx())))
            // Below the horizon the path stays inside the landscape band, never under the controls.
            clipRect(bottom = horizon + l.band) {
                belowPaths.forEach { drawPath(it, Color.White.copy(alpha = 0.28f), style = dashed) }
            }
            if (sun.altitude <= DISC_HIDDEN_ALTITUDE && f.isInField(sun.azimuth) && sunY < horizon + l.band) {
                drawCircle(Color.White.copy(alpha = 0.55f), 6.dp.toPx(), Offset(sunX, sunY), style = Stroke(1.5.dp.toPx()))
            }

            horizonLayouts.forEach { (az, textLayout) -> drawHorizonLabel(textLayout, f.x(az), horizon, f.isInField(az)) }
            // Compass letters just above the horizon: the view faces the sun (south in the northern
            // hemisphere, north in the southern), so east swaps sides between hemispheres.
            cardinalLayouts.forEach { (azimuth, textLayout) ->
                if (f.isInField(azimuth)) drawCardinal(textLayout, f.x(azimuth), horizon)
            }
            if (!f.isInField(sun.azimuth)) drawEdgeMarker(edgePath, sunX < size.width / 2, sunY.coerceIn(l.arcTop, horizon))
        }
    }
}

@Composable
private fun StarLayer(horizonOverride: Float?, starAlpha: Float, twinkle: State<Float>?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val horizon = horizonOverride ?: (size.height * 0.6f)
        drawStars(horizon, starAlpha, twinkle?.value)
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

private fun DrawScope.drawCardinal(layout: TextLayoutResult, x: Float, horizon: Float) {
    val left = (x - layout.size.width / 2f).coerceIn(4.dp.toPx(), size.width - layout.size.width - 4.dp.toPx())
    drawText(layout, topLeft = Offset(left, horizon - layout.size.height - 8.dp.toPx()))
}

/** A tick on the horizon and the event time just below it, on the hills where it stays legible. */
private fun DrawScope.drawHorizonLabel(layout: TextLayoutResult, x: Float, horizon: Float, visible: Boolean) {
    if (!visible) return
    drawLine(Color.White.copy(alpha = 0.7f), Offset(x, horizon - 5.dp.toPx()), Offset(x, horizon + 3.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
    val left = (x - layout.size.width / 2f).coerceIn(4.dp.toPx(), size.width - layout.size.width - 4.dp.toPx())
    drawText(layout, topLeft = Offset(left, horizon + 6.dp.toPx()))
}

/** Points to the sun when it is outside the drawn field, e.g. behind the viewer at a midnight sun. */
private fun DrawScope.drawEdgeMarker(path: Path, left: Boolean, y: Float) {
    val inset = 14.dp.toPx()
    val x = if (left) inset else size.width - inset
    val dir = if (left) -1f else 1f
    val arrow = 7.dp.toPx()
    drawCircle(PhaseColors.Sun, 6.dp.toPx(), Offset(x - dir * arrow, y))
    path.reset()
    path.moveTo(x + dir * arrow * 0.6f, y)
    path.lineTo(x - dir * arrow * 0.1f, y - arrow * 0.6f)
    path.lineTo(x - dir * arrow * 0.1f, y + arrow * 0.6f)
    path.close()
    drawPath(path, Color.White.copy(alpha = 0.85f))
}
