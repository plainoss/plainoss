package app.plainoss.speedometer.ui.trip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.session.FinishedTrip
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.components.StatTile
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme

const val TRIP_SUMMARY_TAG = "trip_summary"

/**
 * After a trip: distance, duration, average and max, then Save or Discard (with an in-screen
 * confirm). A trip that was already saved offers Done and Discard.
 */
@Composable
fun TripSummaryScreen(
    finished: FinishedTrip,
    unit: SpeedUnit,
    saveHistory: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val trip = finished.summary
    var confirm by rememberSaveable { mutableStateOf(false) }
    // Leaving the summary keeps the trip when history is on, like the prototype.
    val back = if (finished.savedId != null || !saveHistory) onDone else onSave
    BackHandler(onBack = back)
    ScreenScaffold(
        title = stringResource(R.string.summary_title),
        onBack = back,
        modifier = Modifier.testTag(TRIP_SUMMARY_TAG),
        subtitle = if (finished.savedId != null) stringResource(R.string.summary_saved) else null,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    stringResource(R.string.summary_distance),
                    format.distanceNumber(trip.distanceM, unit.distanceUnit),
                    Modifier.weight(1f),
                    unit = format.distanceSymbol(unit.distanceUnit),
                )
                StatTile(stringResource(R.string.summary_duration), format.duration(trip.durationMs), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    stringResource(R.string.summary_average),
                    trip.avgMps?.let { format.int(unit.display(it)) } ?: SpeedFormat.BLANK,
                    Modifier.weight(1f),
                    unit = format.speedSymbol(unit),
                )
                StatTile(stringResource(R.string.summary_max), format.int(unit.display(trip.maxMps)), Modifier.weight(1f), unit = format.speedSymbol(unit))
            }
        }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (confirm) {
                Text(stringResource(R.string.summary_discard_confirm), color = colors.ink, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { confirm = false }, Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text(stringResource(R.string.action_cancel), color = colors.ink)
                    }
                    Button(
                        onClick = onDiscard,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.red, contentColor = colors.onRed),
                    ) { Text(stringResource(R.string.summary_discard)) }
                }
            } else {
                val primary = if (finished.savedId == null && saveHistory) R.string.summary_save else R.string.action_done
                Button(
                    onClick = if (finished.savedId == null && saveHistory) onSave else onDone,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.amber, contentColor = colors.onAmber),
                ) { Text(stringResource(primary), style = LabelStyle.copy(fontSize = 16.sp)) }
                OutlinedButton(onClick = { confirm = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.summary_discard), color = colors.ink)
                }
            }
        }
    }
}
