package app.plainoss.suntracker.ui.sky

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.LocatingStatus
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.sky.SkyPalette
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus

/** Test tags for the Sky tab's key nodes. */
/** Share of the width the sky scene keeps in landscape; the details panel takes the rest. */
private const val LANDSCAPE_SKY_SHARE = 0.56f

object SkyTags {
    const val TIME = "sky_time"
    const val PHASE = "sky_phase"
    const val DETAILS = "sky_details"
    const val USE_LOCATION = "sky_use_location"
    const val CHARTS = "sky_charts"
    const val DAY_LENGTH = "sky_day_length"
}

/** Text and surface colours for chrome drawn directly on the sky. */
@Immutable
internal data class SkyChrome(val content: Color, val container: Color)

private val NightInk = Color(0xFFF4F5FA)
private val DayInk = Color(0xFF0F1426)

/** How long a tap on the arc takes to glide the sun to the tapped point. */
private const val GLIDE_MILLIS = 650

/** Space above the arc's highest point so the sun's disc and glow never touch the hero text. */
private val ArcTopMargin = 36.dp

/** Smallest arc height kept even when large fonts squeeze the sky. */
private val MinArcHeight = 32.dp

/**
 * The Sky tab: the whole screen is the sky at the selected time. The sun travels its real
 * path for the day, colours follow its altitude, and the bottom panel scrubs time and date.
 */
@Composable
fun SkyScreen(
    ui: AppUiState,
    actions: SunUiActions,
    onOpenSearch: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = ui.sun
    val sun = state.sun
    val skyDay = remember(state.place, state.date) { SkyDay.compute(state.place, state.date) }
    val palette = SkyPalette.forAltitude(sun.altitude)
    val sky = animateSky(palette)
    val ink by animateColorAsState(if (palette.isDark) NightInk else DayInk, tween(400), label = "ink")
    val chrome = SkyChrome(
        content = ink,
        container = if (palette.isDark) Color(0xFF0B0F1E).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.6f),
    )
    val reducedMotion = rememberReducedMotion()
    val glide = rememberTimeGlide(state.epochMillis, actions::scrubTo, reducedMotion)
    var expanded by rememberSaveable { mutableStateOf(false) }
    SkyStatusBarIcons(darkSky = palette.isDark)

    // Past tomorrow only on polar days; searched off the main thread since it can span months.
    val laterEvent by produceState<HorizonEvent?>(null, skyDay) {
        value = if (skyDay.next.horizonEvents().isNotEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) { firstHorizonEventFrom(state.date.plus(DatePeriod(days = 2)), state.place) }
        }
    }
    val nextEvent = nextHorizonEvent(skyDay.horizonEvents + listOfNotNull(laterEvent), state.epochMillis)

    // Layout measurements, in the sky canvas's coordinates, that the scene is drawn against.
    var skyOrigin by remember { mutableStateOf<Rect?>(null) }
    var arcBounds by remember { mutableStateOf<Rect?>(null) }
    var heroBottom by remember { mutableFloatStateOf(0f) }
    var panelHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val layout = skyLayout(skyOrigin, arcBounds, heroBottom, density)
    // Landscape: the details panel sits on the right, the sky scene and arc use the left part.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val skyWidth = if (landscape) arcBounds?.let { it.right - (skyOrigin?.left ?: 0f) } else skyOrigin?.width
    val frame = remember(skyDay, layout, skyWidth) {
        if (layout != null && skyWidth != null) SkyFrame.forTrack(skyDay.track, state.latitude, skyWidth, layout.arcTop, layout.horizon) else null
    }
    val segments = remember(skyDay, frame) { frame?.let { arcSegments(skyDay.track, it) }.orEmpty() }

    Box(modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        SkyCanvas(
            place = state.place,
            sun = sun,
            skyDay = skyDay,
            sky = sky,
            darkSky = palette.isDark,
            layout = layout,
            frame = frame,
            segments = segments,
            description = skyDescription(LocalResources.current, sun.altitude, sun.azimuth, state.phase),
            reducedMotion = reducedMotion,
            onArcTap = glide,
            modifier = Modifier
                .fillMaxSize()
                .onPlaced { skyOrigin = it.boundsInRoot() }
                .semantics { traversalIndex = 1f },
        )
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(if (landscape) LANDSCAPE_SKY_SHARE else 1f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .semantics { isTraversalGroup = true; traversalIndex = 0f },
        ) {
            SkyTopBar(state.place, ui.isFavorite, chrome, onOpenSearch, onToggleFavorite = { actions.toggleFavorite(state.place) })
            val locating = ui.locating == LocatingStatus.Locating
            if (locating) LocatingHint(chrome)
            // The open details sheet covers the hero; fade it so it does not show through.
            val heroAlpha by animateFloatAsState(if (expanded) 0f else 1f, label = "heroAlpha")
            if (!landscape) {
                if (ui.isFallbackPlace) FallbackPlaceCard(state.place, locating, chrome, onRequestLocationPermission, onOpenSearch)
                SkyHero(state, chrome, Modifier.onPlaced { heroBottom = it.boundsInRoot().bottom }.graphicsLayer { alpha = heroAlpha })
            }
            Spacer(Modifier.weight(1f).fillMaxWidth().onPlaced { arcBounds = it.boundsInRoot() })
            if (!landscape) Spacer(Modifier.height(with(density) { panelHeight.toDp() }))
        }
        if (landscape) {
            // Landscape: time and the place prompt sit above the details panel on the right,
            // leaving the left side's full height to the sky and the sun's arc.
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxWidth(1f - LANDSCAPE_SKY_SHARE)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(bottom = with(density) { panelHeight.toDp() })
                    .semantics { isTraversalGroup = true; traversalIndex = 0.5f },
            ) {
                if (ui.isFallbackPlace) {
                    FallbackPlaceCard(state.place, ui.locating == LocatingStatus.Locating, chrome, onRequestLocationPermission, onOpenSearch)
                } else {
                    SkyHero(state, chrome, Modifier.graphicsLayer { alpha = if (expanded) 0f else 1f })
                }
            }
        }
        SkyDetailsPanel(
            state = state,
            skyDay = skyDay,
            nextEvent = nextEvent,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            actions = actions,
            onCollapsedHeightChange = { panelHeight = it },
            modifier = Modifier
                .align(if (landscape) Alignment.BottomEnd else Alignment.BottomCenter)
                .fillMaxWidth(if (landscape) 1f - LANDSCAPE_SKY_SHARE else 1f)
                .then(if (landscape) Modifier.windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)) else Modifier)
                .semantics { traversalIndex = 2f },
        )
    }
}

/**
 * Turns the measured hero and sky-area bounds into drawing positions. The horizon sits a
 * landscape band above the bottom panel so a strip of hills stays visible.
 */
private fun skyLayout(origin: Rect?, arc: Rect?, heroBottom: Float, density: Density): SkyLayout? {
    if (origin == null || arc == null) return null
    with(density) {
        val top = arc.top - origin.top
        val bottom = arc.bottom - origin.top
        val band = ((bottom - top) * 0.22f).coerceIn(40.dp.toPx(), 88.dp.toPx())
        val horizon = bottom - band
        val arcTop = (top + ArcTopMargin.toPx()).coerceAtMost(horizon - MinArcHeight.toPx())
        return SkyLayout(arcTop = arcTop, horizon = horizon, band = band, scrimBottom = heroBottom - origin.top + 24.dp.toPx())
    }
}

/**
 * Returns a callback that glides the selected time to a target along the arc, so the sun
 * visibly travels there. With reduced motion it jumps instead. A new glide cancels the last.
 */
@Composable
private fun rememberTimeGlide(currentMillis: Long, onScrub: (Long) -> Unit, reducedMotion: Boolean): (Long) -> Unit {
    val scope = rememberCoroutineScope()
    val from by rememberUpdatedState(currentMillis)
    val scrub by rememberUpdatedState(onScrub)
    val glide = remember(scope) { TimeGlide(scope) }
    return remember(glide, reducedMotion) { { target -> glide.start(from, target, reducedMotion, scrub) } }
}

private class TimeGlide(private val scope: CoroutineScope) {
    private var job: Job? = null

    fun start(from: Long, target: Long, reducedMotion: Boolean, scrub: (Long) -> Unit) {
        job?.cancel()
        if (reducedMotion) {
            scrub(target)
            return
        }
        job = scope.launch {
            // Animate a 0..1 fraction: epoch millis exceed Float precision.
            Animatable(0f).animateTo(1f, tween(GLIDE_MILLIS, easing = FastOutSlowInEasing)) {
                scrub(from + ((target - from) * value.toDouble()).roundToLong())
            }
        }
    }
}

/** True when the user turned animations off (developer options or accessibility "Remove animations"). */
@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Dark status bar icons on bright day skies, light ones on dark skies. */
@Composable
private fun SkyStatusBarIcons(darkSky: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkSky
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
