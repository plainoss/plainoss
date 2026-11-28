package app.plainoss.suntracker.ui.sky

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.components.DateBar
import app.plainoss.suntracker.ui.components.TimeRibbon
import app.plainoss.suntracker.ui.components.minuteOfDay
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.TabularNumbers

/** Same ink as the app's dark theme. */
internal val PanelInk = Color(0xFF0B0F1E)
internal val PanelContent = Color(0xFFF1F3FA)

/** Nearly opaque, with a hint of the sky behind the card's rounded top. */
private const val PANEL_ALPHA = 0.96f

/** Corner radius of the details card where it meets the sky. */
internal val CardCorner = 28.dp

/**
 * The time ribbon and date bar, docked at the bottom of the Sky tab while the page above
 * scrolls. The open year strip grows the dock upwards, over the page.
 */
@Composable
internal fun SkyControlDock(state: SunState, actions: SunUiActions, modifier: Modifier = Modifier) {
    // Opaque: the card scrolls underneath it.
    Surface(modifier, color = PanelInk, contentColor = PanelContent) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp)) {
            TimeRibbon(state, actions::scrubTo, Modifier.padding(top = 4.dp), contentColor = PanelContent)
            DateBar(
                date = state.date,
                showNow = !state.followNow,
                onSelectDate = actions::selectDate,
                onNow = actions::backToNow,
                contentColor = PanelContent,
                place = state.place,
                selectedMinute = minuteOfDay(state),
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

/**
 * The card under the sky: sunrise, sunset, day length and the next event on top, so they
 * peek above the dock, then the day's details and the charts as the page scrolls on.
 */
@Composable
internal fun SkyDetailsCard(
    state: SunState,
    skyDay: SkyDay,
    nextEvent: HorizonEvent?,
    actions: SunUiActions,
    modifier: Modifier = Modifier,
    onSummaryHeightChange: (Int) -> Unit = {},
) {
    Surface(
        modifier,
        shape = RoundedCornerShape(topStart = CardCorner, topEnd = CardCorner),
        color = PanelInk.copy(alpha = PANEL_ALPHA),
        contentColor = PanelContent,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp)) {
            DetailsSummary(state, skyDay, nextEvent, Modifier.onSizeChanged { onSummaryHeightChange(it.height) })
            DetailsRows(state, skyDay)
            SkyCharts(state, actions, Modifier.padding(horizontal = 4.dp).padding(top = 4.dp, bottom = 12.dp))
        }
    }
}

/** Handle, sunrise/sunset/day length and the next-event countdown; what peeks above the dock. */
@Composable
private fun DetailsSummary(state: SunState, skyDay: SkyDay, nextEvent: HorizonEvent?, modifier: Modifier = Modifier) {
    val today = skyDay.today
    val zone = state.zoneId
    val resources = LocalResources.current
    Column(
        modifier.fillMaxWidth().testTag(SkyTags.DETAILS).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Signals that the card continues below; the page scrolls, there is nothing to drag.
        Box(Modifier.size(width = 36.dp, height = 4.dp).background(PanelContent.copy(alpha = 0.35f), RoundedCornerShape(2.dp)))
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
private fun DetailsRows(state: SunState, skyDay: SkyDay, modifier: Modifier = Modifier) {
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
