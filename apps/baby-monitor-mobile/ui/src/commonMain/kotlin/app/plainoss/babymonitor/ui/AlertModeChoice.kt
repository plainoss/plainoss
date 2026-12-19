package app.plainoss.babymonitor.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.plainoss.babymonitor.protocol.AlertMode
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * "Alert me for": the three [AlertMode]s as a choice list, each saying in a line what wakes the parent. Read
 * half-asleep, a sentence beats a slider position.
 */
@Composable
fun AlertModeChoice(mode: AlertMode, onPick: (AlertMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Small(stringResource(Res.string.alert_me_for))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AlertMode.entries.forEach { m -> ModeOption(m, m == mode) { onPick(m) } }
        }
    }
}

@Composable
private fun ModeOption(mode: AlertMode, selected: Boolean, onClick: () -> Unit) {
    val c = Bm.c
    val edge by animateColorAsState(if (selected) c.accent else Color.Transparent)
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.5.dp, edge, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioDot(selected, Modifier.padding(top = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(alertModeName(mode)), style = MaterialTheme.typography.titleSmall, color = c.fg)
            Small(stringResource(alertModeDescription(mode)))
        }
    }
}

@Composable
private fun RadioDot(on: Boolean, modifier: Modifier = Modifier) {
    val ring by animateColorAsState(if (on) Bm.c.accent else Bm.c.muted)
    Box(modifier.size(20.dp).clip(CircleShape).border(2.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(Bm.c.accent))
    }
}

/** "Crying", "Baby sounds", "Any sound". */
fun alertModeName(mode: AlertMode): StringResource = when (mode) {
    AlertMode.CRYING -> Res.string.am_crying
    AlertMode.BABY_SOUNDS -> Res.string.am_baby
    AlertMode.ANY_SOUND -> Res.string.am_sound
}

private fun alertModeDescription(mode: AlertMode): StringResource = when (mode) {
    AlertMode.CRYING -> Res.string.am_crying_body
    AlertMode.BABY_SOUNDS -> Res.string.am_baby_body
    AlertMode.ANY_SOUND -> Res.string.am_sound_body
}
