package app.plainoss.speedometer.ui.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass
import app.plainoss.speedometer.R
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.data.GaugeStyle
import app.plainoss.speedometer.format.SpeedFormat
import app.plainoss.speedometer.gauge.GaugeModel
import app.plainoss.speedometer.state.LocationGate
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.components.KeepScreenOn
import app.plainoss.speedometer.ui.components.StatTile
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.Gauge
import app.plainoss.speedometer.ui.gauge.LimitBar
import app.plainoss.speedometer.ui.gauge.SPEED_DIGITS_TAG
import app.plainoss.speedometer.ui.gauge.labelRes
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.gauge.usesLimitBar
import app.plainoss.speedometer.ui.onboarding.LocationCardActions
import app.plainoss.speedometer.ui.onboarding.LocationGateLayout
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.theme.TabularNumbers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

const val LIVE_SCREEN_TAG = "live_screen"
const val GAUGE_AREA_TAG = "gauge_area"
const val LIMIT_ROW_TAG = "limit_row"
const val STATUS_LINE_TAG = "status_line"
const val LIVE_TOAST_TAG = "live_toast"

/** Live screen actions that leave the screen or need the activity. */
@Immutable
data class LiveCallbacks(
    /** Null where there is no Float (iOS): the button is left out. */
    val onFloat: (() -> Unit)? = {},
    val onHud: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onRequestLocation: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenLocationSettings: () -> Unit = {},
)

/** Sheets over the live screen. */
enum class LiveSheet { None, Stats, Alert }

/**
 * The speed screen: GPS pill and unit chip, the gauge pager (swipe sideways for styles,
 * long-press for the speed alert, swipe up for stats), the limit bar, and Float / HUD /
 * Trip. Landscape puts the number left and stats right. Until precise location is granted
 * it shows a live preview with the permission card instead.
 */
@Composable
fun LiveScreen(
    ui: SpeedUi,
    actions: SpeedUiActions,
    callbacks: LiveCallbacks,
    modifier: Modifier = Modifier,
    hudAvailable: Boolean = true,
) {
    val colors = SpeedTheme.colors
    val widthClass = rememberWindowWidthClass()
    var sheet by rememberSaveable { mutableStateOf(LiveSheet.None) }
    var toast by remember { mutableStateOf<String?>(null) }
    val speedOnlyHint = stringResource(R.string.speed_only_hint)
    val tripStarted = stringResource(R.string.trip_started)
    val gated = ui.location in GATED
    KeepScreenOn(ui.app.keepScreenOn)

    BoxWithConstraints(modifier.fillMaxSize().background(colors.background).testTag(LIVE_SCREEN_TAG)) {
        val landscape = maxWidth > maxHeight || widthClass != WindowWidthClass.Compact && maxWidth >= maxHeight
        if (gated) {
            LocationGateLayout(
                gate = ui.location,
                unit = ui.speed.settings.unit,
                landscape = landscape,
                actions = LocationCardActions(callbacks.onRequestLocation, callbacks.onOpenAppSettings),
                modifier = Modifier.safeDrawingPadding(),
            )
        } else {
            // With location switched off nothing is being acquired: no rings, just the dash.
            val model = GaugeModel.from(ui.speed).let { if (ui.location == LocationGate.Off) it.copy(acquiring = false) else it }
            val gauge = GaugeHandlers(
                onStyle = actions::setGaugeStyle,
                onLongPress = { sheet = LiveSheet.Alert },
                onSwipeUp = { sheet = LiveSheet.Stats },
                onTap = { if (ui.app.speedOnly) sheet = LiveSheet.Stats },
            )
            val onTrip = {
                if (ui.speed.trip.status == TripStatus.Idle) toast = tripStarted
                actions.toggleTrip()
            }
            val content = LiveContent(
                ui, model, gauge, actions, callbacks, hudAvailable,
                onAlert = { sheet = LiveSheet.Alert },
                onStats = { sheet = LiveSheet.Stats },
                onTrip = onTrip,
            )
            if (landscape) LandscapeLive(content) else PortraitLive(content)
            OverLimitEdge(active = model.over && !model.dimmed)
            SpeedAnnouncer(ui.speed, Modifier.align(Alignment.TopStart))
        }
        LiveToast(toast, onDone = { toast = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp))
    }

    when (sheet) {
        LiveSheet.Stats -> StatsSheet(
            state = ui.speed,
            speedOnly = ui.app.speedOnly,
            onResetMax = actions::resetMax,
            onRestoreMax = actions::restoreMax,
            onSpeedOnly = { on ->
                actions.setSpeedOnly(on)
                if (on) {
                    sheet = LiveSheet.None
                    toast = speedOnlyHint
                }
            },
            onHistory = {
                sheet = LiveSheet.None
                callbacks.onHistory()
            },
            onSettings = {
                sheet = LiveSheet.None
                callbacks.onSettings()
            },
            onDismiss = { sheet = LiveSheet.None },
        )
        LiveSheet.Alert -> AlertSheet(
            settings = ui.speed.settings,
            actions = AlertSheetActions(actions::setLimitInUnit, actions::stepLimit, actions::setAlertVibrate, actions::setAlertChime),
            onDismiss = { sheet = LiveSheet.None },
        )
        LiveSheet.None -> Unit
    }
}

private val GATED = setOf(LocationGate.Ask, LocationGate.Denied, LocationGate.Approximate)

private class GaugeHandlers(
    val onStyle: (GaugeStyle) -> Unit,
    val onLongPress: () -> Unit,
    val onSwipeUp: () -> Unit,
    val onTap: () -> Unit,
)

/** Everything both orientations place. */
private class LiveContent(
    val ui: SpeedUi,
    val model: GaugeModel,
    val gauge: GaugeHandlers,
    val actions: SpeedUiActions,
    val callbacks: LiveCallbacks,
    val hudAvailable: Boolean,
    val onAlert: () -> Unit,
    val onStats: () -> Unit,
    val onTrip: () -> Unit,
)

@Composable
private fun PortraitLive(c: LiveContent) {
    val speedOnly = c.ui.app.speedOnly
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (!speedOnly) LiveTopBar(c.ui.speed, c.ui.location, c.actions::cycleUnit)
        GaugeArea(c, Modifier.weight(1f).fillMaxWidth())
        if (!speedOnly) {
            StatusLine(c.ui, c.callbacks.onOpenLocationSettings)
            PageDots(c.ui.app.gaugeStyle, c.gauge.onStyle)
            if (c.ui.app.gaugeStyle.usesLimitBar()) LimitRow(c.model, c.onAlert, Modifier.padding(horizontal = 28.dp))
            LiveActionRow(
                state = c.ui.speed,
                floatShowing = c.ui.floatShowing,
                hudAvailable = c.hudAvailable,
                onFloat = c.callbacks.onFloat,
                onHud = c.callbacks.onHud,
                onTrip = c.onTrip,
                onResumeTrip = c.actions::resumeTrip,
                onEndTrip = c.actions::endTrip,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
            StatsHandle(c.onStats)
        } else {
            SpeedOnlyControlsBar(
                onStats = c.onStats,
                onShowControls = { c.actions.setSpeedOnly(false) },
            )
        }
    }
}

@Composable
private fun LandscapeLive(c: LiveContent) {
    val speedOnly = c.ui.app.speedOnly
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (!speedOnly) LiveTopBar(c.ui.speed, c.ui.location, c.actions::cycleUnit)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1.25f).fillMaxSize()) {
                GaugeArea(c, Modifier.weight(1f).fillMaxWidth())
                if (!speedOnly) {
                    PageDots(c.ui.app.gaugeStyle, c.gauge.onStyle)
                    if (c.ui.app.gaugeStyle.usesLimitBar()) {
                        LimitRow(c.model, c.onAlert, Modifier.padding(start = 28.dp, end = 20.dp, bottom = 4.dp))
                    }
                }
            }
            if (!speedOnly) {
                Column(
                    Modifier.weight(1f).fillMaxSize().padding(start = 4.dp, end = 18.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    StatusLine(c.ui, c.callbacks.onOpenLocationSettings)
                    // Measured after the buttons, so on short screens the stats give way, not Float.
                    SideStats(c.ui.speed, Modifier.weight(1f, fill = false))
                    LiveActionRow(
                        state = c.ui.speed,
                        floatShowing = c.ui.floatShowing,
                        hudAvailable = c.hudAvailable,
                        onFloat = c.callbacks.onFloat,
                        onHud = c.callbacks.onHud,
                        onTrip = c.onTrip,
                        onResumeTrip = c.actions::resumeTrip,
                        onEndTrip = c.actions::endTrip,
                        minHeight = 52.dp,
                        singleRow = true,
                    )
                    StatsHandle(c.onStats)
                }
            }
        }
        if (speedOnly) {
            SpeedOnlyControlsBar(
                onStats = c.onStats,
                onShowControls = { c.actions.setSpeedOnly(false) },
            )
        }
    }
}

@Composable
private fun SpeedOnlyControlsBar(onStats: () -> Unit, onShowControls: () -> Unit) {
    val colors = SpeedTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface1.copy(alpha = 0.85f))
                .clickable(onClick = onStats)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.stats_handle), style = LabelStyle.copy(fontSize = 13.sp), color = colors.ink)
        }
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface1.copy(alpha = 0.85f))
                .clickable(onClick = onShowControls)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.speed_only_exit), style = LabelStyle.copy(fontSize = 13.sp), color = colors.amber)
        }
    }
}

/**
 * The gauge pager plus its gestures: horizontal swipes change the style (handled by the
 * pager), long-press opens the alert, an upward swipe opens the stats.
 */
@Composable
private fun GaugeArea(c: LiveContent, modifier: Modifier) {
    val styles = GaugeStyle.entries
    val style = c.ui.app.gaugeStyle
    val pager = rememberPagerState(initialPage = style.ordinal) { styles.size }
    val onStyle by rememberUpdatedState(c.gauge.onStyle)
    val handlers by rememberUpdatedState(c.gauge)
    val swipeUpPx = with(LocalDensity.current) { 48.dp.toPx() }

    val reduced = rememberReducedMotion()
    LaunchedEffect(style, reduced) {
        if (pager.currentPage != style.ordinal && !pager.isScrollInProgress) {
            if (reduced) pager.scrollToPage(style.ordinal) else pager.animateScrollToPage(style.ordinal)
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page -> onStyle(styles[page]) }
    }

    val description = stringResource(R.string.gauge_description)
    val setAlert = stringResource(R.string.gauge_set_alert)
    val showStats = stringResource(R.string.gauge_show_stats)
    Box(
        modifier
            .testTag(GAUGE_AREA_TAG)
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { handlers.onLongPress() },
                    onTap = { handlers.onTap() },
                )
            }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -swipeUpPx) handlers.onSwipeUp() },
                ) { _, dy -> total += dy }
            }
            .semantics {
                contentDescription = description
                onLongClick(setAlert) {
                    handlers.onLongPress()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(setAlert) {
                        handlers.onLongPress()
                        true
                    },
                    CustomAccessibilityAction(showStats) {
                        handlers.onSwipeUp()
                        true
                    },
                )
            },
    ) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { styles[it].name }) { page ->
            Gauge(
                style = styles[page],
                model = c.model,
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                digitsTag = if (page == pager.currentPage) SPEED_DIGITS_TAG else null,
            )
        }
    }
}

/** One dot per gauge style; the current one is a wider amber bar. */
@Composable
private fun PageDots(current: GaugeStyle, onSelect: (GaugeStyle) -> Unit) {
    val colors = SpeedTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        GaugeStyle.entries.forEach { style ->
            val selected = style == current
            val label = stringResource(R.string.gauge_dot_description, stringResource(style.labelRes()))
            Box(
                Modifier
                    .size(48.dp)
                    .clickable { onSelect(style) }
                    .semantics {
                        contentDescription = label
                        role = Role.Tab
                        this.selected = selected
                    }
                    .drawBehind {
                        val h = 6.dp.toPx()
                        val w = if (selected) 18.dp.toPx() else h
                        drawRoundRect(
                            if (selected) colors.amber else colors.dim,
                            Offset((size.width - w) / 2, (size.height - h) / 2),
                            Size(w, h),
                            CornerRadius(h / 2),
                        )
                    },
            )
        }
    }
}

/** "GPS signal lost", "Finding satellites…" or the button to turn location on. */
@Composable
private fun StatusLine(ui: SpeedUi, onOpenLocationSettings: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val state = ui.speed
    Box(Modifier.fillMaxWidth().heightIn(min = 24.dp).testTag(STATUS_LINE_TAG), contentAlignment = Alignment.Center) {
        when {
            ui.location == LocationGate.Off -> TextButton(onClick = onOpenLocationSettings) {
                Text(stringResource(R.string.gps_turn_on), color = colors.amber, fontSize = 14.sp)
            }
            state.lastFix == null -> {
                val used = state.satsUsed
                val visible = state.satsVisible
                val text = if (used != null && visible != null && visible > 0) {
                    stringResource(R.string.gps_finding_sats, format.int(used), format.int(visible))
                } else {
                    stringResource(R.string.gps_finding)
                }
                Text(text, style = TabularNumbers.copy(fontSize = 13.sp), color = colors.muted)
            }
            state.dimmed -> Text(stringResource(R.string.gps_signal_lost), color = colors.amber, fontSize = 13.sp)
        }
    }
}

/** The limit bar as one 48 dp button that opens the alert sheet. */
@Composable
private fun LimitRow(model: GaugeModel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val format = rememberSpeedFormat()
    val description = model.limit?.let { stringResource(R.string.limit_bar_description, format.speed(it, model.unit)) }
        ?: stringResource(R.string.limit_bar_off_description)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(LIMIT_ROW_TAG)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        LimitBar(model, Modifier.fillMaxWidth())
    }
}

/**
 * Landscape: Max, Avg, Distance and Moving next to the number, as a 2 × 2 grid when there
 * is room, one compact row on short screens, or nothing when even that does not fit.
 */
@Composable
private fun SideStats(state: SpeedState, modifier: Modifier = Modifier) {
    val format = rememberSpeedFormat()
    val unit = state.settings.unit
    val stats = state.tripStats
    val speedSymbol = format.speedSymbol(unit)
    val fontScale = LocalDensity.current.fontScale
    val max = stringResource(R.string.stats_max)
    val maxValue = format.int(unit.display(stats.maxMps))
    val avg = stringResource(R.string.stats_avg)
    val avgValue = stats.avgMps?.let { format.int(unit.display(it)) } ?: SpeedFormat.BLANK
    val distance = stringResource(R.string.stats_distance)
    val distanceValue = format.distanceNumber(stats.distanceM, unit.distanceUnit)
    val distanceSymbol = format.distanceSymbol(unit.distanceUnit)
    val moving = stringResource(R.string.stats_moving)
    val movingValue = format.duration(stats.movingMs)
    BoxWithConstraints(modifier) {
        // A tile is its padding (16 dp) plus label and value lines, which grow with the font scale.
        val tile = 16.dp + (15.dp + 30.dp) * fontScale
        val compactTile = 16.dp + (15.dp + 24.dp) * fontScale
        when {
            maxHeight >= tile * 2 + 8.dp -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(max, maxValue, Modifier.weight(1f), unit = speedSymbol)
                    StatTile(avg, avgValue, Modifier.weight(1f), unit = speedSymbol)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(distance, distanceValue, Modifier.weight(1f), unit = distanceSymbol)
                    StatTile(moving, movingValue, Modifier.weight(1f))
                }
            }
            maxHeight >= compactTile -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatTile(max, maxValue, Modifier.weight(1f), compact = true)
                StatTile(avg, avgValue, Modifier.weight(1f), compact = true)
                StatTile(distance, distanceValue, Modifier.weight(1f), unit = distanceSymbol, compact = true)
                StatTile(moving, movingValue, Modifier.weight(1.2f), compact = true)
            }
        }
    }
}

/** A short message near the bottom that fades out after a moment. */
@Composable
private fun LiveToast(text: String?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(text) {
        if (text != null) {
            delay(TOAST_MS)
            done()
        }
    }
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = text != null,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else fadeIn(),
        exit = if (reduced) ExitTransition.None else fadeOut(),
    ) {
        Text(
            text = text.orEmpty(),
            modifier = Modifier
                .testTag(LIVE_TOAST_TAG)
                .background(colors.surface3, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp)
                // Announced by screen readers like a system toast.
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.ink,
            fontSize = 14.sp,
        )
    }
}

private const val TOAST_MS = 2_500L
