package app.plainoss.speedometer.ui.live

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.Badge
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val FLOAT_BUTTON_TAG = "float_button"
const val HUD_BUTTON_TAG = "hud_button"
const val TRIP_BUTTON_TAG = "trip_button"
const val STATS_HANDLE_TAG = "stats_handle"

/** Float (primary, widest), HUD (narrow, when available) and Trip. */
@Composable
fun LiveActionRow(
    state: SpeedState,
    floatShowing: Boolean,
    hudAvailable: Boolean,
    onFloat: () -> Unit,
    onHud: () -> Unit,
    onTrip: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 60.dp,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FloatButton(floatShowing, onFloat, Modifier.weight(1.25f), minHeight)
        if (hudAvailable) HudButton(onHud, Modifier.width(64.dp), minHeight)
        TripButton(state, onTrip, Modifier.weight(1f), minHeight)
    }
}

@Composable
private fun ActionButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier,
    minHeight: Dp,
    primary: Boolean = false,
    vertical: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = SpeedTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .background(colors.surface1)
            .border(1.dp, if (primary) colors.amber.copy(alpha = 0.45f) else colors.line, shape)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = if (vertical) 0.dp else 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, if (vertical) Alignment.CenterHorizontally else Alignment.Start),
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    }
}

@Composable
private fun FloatButton(showing: Boolean, onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    ActionButton(stringResource(R.string.float_description), onClick, modifier.testTag(FLOAT_BUTTON_TAG), minHeight, primary = true) {
        Icon(AppIcons.Float, null, Modifier.size(24.dp), tint = colors.amber)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.float_title), style = LabelStyle.copy(fontSize = 16.sp), color = colors.ink, maxLines = 1)
            Text(
                stringResource(if (showing) R.string.float_running else R.string.float_subtitle),
                fontSize = 12.sp,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HudButton(onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    ActionButton(stringResource(R.string.hud_description), onClick, modifier.testTag(HUD_BUTTON_TAG), minHeight, vertical = true) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(AppIcons.Hud, null, Modifier.size(22.dp), tint = colors.amber)
            Text(stringResource(R.string.hud_title), style = LabelStyle.copy(fontSize = 13.sp), color = colors.ink, maxLines = 1)
        }
    }
}

@Composable
private fun TripButton(state: SpeedState, onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val status = state.trip.status
    val recording = status != TripStatus.Idle
    val paused = status == TripStatus.Paused || state.autoPaused || (recording && state.dimmed)
    val distance = format.distance(state.tripStats.distanceM, state.settings.unit.distanceUnit)
    val subtitle = when {
        !recording -> stringResource(if (state.settings.autoTrip) R.string.trip_starts_when_moving else R.string.trip_tap_to_record)
        paused -> stringResource(R.string.trip_paused_distance, distance)
        else -> distance
    }
    val description = if (recording) stringResource(R.string.trip_stop_description, distance) else stringResource(R.string.trip_start_description)
    ActionButton(description, onClick, modifier.testTag(TRIP_BUTTON_TAG), minHeight) {
        RecordDot(recording = recording, live = recording && !paused)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(if (recording) R.string.trip_title else R.string.trip_start),
                    style = LabelStyle.copy(fontSize = 16.sp),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (state.settings.autoTrip) Badge(stringResource(R.string.trip_auto_badge), dim = !recording)
            }
            Text(subtitle, fontSize = 12.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Amber dot blinking while recording, steady while paused, an empty ring while idle. */
@Composable
private fun RecordDot(recording: Boolean, live: Boolean) {
    val colors = SpeedTheme.colors
    val alpha = if (live) {
        val transition = rememberInfiniteTransition(label = "rec-blink")
        val value by transition.animateFloat(1f, 0.25f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "rec-alpha")
        value
    } else {
        1f
    }
    Box(
        Modifier
            .padding(start = 4.dp)
            .size(10.dp)
            .alpha(alpha)
            .then(
                if (recording) {
                    Modifier.background(colors.amber, CircleShape)
                } else {
                    Modifier.border(2.dp, colors.muted, CircleShape).background(Color.Transparent, CircleShape)
                },
            ),
    )
}

/** "Stats" with a chevron: opens the stats sheet (also by swiping up on the gauge). */
@Composable
fun StatsHandle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val label = stringResource(R.string.stats_handle)
    val description = stringResource(R.string.gauge_show_stats)
    Column(
        modifier = modifier
            .testTag(STATS_HANDLE_TAG)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(AppIcons.ChevronUp, null, Modifier.size(18.dp), tint = colors.muted)
        Text(label, fontSize = 12.sp, color = colors.muted)
    }
}
