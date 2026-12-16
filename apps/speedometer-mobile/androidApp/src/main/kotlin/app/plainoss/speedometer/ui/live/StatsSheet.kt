package app.plainoss.speedometer.ui.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.format.SpeedFormat
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.Badge
import app.plainoss.speedometer.ui.components.StatTile
import app.plainoss.speedometer.ui.components.SwitchRow
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.theme.TabularNumbers
import kotlinx.coroutines.delay

const val STATS_SHEET_TAG = "stats_sheet"
const val MAX_TILE_TAG = "stats_max"
const val MAX_UNDO_TAG = "stats_max_undo"
private const val MAX_UNDO_MS = 6_000L

private data class PendingMaxUndo(val maxMps: Double, val maxAtOffsetMs: Long?)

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
    onRestoreMax: (Double, Long?) -> Unit = { _, _ -> },
) {
    val colors = SpeedTheme.colors
    val reduced = rememberReducedMotion()
    var pendingUndo by remember { mutableStateOf<PendingMaxUndo?>(null) }
    LaunchedEffect(pendingUndo) {
        if (pendingUndo != null) {
            delay(MAX_UNDO_MS)
            pendingUndo = null
        }
    }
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
            AnimatedVisibility(
                visible = pendingUndo != null,
                enter = if (reduced) EnterTransition.None else fadeIn(),
                exit = if (reduced) ExitTransition.None else fadeOut(),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .testTag(MAX_UNDO_TAG)
                        .background(colors.surface2, RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.stats_max_reset_done),
                        color = colors.ink,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            pendingUndo?.let { onRestoreMax(it.maxMps, it.maxAtOffsetMs) }
                            pendingUndo = null
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_undo), color = colors.amber, style = LabelStyle.copy(fontSize = 14.sp))
                    }
                }
            }
            StatsBody(
                state = state,
                onResetMax = {
                    val stats = state.trip.stats
                    if (stats.maxMps > 0.0) {
                        pendingUndo = PendingMaxUndo(stats.maxMps, stats.maxAtOffsetMs)
                    }
                    onResetMax()
                },
            )
            SwitchRow(
                title = stringResource(R.string.stats_speed_only),
                summary = stringResource(R.string.stats_speed_only_summary),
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
            stringResource(R.string.stats_title),
            style = LabelStyle.copy(fontSize = 22.sp, letterSpacing = 0.sp),
            color = colors.ink,
            modifier = Modifier.weight(1f, fill = false),
        )
        val badge = when (state.trip.status) {
            TripStatus.Recording -> if (state.settings.autoTrip) R.string.stats_badge_auto else R.string.stats_badge_recording
            TripStatus.Paused -> R.string.stats_badge_paused
            TripStatus.Idle -> R.string.stats_badge_off
        }
        Badge(stringResource(badge), dim = state.trip.status == TripStatus.Idle)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onHistory) { Icon(AppIcons.History, stringResource(R.string.stats_history), tint = colors.ink) }
            IconButton(onClick = onSettings) { Icon(AppIcons.Settings, stringResource(R.string.stats_settings), tint = colors.ink) }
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
        Text(stringResource(R.string.stats_last_90s), fontSize = 12.sp, color = colors.muted, modifier = Modifier.weight(1f))
        state.settings.limitInUnit?.let { limit ->
            Text(stringResource(R.string.stats_limit, format.speed(limit, unit)), style = TabularNumbers.copy(fontSize = 12.sp), color = colors.muted)
        }
    }
    Sparkline(state, Modifier.fillMaxWidth().height(64.dp))
    TileRow {
        MaxTile(format.int(unit.display(stats.maxMps)), speedSymbol, onResetMax, Modifier.weight(1f))
        StatTile(
            stringResource(R.string.stats_average),
            stats.avgMps?.let { format.int(unit.display(it)) } ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            unit = speedSymbol,
        )
    }
    TileRow {
        StatTile(
            stringResource(R.string.stats_distance),
            format.distanceNumber(stats.distanceM, unit.distanceUnit),
            Modifier.weight(1f),
            unit = format.distanceSymbol(unit.distanceUnit),
        )
        StatTile(stringResource(R.string.stats_moving_time), format.duration(stats.movingMs), Modifier.weight(1f))
    }
    TileRow {
        val altitude = state.altitudeM
        StatTile(
            stringResource(R.string.stats_altitude),
            altitude?.let { format.decimal(app.plainoss.speedometer.core.Units.altitude(it, unit.altitudeUnit).toDouble(), 0) } ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            unit = altitude?.let { format.lengthSymbol(unit.altitudeUnit) },
        )
        StatTile(
            stringResource(R.string.stats_heading),
            state.headingDeg?.let(format::heading) ?: SpeedFormat.BLANK,
            Modifier.weight(1f),
            dimmed = state.headingStale,
        )
    }
    StatTile(
        stringResource(R.string.stats_odometer),
        format.distanceNumber(state.odometerM, unit.distanceUnit),
        Modifier.fillMaxWidth(),
        unit = format.distanceSymbol(unit.distanceUnit),
    )
}

@Composable
private fun TileRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Max speed; tap or long-press resets it with a 6 s Undo bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MaxTile(value: String, unit: String, onReset: () -> Unit, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val label = stringResource(R.string.stats_reset_max)
    val reset = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onReset()
    }
    StatTile(
        "${stringResource(R.string.stats_max)} · ${stringResource(R.string.stats_reset_max)}",
        value,
        modifier
            .testTag(MAX_TILE_TAG)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = label,
                onClick = reset,
                onLongClickLabel = label,
                onLongClick = reset,
            )
            .semantics(mergeDescendants = true) {
                onLongClick(label) {
                    reset()
                    true
                }
            },
        unit = unit,
    )
}
