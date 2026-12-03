package app.plainoss.speedometer.ui.live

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.action_done
import app.plainoss.speedometer.resources.alert_chime
import app.plainoss.speedometer.resources.alert_chime_summary
import app.plainoss.speedometer.resources.alert_hint
import app.plainoss.speedometer.resources.alert_lower
import app.plainoss.speedometer.resources.alert_off
import app.plainoss.speedometer.resources.alert_raise
import app.plainoss.speedometer.resources.alert_ruler
import app.plainoss.speedometer.resources.alert_title
import app.plainoss.speedometer.resources.alert_vibrate
import app.plainoss.speedometer.resources.alert_vibrate_summary
import app.plainoss.speedometer.state.SpeedSettings
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.SwitchRow
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.format.uppercase
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

const val ALERT_SHEET_TAG = "alert_sheet"
const val ALERT_SWITCH_TAG = "alert_switch"
const val ALERT_VALUE_TAG = "alert_value"

/** Callbacks of the speed alert sheet; limits are whole units of the current unit. */
data class AlertSheetActions(
    val setLimit: (Int?) -> Unit,
    val stepLimit: (Int) -> Unit,
    val setVibrate: (Boolean) -> Unit,
    val setChime: (Boolean) -> Unit,
)

/** Long-press on the number: limit ruler with ± buttons, Vibrate and Chime, Off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertSheet(settings: SpeedSettings, actions: AlertSheetActions, onDismiss: () -> Unit) {
    val colors = SpeedTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.sheet,
        contentColor = colors.ink,
    ) {
        Column(
            Modifier
                .testTag(ALERT_SHEET_TAG)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AlertContent(settings, actions, onDismiss)
        }
    }
}

@Composable
private fun AlertContent(settings: SpeedSettings, actions: AlertSheetActions, onDismiss: () -> Unit) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val unit = settings.unit
    val limit = settings.limitInUnit
    val on = limit != null
    val title = stringResource(Res.string.alert_title)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = LabelStyle.copy(fontSize = 22.sp, letterSpacing = 0.sp), color = colors.ink, modifier = Modifier.weight(1f))
        Switch(
            checked = on,
            onCheckedChange = { if (it) actions.stepLimit(0) else actions.setLimit(null) },
            modifier = Modifier.testTag(ALERT_SWITCH_TAG).semantics { contentDescription = title },
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.amber,
                checkedThumbColor = colors.onAmber,
                checkedBorderColor = colors.amber,
                uncheckedTrackColor = colors.surface3,
                uncheckedThumbColor = colors.muted,
            ),
        )
    }
    Row(
        Modifier.fillMaxWidth().testTag(ALERT_VALUE_TAG).semantics(mergeDescendants = true) { },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = limit?.let(format::int) ?: stringResource(Res.string.alert_off),
            style = NumeralStyle.copy(fontSize = 64.sp, lineHeight = 64.sp),
            color = if (on) colors.ink else colors.muted,
        )
        if (on) {
            Text(
                text = " " + format.speedSymbol(unit).uppercase(format.locale),
                style = LabelStyle.copy(fontSize = 15.sp),
                color = colors.muted,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = { actions.stepLimit(-1) }, enabled = on) {
            Icon(AppIcons.Minus, stringResource(Res.string.alert_lower), tint = colors.ink)
        }
        RulerDial(
            value = limit ?: unit.defaultLimit,
            range = unit.limitRange,
            enabled = on,
            description = stringResource(Res.string.alert_ruler),
            stateText = if (limit != null) format.speed(limit, unit) else stringResource(Res.string.alert_off),
            onValueChange = { actions.setLimit(it) },
            modifier = Modifier.weight(1f).height(72.dp),
        )
        IconButton(onClick = { actions.stepLimit(1) }, enabled = on) {
            Icon(AppIcons.Plus, stringResource(Res.string.alert_raise), tint = colors.ink)
        }
    }
    Text(
        stringResource(Res.string.alert_hint),
        fontSize = 12.5.sp,
        color = colors.muted,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    SwitchRow(
        title = stringResource(Res.string.alert_vibrate),
        summary = stringResource(Res.string.alert_vibrate_summary),
        checked = settings.alertVibrate,
        onCheckedChange = actions.setVibrate,
    )
    SwitchRow(
        title = stringResource(Res.string.alert_chime),
        summary = stringResource(Res.string.alert_chime_summary),
        checked = settings.alertChime,
        onCheckedChange = actions.setChime,
    )
    Button(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.amber, contentColor = colors.onAmber),
    ) {
        Text(stringResource(Res.string.action_done), style = LabelStyle.copy(fontSize = 16.sp))
    }
}
