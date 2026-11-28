package app.plainoss.suntracker.ui.ar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.R
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.components.DateBar
import app.plainoss.suntracker.ui.components.TimeRibbon
import app.plainoss.suntracker.ui.components.minuteOfDay
import app.plainoss.suntracker.ui.theme.PhaseColors

/**
 * Find sun, Pole shadow and Align above the app's time ribbon and date bar. In [compact] mode
 * (landscape) the actions share the date bar's row so the camera keeps most of the height.
 */
@Composable
fun ArControls(
    ui: AppUiState,
    actions: SunUiActions,
    poleOn: Boolean,
    aligned: Boolean,
    compact: Boolean,
    onTogglePole: () -> Unit,
    onFindSun: () -> Unit,
    onAlign: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons: @Composable () -> Unit = {
        Button(
            onClick = onFindSun,
            colors = ButtonDefaults.buttonColors(containerColor = PhaseColors.Sun, contentColor = Color(0xFF2A1A00)),
            modifier = Modifier.heightIn(min = 48.dp).testTag("ar_find_sun"),
        ) {
            Icon(AppIcons.Sun, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ar_find_sun))
        }
        ArChip(stringResource(R.string.ar_pole_shadow), AppIcons.Pole, selected = poleOn, onClick = onTogglePole, tag = "ar_shadow_toggle")
        ArChip(stringResource(if (aligned) R.string.ar_aligned else R.string.ar_align), AppIcons.Compass, selected = aligned, onClick = onAlign, tag = "ar_align")
    }
    Column(modifier.fillMaxWidth()) {
        if (!compact) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { buttons() }
        }
        Surface(color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
            Column(Modifier.padding(top = 8.dp)) {
                TimeRibbon(ui.sun, actions::scrubTo, Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DateBar(
                        date = ui.sun.date,
                        showNow = !ui.sun.followNow,
                        onSelectDate = actions::selectDate,
                        onNow = actions::backToNow,
                        contentColor = Color.White,
                        place = ui.sun.place,
                        selectedMinute = minuteOfDay(ui.sun),
                        modifier = Modifier.weight(1f),
                    )
                    if (compact) {
                        Row(
                            Modifier.padding(start = 8.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { buttons() }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit, tag: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Black.copy(alpha = 0.5f),
            labelColor = Color.White,
            iconColor = Color.White,
            selectedContainerColor = Color.White,
            selectedLabelColor = Color.Black,
            selectedLeadingIconColor = Color.Black,
        ),
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
    )
}
