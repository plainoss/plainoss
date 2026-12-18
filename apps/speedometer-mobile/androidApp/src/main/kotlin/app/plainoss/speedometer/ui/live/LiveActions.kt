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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.rememberTextMeasurer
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
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val FLOAT_BUTTON_TAG = "float_button"
const val HUD_BUTTON_TAG = "hud_button"
const val TRIP_BUTTON_TAG = "trip_button"
const val TRIP_RESUME_BUTTON_TAG = "trip_resume_button"
const val TRIP_END_BUTTON_TAG = "trip_end_button"
const val STATS_HANDLE_TAG = "stats_handle"

/**
 * Float (primary, widest), HUD (narrow, when available) and Trip. When a trip is explicitly
 * paused (e.g. recovered after process death), exposes separate Resume and End buttons so
 * tapping never ends the trip accidentally. When Trip's labels would not fit beside the others
 * (narrow phones, large fonts, long translations), Trip either moves to its own full-width row
 * below Float and HUD, or, with [singleRow] (landscape, where height is scarce), shrinks to a
 * compact button: record dot over one short line. Without Float ([onFloat] null), HUD and Trip
 * share one row.
 */
@Composable
fun LiveActionRow(
    state: SpeedState,
    floatShowing: Boolean,
    hudAvailable: Boolean,
    onFloat: (() -> Unit)?,
    onHud: () -> Unit,
    onTrip: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 60.dp,
    singleRow: Boolean = false,
    onResumeTrip: () -> Unit = onTrip,
    onEndTrip: () -> Unit = onTrip,
) {
    if (state.trip.status == TripStatus.Paused) {
        PausedLiveActionRow(
            state = state,
            floatShowing = floatShowing,
            hudAvailable = hudAvailable,
            onFloat = onFloat,
            onHud = onHud,
            onResumeTrip = onResumeTrip,
            onEndTrip = onEndTrip,
            modifier = modifier,
            minHeight = minHeight,
        )
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widths = tripWidths(state)
        val hudWidth = if (hudAvailable) HUD_WIDTH + ROW_GAP else 0.dp
        // Float takes 1.25 shares, Trip 1 share of what HUD leaves.
        val tripInRow = (maxWidth - hudWidth - ROW_GAP) / (FLOAT_WEIGHT + 1f)
        val floatBeside = maxWidth - hudWidth - ROW_GAP - widths.compact
        when {
            onFloat == null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
                TripButton(state, onTrip, Modifier.weight(1f), minHeight)
            }
            tripInRow >= widths.full -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                FloatButton(floatShowing, onFloat, Modifier.weight(FLOAT_WEIGHT), minHeight)
                if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
                TripButton(state, onTrip, Modifier.weight(1f), minHeight)
            }
            singleRow && floatBeside >= widths.float -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                FloatButton(floatShowing, onFloat, Modifier.weight(1f), minHeight)
                if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
                CompactTripButton(state, onTrip, Modifier.width(widths.compact), minHeight)
            }
            else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                    FloatButton(floatShowing, onFloat, Modifier.weight(1f), minHeight)
                    if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
                }
                TripButton(state, onTrip, Modifier.fillMaxWidth(), TRIP_ROW_MIN_HEIGHT)
            }
        }
    }
}

@Composable
private fun PausedLiveActionRow(
    state: SpeedState,
    floatShowing: Boolean,
    hudAvailable: Boolean,
    onFloat: (() -> Unit)?,
    onHud: () -> Unit,
    onResumeTrip: () -> Unit,
    onEndTrip: () -> Unit,
    modifier: Modifier,
    minHeight: Dp,
) {
    val format = rememberSpeedFormat()
    val distance = format.distance(state.tripStats.distanceM, state.settings.unit.distanceUnit)
    if (onFloat == null) {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
            ResumeTripButton(distance, onResumeTrip, Modifier.weight(1f), minHeight)
            EndTripButton(distance, onEndTrip, Modifier.weight(0.8f), minHeight)
        }
    } else {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                FloatButton(floatShowing, onFloat, Modifier.weight(1f), minHeight)
                if (hudAvailable) HudButton(onHud, Modifier.width(HUD_WIDTH), minHeight)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                ResumeTripButton(distance, onResumeTrip, Modifier.weight(1f), TRIP_ROW_MIN_HEIGHT)
                EndTripButton(distance, onEndTrip, Modifier.weight(0.8f), TRIP_ROW_MIN_HEIGHT)
            }
        }
    }
}

@Composable
private fun ResumeTripButton(distance: String, onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    val description = stringResource(R.string.trip_resume_description, distance)
    ActionButton(description, onClick, modifier.testTag(TRIP_RESUME_BUTTON_TAG), minHeight, primary = true) {
        RecordDot(recording = true, live = false)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.trip_resume), style = TitleStyle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.trip_paused_distance, distance), style = SubtitleStyle, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EndTripButton(distance: String, onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    val description = stringResource(R.string.trip_stop_description, distance)
    ActionButton(description, onClick, modifier.testTag(TRIP_END_BUTTON_TAG), minHeight, vertical = true) {
        Text(stringResource(R.string.trip_end), style = TitleStyle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val ROW_GAP = 8.dp
private val HUD_WIDTH = 64.dp
private val TRIP_ROW_MIN_HEIGHT = 52.dp
private const val FLOAT_WEIGHT = 1.25f

/** Trip's labels as they appear on the button. */
private class TripLabels(
    val title: String,
    val subtitle: String,
    val distance: String,
    val description: String,
    val recording: Boolean,
    val paused: Boolean,
)

@Composable
private fun tripLabels(state: SpeedState): TripLabels {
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
    val title = stringResource(if (recording) R.string.trip_title else R.string.trip_start)
    return TripLabels(title, subtitle, distance, description, recording, paused)
}

/** Widths that keep labels uncut: Trip full and compact, and Float's own minimum. */
private class TripWidths(val full: Dp, val compact: Dp, val float: Dp)

/**
 * Measured with the current font scale and language over every state Trip can be in, so
 * the layout does not jump when a trip starts or pauses.
 */
@Composable
private fun tripWidths(state: SpeedState): TripWidths {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val format = rememberSpeedFormat()
    val auto = state.settings.autoTrip
    val start = stringResource(R.string.trip_start)
    val idle = stringResource(if (auto) R.string.trip_starts_when_moving else R.string.trip_tap_to_record)
    val sample = format.distance(SAMPLE_DISTANCE_M, state.settings.unit.distanceUnit)
    val paused = stringResource(R.string.trip_paused_distance, sample)
    val badge = stringResource(R.string.trip_auto_badge).uppercase(Locale.current)
    val float = stringResource(R.string.float_title)
    val floatSub = maxOf(stringResource(R.string.float_subtitle), stringResource(R.string.float_running), compareBy { it.length })
    return remember(measurer, density, start, idle, paused, badge, auto, sample, float, floatSub) {
        fun width(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        fun dp(px: Int) = with(density) { px.toDp() }
        val badgePx = if (auto) width(badge, BadgeStyle) + with(density) { (12.dp + 6.dp).roundToPx() } else 0
        val title = width(start, TitleStyle) + badgePx
        val subtitle = maxOf(width(idle, SubtitleStyle), width(paused, SubtitleStyle))
        TripWidths(
            // Text plus the record dot (4 + 10), the gap (8) and the button's padding (2 × 10).
            full = dp(maxOf(title, subtitle)) + 42.dp,
            compact = maxOf(dp(maxOf(width(start, CompactStyle), width(sample, CompactStyle))) + 20.dp, HUD_WIDTH),
            // Icon (24), gap (8), padding (2 × 10).
            float = dp(maxOf(width(float, TitleStyle), width(floatSub, SubtitleStyle))) + 52.dp,
        )
    }
}

private const val SAMPLE_DISTANCE_M = 888_800.0
private val TitleStyle = LabelStyle.copy(fontSize = 16.sp)
private val SubtitleStyle = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
private val BadgeStyle = LabelStyle.copy(fontSize = 11.sp, letterSpacing = 0.9.sp)
private val CompactStyle = LabelStyle.copy(fontSize = 13.sp)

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
            .background(if (primary) colors.surface2 else colors.surface1)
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
            Text(stringResource(R.string.float_title), style = TitleStyle, color = colors.ink, maxLines = 1)
            Text(
                stringResource(if (showing) R.string.float_running else R.string.float_subtitle),
                style = SubtitleStyle,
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
    val labels = tripLabels(state)
    ActionButton(labels.description, onClick, modifier.testTag(TRIP_BUTTON_TAG), minHeight) {
        RecordDot(recording = labels.recording, live = labels.recording && !labels.paused)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    labels.title,
                    style = TitleStyle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (state.settings.autoTrip) Badge(stringResource(R.string.trip_auto_badge), dim = !labels.recording)
            }
            Text(labels.subtitle, style = SubtitleStyle, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Trip as a narrow button: the record dot over "Start trip", or the distance while recording. */
@Composable
private fun CompactTripButton(state: SpeedState, onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    val colors = SpeedTheme.colors
    val labels = tripLabels(state)
    val text = if (labels.recording) labels.distance else labels.title
    ActionButton(labels.description, onClick, modifier.testTag(TRIP_BUTTON_TAG), minHeight, vertical = true) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RecordDot(recording = labels.recording, live = labels.recording && !labels.paused, padStart = false)
            Text(text, style = CompactStyle, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Amber dot blinking while recording, steady while paused, an empty ring while idle. */
@Composable
private fun RecordDot(recording: Boolean, live: Boolean, padStart: Boolean = true) {
    val colors = SpeedTheme.colors
    val reduced = rememberReducedMotion()
    val alpha = if (live && !reduced) {
        val transition = rememberInfiniteTransition(label = "rec-blink")
        val value by transition.animateFloat(1f, 0.25f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "rec-alpha")
        value
    } else {
        1f
    }
    Box(
        Modifier
            .padding(start = if (padStart) 4.dp else 0.dp)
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
