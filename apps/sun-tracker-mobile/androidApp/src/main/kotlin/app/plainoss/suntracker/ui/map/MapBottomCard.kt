package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.components.AppIcons
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBars
import app.plainoss.suntracker.ui.components.DateBar
import app.plainoss.suntracker.ui.components.TimeRibbon
import app.plainoss.suntracker.ui.components.minuteOfDay
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.PhaseColors
import app.plainoss.suntracker.ui.theme.TabularNumbers

/**
 * Translucent card over the bottom of the map: selected time and phase, the time ribbon and
 * date, and (expanded) the shadow panel. Collapsed, it keeps a one-line shadow summary.
 */
@Composable
fun MapBottomCard(
    sun: SunState,
    actions: SunUiActions,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val containerHeightPx = LocalWindowInfo.current.containerSize.height
    val imeBottom = WindowInsets.ime.getBottom(density)
    val statusTop = WindowInsets.statusBars.getTop(density)
    val normalMaxHeight = with(density) { (containerHeightPx * 0.62f).toDp() }
    val maxHeight = if (imeBottom > 0) {
        val topBarClearance = with(density) { 104.dp.roundToPx() }
        val imeMax = with(density) {
            (containerHeightPx - imeBottom - statusTop - topBarClearance)
                .coerceAtLeast(160.dp.roundToPx())
                .toDp()
        }
        minOf(normalMaxHeight, imeMax)
    } else {
        normalMaxHeight
    }
    Surface(
        modifier = modifier.imePadding().widthIn(max = 540.dp).fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Header(sun, expanded, onToggle)
            TimeRibbon(sun, actions::scrubTo, Modifier.padding(end = 8.dp), contentColor = MaterialTheme.colorScheme.onSurface)
            DateBar(
                sun.date,
                showNow = !sun.followNow,
                onSelectDate = actions::selectDate,
                onNow = actions::backToNow,
                place = sun.place,
                selectedMinute = minuteOfDay(sun),
            )
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(end = 8.dp)) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ShadowPanel(sun, onPoleHeight = actions::setPoleHeight, onUnit = actions::setUnit)
                }
            }
        }
    }
}

@Composable
private fun Header(sun: SunState, expanded: Boolean, onToggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sun.timeText(),
                    style = MaterialTheme.typography.headlineMedium.merge(TabularNumbers),
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.width(12.dp))
                PhaseBadge(sun)
            }
            val position = sun.sun
            Text(
                stringResource(R.string.map_sun_position, Format.degrees(position.altitude), Format.degrees(position.azimuth), Format.compass(position.azimuth)),
                style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                color = muted,
            )
            if (!expanded) {
                val shadow = sun.shadow
                Text(
                    shadow?.let { stringResource(R.string.map_shadow_short, Format.length(it.length, sun.unit), Format.compass(it.azimuth)) }
                        ?: stringResource(R.string.map_sun_below_horizon),
                    style = MaterialTheme.typography.bodySmall.merge(TabularNumbers),
                    color = muted,
                )
            }
        }
        val turn by animateFloatAsState(if (expanded) 0f else 180f, label = "chevron")
        IconButton(onClick = onToggle, modifier = Modifier.testTag("map_toggle_details")) {
            Icon(
                AppIcons.ChevronDown,
                contentDescription = stringResource(if (expanded) R.string.map_hide_shadow_details else R.string.map_show_shadow_details),
                modifier = Modifier.rotate(turn),
            )
        }
    }
}

@Composable
private fun PhaseBadge(sun: SunState) {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(10.dp).background(PhaseColors.of(sun.phase), CircleShape))
        Text(Names.phase(sun.phase), style = MaterialTheme.typography.labelMedium)
    }
}
