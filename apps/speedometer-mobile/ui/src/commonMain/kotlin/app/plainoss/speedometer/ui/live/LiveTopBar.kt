package app.plainoss.speedometer.ui.live

import androidx.compose.animation.animateColorAsState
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
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.alert_indicator_chime
import app.plainoss.speedometer.resources.alert_indicator_vibrate
import app.plainoss.speedometer.resources.gps_good
import app.plainoss.speedometer.resources.gps_off
import app.plainoss.speedometer.resources.gps_searching
import app.plainoss.speedometer.resources.gps_searching_sats
import app.plainoss.speedometer.resources.gps_weak
import app.plainoss.speedometer.resources.unit_chip_description
import app.plainoss.speedometer.state.SpeedState
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

const val GPS_PILL_TAG = "gps_pill"
const val UNIT_CHIP_TAG = "unit_chip"

/** GPS pill, alert indicators and the unit chip. */
@Composable
fun LiveTopBar(state: SpeedState, gate: LocationGate, onCycleUnit: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) { GpsPill(state, gate) }
        AlertIndicators(state)
        UnitChip(state, onCycleUnit)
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
    val background by animateColorAsState(
        if (flash) colors.green else colors.surface1,
        tween(if (flash) 160 else 900),
        label = "gps-pill-flash",
    )
    val border by animateColorAsState(if (flash) colors.green else colors.line, tween(if (flash) 160 else 900), label = "gps-pill-border")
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
    if (gate == LocationGate.Off) return stringResource(Res.string.gps_off) to PillTone.Warn
    val accuracy = state.accuracyM?.let { format.int(it.roundToInt().coerceAtLeast(1)) }
    return when (state.quality) {
        FixQuality.Good -> stringResource(Res.string.gps_good, accuracy.orEmpty()) to PillTone.Good
        FixQuality.Weak -> stringResource(Res.string.gps_weak, accuracy.orEmpty()) to PillTone.Warn
        FixQuality.Searching -> {
            val used = state.satsUsed
            val visible = state.satsVisible
            val text = if (used != null && visible != null && visible > 0) {
                stringResource(Res.string.gps_searching_sats, format.int(used), format.int(visible))
            } else {
                stringResource(Res.string.gps_searching)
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
    val alpha = if (tone == PillTone.Searching) {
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

/** Small vibrate and bell icons while the alert is on; dim when that channel is off. */
@Composable
private fun AlertIndicators(state: SpeedState) {
    val settings = state.settings
    if (settings.limitMps == null) return
    val colors = SpeedTheme.colors
    val vibrate = stringResource(Res.string.alert_indicator_vibrate)
    val chime = stringResource(Res.string.alert_indicator_chime)
    val description = listOfNotNull(vibrate.takeIf { settings.alertVibrate }, chime.takeIf { settings.alertChime }).joinToString(", ")
    Row(
        modifier = Modifier.clearAndSetSemantics { if (description.isNotEmpty()) contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(AppIcons.Vibrate, null, Modifier.size(16.dp).alpha(if (settings.alertVibrate) 1f else 0.25f), tint = colors.muted)
        Icon(AppIcons.Bell, null, Modifier.size(16.dp).alpha(if (settings.alertChime) 1f else 0.25f), tint = colors.muted)
    }
}

/** "km/h ⇄": tap cycles km/h → mph → kn. 48 dp target around a 32 dp chip. */
@Composable
private fun UnitChip(state: SpeedState, onClick: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val symbol = format.speedSymbol(state.settings.unit)
    val description = stringResource(Res.string.unit_chip_description, symbol)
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
