package app.plainoss.speedometer.ui.live

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.stats_altitude
import app.plainoss.speedometer.resources.stats_average
import app.plainoss.speedometer.resources.stats_badge_auto
import app.plainoss.speedometer.resources.stats_badge_off
import app.plainoss.speedometer.resources.stats_badge_paused
import app.plainoss.speedometer.resources.stats_badge_recording
import app.plainoss.speedometer.resources.stats_distance
import app.plainoss.speedometer.resources.stats_heading
import app.plainoss.speedometer.resources.stats_history
import app.plainoss.speedometer.resources.stats_last_90s
import app.plainoss.speedometer.resources.stats_limit
import app.plainoss.speedometer.resources.stats_max_hold
import app.plainoss.speedometer.resources.stats_moving_time
import app.plainoss.speedometer.resources.stats_odometer
import app.plainoss.speedometer.resources.stats_reset_max
import app.plainoss.speedometer.resources.stats_settings
import app.plainoss.speedometer.resources.stats_speed_only
import app.plainoss.speedometer.resources.stats_speed_only_summary
import app.plainoss.speedometer.resources.stats_title
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.Badge
import app.plainoss.speedometer.ui.components.StatTile
import app.plainoss.speedometer.ui.components.SwitchRow
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val STATS_SHEET_TAG = "stats_sheet"
const val MAX_TILE_TAG = "stats_max"

/** Swipe-up sheet: sparkline, trip stats, odometer, Speed only, links to History and Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsSheet(
    state: SpeedState,
    speedOnly: Boolean,
    onResetMax: () -> Unit,
    onSpeedOnly: (Boolean) -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SpeedTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.sheet,
        contentColor = colors.ink,
    ) {
        Column(
            Modifier
                .testTag(STATS_SHEET_TAG)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatsHeader(state, onHistory, onSettings)
            StatsBody(state, onResetMax)
            SwitchRow(
                title = stringResource(Res.string.stats_speed_only),
                summary = stringResource(Res.string.stats_speed_only_summary),
                checked = speedOnly,
                onCheckedChange = onSpeedOnly,
            )
        }
    }
}

@Composable
private fun StatsHeader(state: SpeedState, onHistory: () -> Unit, onSettings: () -> Unit) {
    val colors = SpeedTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.stats_title),
            style = LabelStyle.copy(fontSize = 22.sp, letterSpacing = 0.sp),
            color = colors.ink,
            modifier = Modifier.weight(1f, fill = false),
        )
        val badge = when (state.trip.status) {
            TripStatus.Recording -> if (state.settings.autoTrip) Res.string.stats_badge_auto else Res.string.stats_badge_recording
            TripStatus.Paused -> Res.string.stats_badge_paused
            TripStatus.Idle -> Res.string.stats_badge_off
        }
        Badge(stringResource(badge), dim = state.trip.status == TripStatus.Idle)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onHistory) { Icon(AppIcons.History, stringResource(Res.string.stats_history), tint = colors.ink) }
            IconButton(onClick = onSettings) { Icon(AppIcons.Settings, stringResource(Res.string.stats_settings), tint = colors.ink) }
        }
    }
}

@Composable
private fun StatsBody(state: SpeedState, onResetMax: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val unit = state.settings.unit
    val speedSymbol = format.speedSymbol(unit)
    val stats = state.tripStats
    Row(Modifier.fillMaxWidth()) {
        Text(stringResource(Res.string.stats_last_90s), fontSize = 12.sp, color = colors.muted, modifier = Modifier.weight(1f))
        state.settings.limitInUnit?.let { limit ->
            Text(stringResource(Res.string.stats_limit, format.speed(limit, unit)), fontSize = 12.sp, color = colors.muted)
        }
    }
    Sparkline(state, Modifier.fillMaxWidth().height(64.dp))
    TileRow {
        MaxTile(format.int(unit.display(stats.maxMps)), speedSymbol, onResetMax, Modifier.weight(1f))
        StatTile(
            stringResource(Res.string.stats_average),
            stats.avgMps?.let { format.int(unit.display(it)) } ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            unit = speedSymbol,
        )
    }
    TileRow {
        StatTile(
            stringResource(Res.string.stats_distance),
            format.distanceNumber(stats.distanceM, unit.distanceUnit),
            Modifier.weight(1f),
            unit = format.distanceSymbol(unit.distanceUnit),
        )
        StatTile(stringResource(Res.string.stats_moving_time), format.duration(stats.movingMs), Modifier.weight(1f))
    }
    TileRow {
        val altitude = state.altitudeM
        StatTile(
            stringResource(Res.string.stats_altitude),
            altitude?.let { format.decimal(app.plainoss.speedometer.core.Units.altitude(it, unit.altitudeUnit).toDouble(), 0) } ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            unit = altitude?.let { format.lengthSymbol(unit.altitudeUnit) },
        )
        StatTile(
            stringResource(Res.string.stats_heading),
            state.headingDeg?.let(format::heading) ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            dimmed = state.headingStale,
        )
    }
    StatTile(
        stringResource(Res.string.stats_odometer),
        format.distanceNumber(state.odometerM, unit.distanceUnit),
        Modifier.fillMaxWidth(),
        unit = format.distanceSymbol(unit.distanceUnit),
    )
}

@Composable
private fun TileRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Max speed; long-press (or the screen reader's long-press action) resets it. */
@Composable
private fun MaxTile(value: String, unit: String, onReset: () -> Unit, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val label = stringResource(Res.string.stats_reset_max)
    val reset = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onReset()
    }
    StatTile(
        stringResource(Res.string.stats_max_hold),
        value,
        modifier
            .testTag(MAX_TILE_TAG)
            .heightIn(min = 48.dp)
            .pointerInput(onReset) { detectTapGestures(onLongPress = { reset() }) }
            .semantics(mergeDescendants = true) {
                onLongClick(label) {
                    reset()
                    true
                }
            },
        unit = unit,
    )
}
