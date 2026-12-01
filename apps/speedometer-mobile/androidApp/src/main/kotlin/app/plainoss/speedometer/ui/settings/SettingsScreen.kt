package app.plainoss.speedometer.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.BuildConfig
import app.plainoss.speedometer.R
import app.plainoss.speedometer.SpeedUi
import app.plainoss.speedometer.SpeedUiActions
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.components.SwitchRow
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

/** Units, display and driving options, and the privacy note. */
@Composable
fun SettingsScreen(ui: SpeedUi, actions: SpeedUiActions, onBack: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val app = ui.app
    val speed = ui.speed.settings
    ScreenScaffold(title = stringResource(R.string.settings_title), onBack = onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
            Section(stringResource(R.string.settings_display))
            Text(stringResource(R.string.settings_units), color = colors.ink, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SpeedUnit.entries.forEach { unit ->
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .selectable(selected = speed.unit == unit, role = Role.RadioButton) { actions.setUnit(unit) }
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = speed.unit == unit, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.amber))
                        Text(format.speedSymbol(unit), color = colors.ink, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
            SwitchRow(
                stringResource(R.string.settings_keep_screen_on),
                app.keepScreenOn,
                { on -> actions.updateSettings { it.copy(keepScreenOn = on) } },
                summary = stringResource(R.string.settings_keep_screen_on_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_true_black),
                app.trueBlack,
                { on -> actions.updateSettings { it.copy(trueBlack = on) } },
                summary = stringResource(R.string.settings_true_black_summary),
            )
            Section(stringResource(R.string.settings_driving))
            SwitchRow(
                stringResource(R.string.settings_auto_trip),
                speed.autoTrip,
                actions::setAutoTrip,
                summary = stringResource(R.string.settings_auto_trip_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_auto_pause),
                speed.autoPause,
                actions::setAutoPause,
                summary = stringResource(R.string.settings_auto_pause_summary),
            )
            SwitchRow(
                stringResource(R.string.settings_save_history),
                app.saveHistory,
                { on -> actions.updateSettings { it.copy(saveHistory = on) } },
                summary = stringResource(R.string.settings_save_history_summary),
            )
            Section(stringResource(R.string.settings_about))
            Text(stringResource(R.string.settings_privacy), color = colors.muted, fontSize = 14.sp)
            Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(),
        style = LabelStyle.copy(fontSize = 12.sp, letterSpacing = 1.4.sp),
        color = SpeedTheme.colors.amber,
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}
