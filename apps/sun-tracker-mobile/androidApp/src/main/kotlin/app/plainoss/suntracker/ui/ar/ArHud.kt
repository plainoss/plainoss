package app.plainoss.suntracker.ui.ar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.PhaseColors
import app.plainoss.suntracker.ui.theme.TabularNumbers

internal val HudBackground = Color.Black.copy(alpha = 0.5f)

/** Compact readout of the selected moment: time, phase, altitude and azimuth. */
@Composable
fun ArHud(state: SunState, modifier: Modifier = Modifier) {
    val sun = state.sun
    val phase = Names.phase(state.phase)
    val altitude = Format.degrees(sun.altitude, 0)
    val azimuth = "${Format.degrees(sun.azimuth, 0)} ${Format.compass(sun.azimuth)}"
    val description = stringResource(R.string.ar_hud_description, state.timeText(), phase, altitude, azimuth)
    Surface(
        color = HudBackground,
        contentColor = Color.White,
        shape = RoundedCornerShape(50),
        modifier = modifier.clearAndSetSemantics {
            contentDescription = description
        },
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(state.timeText(), style = MaterialTheme.typography.titleMedium.merge(TabularNumbers), fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(PhaseColors.of(state.phase), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(phase, style = MaterialTheme.typography.labelLarge)
            }
            HudValue(stringResource(R.string.ar_hud_altitude), altitude)
            HudValue(stringResource(R.string.ar_hud_azimuth), azimuth)
        }
    }
}

@Composable
private fun HudValue(label: String, value: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.width(4.dp))
        Text(value, style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Where the sun is relative to the camera, in words. Reads the pose through derived state, so
 * only this line recomposes, and only when the rounded description changes.
 *
 * @param announce when true the line is a polite live region, so TalkBack reads it out.
 */
@Composable
fun SunDirectionLine(poses: PoseSource, sun: Direction, announce: Boolean, modifier: Modifier = Modifier) {
    val phrase by remember(poses, sun) { derivedStateOf { poses.pose?.let { SunGuidance.describe(it, sun.azimuth, sun.altitude) } } }
    val position = phrase?.let { stringResource(it.id, *it.args.toTypedArray()) } ?: stringResource(
        R.string.ar_sun_unposed,
        Format.degrees(sun.altitude, 0),
        Format.degrees(sun.azimuth, 0),
        Format.compass(sun.azimuth),
    )
    val text = if (sun.altitude < 0) stringResource(R.string.ar_sun_below_horizon, position) else position
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(HudBackground, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { if (announce) liveRegion = LiveRegionMode.Polite },
    )
}

/** Hints shown under the HUD: compass calibration, missing sensors and the pole readout. */
@Composable
fun ArHints(
    compassUnreliable: Boolean,
    sensorsMissing: Boolean,
    poleText: String?,
    onAlign: () -> Unit,
    onDismissCompass: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(compassUnreliable && !sensorsMissing, enter = fadeIn(), exit = fadeOut()) {
            CompassHint(onAlign, onDismissCompass)
        }
        if (sensorsMissing) HintChip(stringResource(R.string.ar_no_compass), live = false)
        if (poleText != null) HintChip(poleText, live = false, icon = true)
    }
}

/**
 * Android recalibrates the compass itself as the phone moves through a figure 8, but nearby metal
 * or electronics can keep it wrong, so the hint also offers aligning with the real sun.
 */
@Composable
private fun CompassHint(onAlign: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = Color(0xE6FFB547),
        contentColor = Color(0xFF2A1A00),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.testTag("ar_compass_hint").semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.ar_compass_hint),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
            )
            TextButton(onClick = onAlign, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.ar_align), color = Color(0xFF2A1A00), fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onDismiss) {
                Icon(AppIcons.Close, contentDescription = stringResource(R.string.ar_hide_compass_hint), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun HintChip(text: String, live: Boolean, icon: Boolean = false) {
    Surface(
        color = if (live) Color(0xE6FFB547) else HudBackground,
        contentColor = if (live) Color(0xFF2A1A00) else Color.White,
        shape = RoundedCornerShape(50),
        modifier = Modifier.semantics { if (live) liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon) {
                Icon(AppIcons.Pole, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
