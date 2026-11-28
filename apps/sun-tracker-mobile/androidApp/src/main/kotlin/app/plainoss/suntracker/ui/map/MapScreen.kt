package app.plainoss.suntracker.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.LocatingStatus
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.geo.GeoPoint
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
 * Map tab: a MapLibre map with the sun and pole-shadow overlay around the pin, a location
 * bar, recenter and north-up buttons, pin moving (long-press or move mode), and the bottom card.
 */
@Composable
fun MapScreen(
    ui: AppUiState,
    actions: SunUiActions,
    onOpenSearch: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sun = ui.sun
    val context = LocalContext.current
    val backend = remember { MapBackend.preferred(context) }
    val controller: MapController = remember(backend) {
        if (backend == MapBackend.Google) GoogleMapController() else MapLibreController()
    }
    val mapStyle = MapStyles.resolve(ui.mapStyle, backend)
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

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            // Drag the pin itself to move it; the long-press confirm bar stays for precise picks.
            .pinDrag(
                controller = controller,
                pin = { sun.place.point },
                enabled = !moving && pending == null && !resolving && dragPoint == null,
                onDrag = { dragPoint = it },
                onDrop = ::confirmPinMove,
            )
            .testTag("map_screen"),
    ) {
        val onLongPress = { point: GeoPoint ->
            moving = false
            pending = point
        }
        val mapModifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Map. Drag the pin, or long-press a spot, to move it." }
        when (controller) {
            is GoogleMapController -> {
                GoogleMapView(controller, mapStyle, onLongPress, mapModifier)
                // Keeps Google's logo above the bottom card.
                LaunchedEffect(controller.isReady, topPaddingPx, cardHeightPx) {
                    controller.setPadding(topPaddingPx.toInt(), cardHeightPx)
                }
            }
            is MapLibreController -> MapLibreView(
                controller = controller,
                mapStyle = mapStyle,
                attributionBottomPx = cardHeightPx,
                onLongPress = onLongPress,
                modifier = mapModifier,
            )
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
            visible = Rect(0f, topPaddingPx, size.width.toFloat(), (size.height - cardHeightPx).toFloat()),
            modifier = Modifier.fillMaxSize(),
        )

        Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            TopBar(ui, moving, onOpenSearch, onToggleMove = {
                pending = null
                moving = !moving
            })
            Notes(offline = controller.offline, sunDown = sun.shadow == null, onRetry = controller::retryStyle)
        }

        MapButtons(
            bearing = { controller.bearing },
            onNorth = controller::resetNorth,
            onRecenter = ::recenter,
            onMyLocation = onRequestLocationPermission,
            locating = ui.locating == LocatingStatus.Locating,
            styleButton = {
                MapStylePicker(mapStyle, MapStyles.available(backend), actions::setMapStyle)
            },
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
private fun TopBar(ui: AppUiState, moving: Boolean, onOpenSearch: () -> Unit, onToggleMove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LocationChip(
            place = ui.sun.place,
            onClick = onOpenSearch,
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalIconToggleButton(
            checked = moving,
            onCheckedChange = { onToggleMove() },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(AppIcons.Pin, contentDescription = if (moving) "Stop moving the pin" else "Move pin")
        }
    }
}

@Composable
private fun Notes(offline: Boolean, sunDown: Boolean, onRetry: () -> Unit) {
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(offline, enter = fadeIn(), exit = fadeOut()) {
            Pill {
                Text("Map offline — sun overlays still work", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = onRetry) { Text("Retry") }
            }
        }
        AnimatedVisibility(sunDown, enter = fadeIn(), exit = fadeOut()) {
            Pill { Text("Sun is below the horizon", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 8.dp)) }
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
    styleButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
        val rotated by remember { derivedStateOf { bearing().let { abs(it) > 0.5 && abs(it - 360) > 0.5 } } }
        AnimatedVisibility(rotated, enter = fadeIn(), exit = fadeOut()) {
            SmallFloatingActionButton(onClick = onNorth, modifier = Modifier.size(48.dp)) {
                Icon(
                    AppIcons.Compass,
                    contentDescription = "Turn map north up",
                    modifier = Modifier.graphicsLayer { rotationZ = -bearing().toFloat() },
                )
            }
        }
        styleButton()
        SmallFloatingActionButton(onClick = onRecenter, modifier = Modifier.size(48.dp).testTag("map_show_pin")) {
            Icon(AppIcons.FocusPin, contentDescription = "Show pin")
        }
        // Moves the pin to where the phone is; the crosshair is the usual sign for that.
        SmallFloatingActionButton(onClick = onMyLocation, modifier = Modifier.size(48.dp).testTag("map_my_location")) {
            if (locating) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(AppIcons.MyLocation, contentDescription = "Use my location")
            }
        }
    }
}
