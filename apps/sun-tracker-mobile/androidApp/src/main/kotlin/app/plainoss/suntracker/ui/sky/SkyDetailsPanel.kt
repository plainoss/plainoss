package app.plainoss.suntracker.ui.sky

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.components.DateBar
import app.plainoss.suntracker.ui.components.TimeRibbon
import app.plainoss.suntracker.ui.components.minuteOfDay
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.TabularNumbers

/** Same ink as the app's dark theme, translucent so the landscape glows through. */
private val PanelInk = Color(0xFF0B0F1E)
private const val PANEL_ALPHA = 0.78f

/** Nearly opaque once open, so the charts read cleanly over the sky. */
private const val PANEL_ALPHA_EXPANDED = 0.96f
private val PanelContent = Color(0xFFF1F3FA)

/** Drag distance that toggles the details, about a third of a finger's comfortable swipe. */
private val ToggleDragDistance = 24.dp

/**
 * Bottom controls over a translucent ink surface: an expandable details sheet, the time
 * ribbon and the date bar. [onCollapsedHeightChange] reports the panel height without the
 * expanded details, so the sky can keep its horizon still while the sheet opens over it.
 */
@Composable
internal fun SkyDetailsPanel(
    state: SunState,
    skyDay: SkyDay,
    nextEvent: HorizonEvent?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    actions: SunUiActions,
    onCollapsedHeightChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var total by remember { mutableIntStateOf(0) }
    var extra by remember { mutableIntStateOf(0) }
    // The open year strip, like the details, overlays the landscape instead of squeezing the sky.
    var strip by remember { mutableIntStateOf(0) }
    val covering = expanded || strip > 0
    val panelAlpha by animateFloatAsState(if (covering) PANEL_ALPHA_EXPANDED else PANEL_ALPHA, label = "panelAlpha")
    // The expanded details, with the day and year charts, cover at most half the window so the
    // location bar and part of the sky stay in view; the rest scrolls.
    val maxDetailsHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.5f).toDp() }

    Surface(
        modifier.onSizeChanged {
            total = it.height
            onCollapsedHeightChange(total - extra - strip)
        },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = PanelInk.copy(alpha = panelAlpha),
        contentColor = PanelContent,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp)) {
            DetailsPeek(state, skyDay, nextEvent, expanded, onExpandedChange)
            ExpandableDetails(
                expanded,
                Modifier.onSizeChanged {
                    extra = it.height
                    onCollapsedHeightChange(total - extra - strip)
                },
            ) {
                Column(Modifier.heightIn(max = maxDetailsHeight).verticalScroll(rememberScrollState())) {
                    DetailsExpanded(state, skyDay)
                    SkyCharts(state, actions, Modifier.padding(horizontal = 4.dp).padding(top = 4.dp, bottom = 12.dp))
                }
            }
            TimeRibbon(state, actions::scrubTo, Modifier.padding(top = 4.dp), contentColor = PanelContent)
            DateBar(
                date = state.date,
                showNow = !state.followNow,
                onSelectDate = actions::selectDate,
                onNow = actions::backToNow,
                contentColor = PanelContent,
                place = state.place,
                selectedMinute = minuteOfDay(state),
                onYearStripHeightChange = {
                    // Details and the year strip together would not fit; the strip wins.
                    if (it > 0 && strip == 0 && expanded) onExpandedChange(false)
                    strip = it
                    onCollapsedHeightChange(total - extra - strip)
                },
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

/**
 * Wraps the expanded details in a plain box so its measured height drops to zero once the
 * exit animation has finished; that is what keeps the collapsed-height report exact.
 */
@Composable
private fun ExpandableDetails(expanded: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { content() }
    }
}

/** Handle, sunrise/sunset and the next-event countdown; tap or drag it to show more. */
@Composable
private fun DetailsPeek(
    state: SunState,
    skyDay: SkyDay,
    nextEvent: HorizonEvent?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    var drag by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { ToggleDragDistance.toPx() }
    // The chevron points up while collapsed (the sheet opens upwards) and down once open.
    val chevron by animateFloatAsState(if (expanded) 0f else 180f, label = "chevron")
    val today = skyDay.today
    val zone = state.zoneId
    val resources = LocalResources.current
    val clickLabel = stringResource(if (expanded) R.string.sky_details_hide else R.string.sky_details_show)
    val panelState = stringResource(if (expanded) R.string.sky_details_expanded else R.string.sky_details_collapsed)

    Column(
        Modifier
            .fillMaxWidth()
            .testTag(SkyTags.DETAILS)
            .draggable(
                rememberDraggableState { drag += it },
                Orientation.Vertical,
                onDragStopped = {
                    if (drag < -threshold) onExpandedChange(true) else if (drag > threshold) onExpandedChange(false)
                    drag = 0f
                },
            )
            .clickable(role = Role.Button, onClickLabel = clickLabel) {
                onExpandedChange(!expanded)
            }
            .semantics { stateDescription = panelState }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).background(PanelContent.copy(alpha = 0.35f), RoundedCornerShape(2.dp)))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val polar = polarMessage(resources, today)
                if (polar != null) {
                    Text(polar, style = MaterialTheme.typography.titleSmall)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val none = stringResource(R.string.sky_peek_none)
                        PeekTime(stringResource(R.string.event_sunrise), today.sunrise?.let { SunCalendar.formatTime(it, zone) } ?: none)
                        PeekTime(stringResource(R.string.event_sunset), today.sunset?.let { SunCalendar.formatTime(it, zone) } ?: none)
                        PeekTime(stringResource(R.string.sky_peek_day), dayLengthText(resources, today), Modifier.testTag(SkyTags.DAY_LENGTH))
                    }
                }
                nextEvent?.let {
                    Text(
                        stringResource(R.string.sky_next_event, countdownText(resources, it, state.epochMillis, zone)),
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                        color = PanelContent.copy(alpha = 0.75f),
                    )
                }
            }
            Icon(AppIcons.ChevronDown, contentDescription = null, modifier = Modifier.rotate(chevron))
        }
    }
}

@Composable
private fun PeekTime(label: String, time: String, modifier: Modifier = Modifier) {
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = PanelContent.copy(alpha = 0.7f))
        Spacer(Modifier.width(6.dp))
        Text(time, style = MaterialTheme.typography.titleMedium.merge(TabularNumbers))
    }
}

/** Day length and its change, solar noon, and the golden and blue hour windows. */
@Composable
private fun DetailsExpanded(state: SunState, skyDay: SkyDay, modifier: Modifier = Modifier) {
    val today = skyDay.today
    val zone = state.zoneId
    val resources = LocalResources.current
    val noneToday = stringResource(R.string.sky_detail_none_today)
    Column(modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = PanelContent.copy(alpha = 0.12f))
        DetailRow(
            stringResource(R.string.sky_detail_day_length),
            dayLengthText(resources, today),
            stringResource(R.string.sky_detail_day_length_change, Format.signedDelta(skyDay.dayLengthChangeMillis)),
        )
        DetailRow(
            stringResource(R.string.event_solar_noon),
            SunCalendar.formatTime(today.solarNoonMillis, zone),
            stringResource(R.string.sky_detail_noon_altitude, Format.degrees(today.noonAltitude)),
        )
        DetailRow(Names.phase(SunPhase.GoldenHour), phaseWindows(skyDay.spans, SunPhase.GoldenHour, zone) ?: noneToday)
        DetailRow(Names.phase(SunPhase.BlueHour), phaseWindows(skyDay.spans, SunPhase.BlueHour, zone) ?: noneToday)
    }
}

@Composable
private fun DetailRow(label: String, value: String, note: String? = null) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = PanelContent.copy(alpha = 0.7f), modifier = Modifier.weight(0.4f))
        Column(Modifier.weight(0.6f), horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.bodyLarge.merge(TabularNumbers))
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall.merge(TabularNumbers), color = PanelContent.copy(alpha = 0.65f)) }
        }
    }
}
