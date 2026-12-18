package app.plainoss.suntracker.ui.map

import androidx.activity.compose.BackHandler
import app.plainoss.suntracker.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.state.SunUiState
import app.plainoss.suntracker.state.LocatingStatus
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.components.LocationChip
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Height of the top bar below the status bar, used to keep the pin clear of it. */
private val TopBarHeight = 64.dp

/** The shadow spans about this much of the screen after recentring. */
private const val FIT_SHADOW_DP = 110.0

/**
 * Map tab: a Google map with the sun and pole-shadow overlay around the pin, a location
 * bar, recenter and north-up buttons, pin moving (long-press or move mode), and the bottom card.
 * Without Google Play services the base map is replaced by a note; the sun data still shows.
 */
@Composable
fun MapScreen(
    ui: SunUiState,
    actions: SunUiActions,
    onOpenSearch: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sun = ui.sun
    val map = LocalSunPlatform.current.map
    val mapsAvailable = map != null
    val controller = map?.rememberController() ?: NoMapController
    val mapStyle = MapStyles.resolve(ui.mapStyle)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val topPaddingPx = with(density) { (WindowInsets.statusBars.getTop(this).toDp() + TopBarHeight).toPx() }

    var size by remember { mutableStateOf(IntSize.Zero) }
    var cardHeightPx by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<GeoPoint?>(null) }
    var resolving by remember { mutableStateOf(false) }
    // Where the dragged pin is; applied on release without a confirmation bar.
    var dragPoint by remember { mutableStateOf<GeoPoint?>(null) }

    val day = remember(sun.place.key, sun.date, sun.poleHeightMeters) { DayOverlay.of(sun) }

    fun recenter() {
        val zoom = MapGeometry.zoomForLength(DayOverlay.fitLength(sun), FIT_SHADOW_DP, sun.latitude)
        controller.focus(sun.place.point, zoom, topPaddingPx, cardHeightPx.toFloat())
    }

    fun cancelPinMove() {
        pending = null
        moving = false
        dragPoint = null
    }

    fun confirmPinMove(point: GeoPoint) {
        resolving = true
        scope.launch {
            try {
                actions.selectPlace(actions.placeAt(point), PlaceSource.Map)
                cancelPinMove()
            } finally {
                resolving = false
                // On failure the pin returns to the current place instead of hanging mid-drag.
                dragPoint = null
            }
        }
    }

    LaunchedEffect(controller.isReady, sun.place.key) { recenter() }
    BackHandler(enabled = moving || pending != null) { cancelPinMove() }
    val reducedMotion = rememberReducedMotion()
    val visibleRect = Rect(0f, topPaddingPx, size.width.toFloat(), (size.height - cardHeightPx).toFloat())

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .testTag("map_screen"),
    ) {
        // Attach pinDrag strictly to the map + overlay container so HUD siblings never get intercepted.
        Box(
            Modifier
                .fillMaxSize()
                .pinDrag(
                    controller = controller,
                    pin = { sun.place.point },
                    enabled = !moving && pending == null && !resolving && dragPoint == null,
                    visibleBounds = { visibleRect },
                    onDrag = { dragPoint = it },
                    onDrop = ::confirmPinMove,
                ),
        ) {
            val onLongPress = { point: GeoPoint ->
                moving = false
                pending = point
            }
            val mapDescription = stringResource(R.string.map_description)
            val mapModifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = mapDescription }
            if (map != null) {
                map.MapView(controller, mapStyle, onLongPress, mapModifier)
                // Keeps Google's logo above the bottom card.
                LaunchedEffect(controller.isReady, topPaddingPx, cardHeightPx) {
                    controller.setPadding(topPaddingPx.toInt(), cardHeightPx)
                }
            } else {
                MapUnavailable(Modifier.fillMaxSize().padding(bottom = with(density) { cardHeightPx.toDp() }))
            }
            SunOverlay(
                controller = controller,
                sun = sun,
                day = day,
                mapStyle = mapStyle,
                followCamera = moving,
                pending = pending,
                dragPoint = dragPoint,
                showHandle = !moving && pending == null,
                visible = visibleRect,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            TopBar(
                ui = ui,
                moving = moving,
                canMovePin = mapsAvailable,
                onOpenSearch = onOpenSearch,
                onToggleMove = {
                    pending = null
                    moving = !moving
                },
                styleButton = {
                    if (mapsAvailable) {
                        MapStylePicker(mapStyle, MapStyles.available, actions::setMapStyle)
                    }
                },
            )
            Notes(offline = controller.offline, sunDown = sun.shadow == null, reducedMotion = reducedMotion, onRetry = controller::retryStyle)
        }

        MapButtons(
            bearing = { controller.bearing },
            onNorth = controller::resetNorth,
            onRecenter = ::recenter,
            onMyLocation = onRequestLocationPermission,
            locating = ui.locating == LocatingStatus.Locating,
            showMapButtons = mapsAvailable,
            reducedMotion = reducedMotion,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = with(density) { cardHeightPx.toDp() } + 16.dp),
        )

        val bottomModifier = Modifier
            .align(Alignment.BottomCenter)
            .onSizeChanged { cardHeightPx = it.height }
        // Read lazily so camera frames only recompose the bar, not the whole screen.
        val target = { pending ?: if (moving) controller.cameraTarget() else null }
        if (moving || pending != null) {
            PinConfirmBar(
                point = target,
                moving = moving,
                resolving = resolving,
                onConfirm = { target()?.let(::confirmPinMove) },
                onCancel = ::cancelPinMove,
                modifier = bottomModifier,
            )
        } else {
            MapBottomCard(sun, actions, expanded, onToggle = { expanded = !expanded }, modifier = bottomModifier)
        }
    }
}

@Composable
private fun TopBar(
    ui: SunUiState,
    moving: Boolean,
    canMovePin: Boolean,
    onOpenSearch: () -> Unit,
    onToggleMove: () -> Unit,
    styleButton: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LocationChip(
            place = ui.sun.place,
            onClick = onOpenSearch,
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        )
        // Moving the pin and changing map style need a live map; without one, search remains.
        if (!canMovePin) return@Row
        FilledTonalIconToggleButton(
            checked = moving,
            onCheckedChange = { onToggleMove() },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(AppIcons.Pin, contentDescription = stringResource(if (moving) R.string.map_stop_moving_pin else R.string.map_move_pin))
        }
        styleButton()
    }
}

@Composable
private fun Notes(offline: Boolean, sunDown: Boolean, reducedMotion: Boolean, onRetry: () -> Unit) {
    val enter = if (reducedMotion) EnterTransition.None else fadeIn()
    val exit = if (reducedMotion) ExitTransition.None else fadeOut()
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(offline, enter = enter, exit = exit) {
            Pill {
                Text(stringResource(R.string.map_offline), style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.map_retry)) }
            }
        }
        AnimatedVisibility(sunDown, enter = enter, exit = exit) {
            Pill { Text(stringResource(R.string.map_sun_below_horizon), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 8.dp)) }
        }
    }
}

@Composable
private fun Pill(content: @Composable () -> Unit) {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f), CircleShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun MapButtons(
    bearing: () -> Double,
    onNorth: () -> Unit,
    onRecenter: () -> Unit,
    onMyLocation: () -> Unit,
    locating: Boolean,
    showMapButtons: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val enter = if (reducedMotion) EnterTransition.None else fadeIn()
    val exit = if (reducedMotion) ExitTransition.None else fadeOut()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
        val rotated by remember { derivedStateOf { bearing().let { abs(it) > 0.5 && abs(it - 360) > 0.5 } } }
        AnimatedVisibility(rotated, enter = enter, exit = exit) {
            SmallFloatingActionButton(onClick = onNorth, modifier = Modifier.size(48.dp)) {
                Icon(
                    AppIcons.Compass,
                    contentDescription = stringResource(R.string.map_north_up),
                    modifier = Modifier.graphicsLayer { rotationZ = -bearing().toFloat() },
                )
            }
        }
        if (showMapButtons) {
            SmallFloatingActionButton(onClick = onRecenter, modifier = Modifier.size(48.dp).testTag("map_show_pin")) {
                Icon(AppIcons.FocusPin, contentDescription = stringResource(R.string.map_show_pin))
            }
        }
        // Moves the pin to where the phone is; the crosshair is the usual sign for that.
        SmallFloatingActionButton(onClick = onMyLocation, modifier = Modifier.size(48.dp).testTag("map_my_location")) {
            if (locating) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(AppIcons.MyLocation, contentDescription = stringResource(R.string.map_use_my_location))
            }
        }
    }
}

/** Shown in place of the map on phones without Google Play services. */
@Composable
private fun MapUnavailable(modifier: Modifier = Modifier) {
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceContainer).testTag("map_unavailable"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(AppIcons.Map, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.map_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
