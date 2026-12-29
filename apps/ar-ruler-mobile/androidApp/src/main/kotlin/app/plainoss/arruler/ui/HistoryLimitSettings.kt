package app.plainoss.arruler.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.plainoss.arruler.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.plainoss.arruler.platform.MeasurementStore

@Composable
internal fun HistoryLimitSettings(limit: Int, count: Int, needsChoice: Boolean, onSelect: (Int) -> Unit) {
    Text(stringResource(R.string.settings_history_limit), style = MaterialTheme.typography.titleMedium)
    Text(if (needsChoice) pluralStringResource(R.plurals.settings_history_limit_choose, count, count.toString())
        else pluralStringResource(R.plurals.settings_history_limit_body, limit, limit.toString()),
        color = Muted)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MeasurementStore.HISTORY_LIMITS.forEach { candidate ->
            FilterChip(selected = !needsChoice && limit == candidate,
                onClick = { onSelect(candidate) }, label = { Text("$candidate") })
        }
    }
}
