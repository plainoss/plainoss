package app.plainoss.speedometer.ui.trip

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.SpeedTheme
import java.text.SimpleDateFormat
import java.util.Date

/** Saved trips, newest first, each deletable. */
@Composable
fun HistoryScreen(
    trips: List<StoredTrip>?,
    unit: SpeedUnit,
    onRefresh: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    LaunchedEffect(Unit) { onRefresh() }
    val dateFormat = SimpleDateFormat(DateFormat.getBestDateTimePattern(format.locale, "EEEdMMMHHmm"), format.locale)
    ScreenScaffold(
        title = stringResource(R.string.history_title),
        subtitle = stringResource(R.string.history_subtitle),
        onBack = onBack,
    ) {
        if (trips != null && trips.isEmpty()) {
            Text(stringResource(R.string.history_empty), color = colors.muted, modifier = Modifier.padding(18.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(trips.orEmpty(), key = { it.id }) { trip ->
                val s = trip.summary
                val date = dateFormat.format(Date(s.startEpochMs))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                        Text(date, color = colors.ink, fontSize = 15.sp)
                        Text(
                            stringResource(
                                R.string.history_row,
                                format.distance(s.distanceM, unit.distanceUnit),
                                format.duration(s.durationMs),
                                format.speedMps(s.maxMps, unit),
                            ),
                            color = colors.muted,
                            fontSize = 13.sp,
                        )
                    }
                    IconButton(onClick = { onDelete(trip.id) }) {
                        Icon(AppIcons.Delete, stringResource(R.string.history_delete, date), tint = colors.muted)
                    }
                }
                HorizontalDivider(color = colors.line)
            }
        }
    }
}
