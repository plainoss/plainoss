package app.plainoss.speedometer.ui.live

import app.plainoss.speedometer.R

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.LocationGate
import app.plainoss.speedometer.core.FixQuality
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource

const val GPS_PILL_TAG = "gps_pill"
const val ALERT_PILL_TAG = "alert_pill"
const val UNIT_CHIP_TAG = "unit_chip"
const val HISTORY_BUTTON_TAG = "history_button"
const val SETTINGS_BUTTON_TAG = "settings_button"

/** GPS pill, clickable alert pill, unit chip, and optional History/Settings icons. */
@Composable
fun LiveTopBar(
    state: SpeedState,
    gate: LocationGate,
    onCycleUnit: () -> Unit,
    onAlert: () -> Unit,
    modifier: Modifier = Modifier,
    onHistory: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
) {
    val colors = SpeedTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) { GpsPill(state, gate) }
        AlertPill(state, onAlert)
        UnitChip(state, onCycleUnit)
        if (onHistory != null) {
            IconButton(onClick = onHistory, modifier = Modifier.size(48.dp).testTag(HISTORY_BUTTON_TAG)) {
                Icon(AppIcons.History, stringResource(R.string.stats_history), tint = colors.ink)
            }
        }
        if (onSettings != null) {
            IconButton(onClick = onSettings, modifier = Modifier.size(48.dp).testTag(SETTINGS_BUTTON_TAG)) {
                Icon(AppIcons.Settings, stringResource(R.string.stats_settings), tint = colors.ink)
            }
        }
    }
}

private enum class PillTone { Good, Warn, Searching }

/** "GPS ±5 m", "Weak GPS ±18 m", "Searching · 4 of 11" or "Location off". */
@Composable
fun GpsPill(state: SpeedState, gate: LocationGate, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val (text, tone) = gpsText(state, gate, format)
    // On lock the pill flashes green once, then settles muted so it stops competing with the speed.
    var flash by remember { mutableStateOf(false) }
    var lastTone by remember { mutableStateOf(tone) }
    LaunchedEffect(tone) {
        val locked = lastTone == PillTone.Searching && tone != PillTone.Searching && gate != LocationGate.Off
        lastTone = tone
        if (locked) {
            flash = true
            delay(LOCK_FLASH_MS)
            flash = false
        }
    }
    val reduced = rememberReducedMotion()
    val background by animateColorAsState(
        if (flash) colors.green else colors.surface1,
        if (reduced) snap() else tween(if (flash) 160 else 900),
        label = "gps-pill-flash",
    )
    val border by animateColorAsState(
        if (flash) colors.green else colors.line,
        if (reduced) snap() else tween(if (flash) 160 else 900),
        label = "gps-pill-border",
    )
    val textColor = when {
        flash -> ON_GREEN
        tone == PillTone.Warn && gate == LocationGate.Off -> colors.amber
        else -> colors.muted
    }
    Row(
        modifier = modifier
            .testTag(GPS_PILL_TAG)
            .heightIn(min = 32.dp)
            .background(background, RoundedCornerShape(16.dp))
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .padding(start = 10.dp, end = 12.dp)
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        PillDot(tone, flash)
        Text(
            text = text,
            color = textColor,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun gpsText(state: SpeedState, gate: LocationGate, format: SpeedFormat): Pair<String, PillTone> {
    if (gate == LocationGate.Off) return stringResource(R.string.gps_off) to PillTone.Warn
    val accuracy = state.accuracyM?.let { format.int(it.roundToInt().coerceAtLeast(1)) }
    return when (state.quality) {
        FixQuality.Good -> stringResource(R.string.gps_good, accuracy.orEmpty()) to PillTone.Good
        FixQuality.Weak -> stringResource(R.string.gps_weak, accuracy.orEmpty()) to PillTone.Warn
        FixQuality.Searching -> {
            val used = state.satsUsed
            val visible = state.satsVisible
            val text = if (used != null && visible != null && visible > 0) {
                stringResource(R.string.gps_searching_sats, format.int(used), format.int(visible))
            } else {
                stringResource(R.string.gps_searching)
            }
            text to PillTone.Searching
        }
    }
}

/** Text and dot on the green lock flash. */
private val ON_GREEN = Color(0xFF06130D)
private const val LOCK_FLASH_MS = 1_200L

@Composable
private fun PillDot(tone: PillTone, flash: Boolean = false) {
    val colors = SpeedTheme.colors
    val alpha = if (tone == PillTone.Searching && !rememberReducedMotion()) {
        val transition = rememberInfiniteTransition(label = "gps-blink")
        val value by transition.animateFloat(1f, 0.2f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "gps-blink-alpha")
        value
    } else {
        1f
    }
    val color = when {
        flash -> ON_GREEN
        else -> when (tone) {
            PillTone.Good -> colors.green
            PillTone.Warn, PillTone.Searching -> colors.amber
        }
    }
    Box(Modifier.size(7.dp).alpha(alpha).background(color, CircleShape))
}

/** Clickable bell pill showing the speed limit when set; opens the alert sheet. */
@Composable
private fun AlertPill(state: SpeedState, onClick: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val unit = state.settings.unit
    val limit = state.settings.limitInUnit
    val hasLimit = state.settings.limitMps != null
    val over = state.alert.over && !state.dimmed
    val bg = if (over) colors.red else colors.surface1
    val borderColor = if (over) colors.red else colors.line
    val fg = when {
        over -> colors.onRed
        hasLimit -> colors.amber
        else -> colors.muted
    }
    val description = limit?.let { stringResource(R.string.limit_bar_description, format.speed(it, unit)) }
        ?: stringResource(R.string.limit_bar_off_description)
    Box(
        modifier = Modifier
            .testTag(ALERT_PILL_TAG)
            .defaultMinSize(48.dp, 48.dp)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .widthIn(min = 32.dp)
                .background(bg, RoundedCornerShape(16.dp))
                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(AppIcons.Bell, null, Modifier.size(16.dp), tint = fg)
            if (limit != null) {
                Text(format.int(limit), style = LabelStyle.copy(fontSize = 13.sp), color = fg, maxLines = 1)
            }
        }
    }
}

/** "km/h ⇄": tap cycles km/h → mph → kn. 48 dp target around a 32 dp chip. */
@Composable
private fun UnitChip(state: SpeedState, onClick: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val symbol = format.speedSymbol(state.settings.unit)
    val description = stringResource(R.string.unit_chip_description, symbol)
    Box(
        modifier = Modifier
            .testTag(UNIT_CHIP_TAG)
            .defaultMinSize(48.dp, 48.dp)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .widthIn(min = 32.dp)
                .background(colors.surface1, RoundedCornerShape(16.dp))
                .border(1.dp, colors.line, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(symbol, style = LabelStyle.copy(fontSize = 14.sp), color = colors.ink, maxLines = 1)
            Icon(AppIcons.Swap, null, Modifier.size(14.dp), tint = colors.muted)
        }
    }
}
