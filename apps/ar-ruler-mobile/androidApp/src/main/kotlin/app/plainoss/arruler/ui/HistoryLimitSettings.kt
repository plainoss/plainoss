package app.plainoss.arruler.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.plainoss.arruler.R
import app.plainoss.arruler.core.HistoryLimit

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryLimitSettings(
    limit: Int,
    count: Int,
    needsChoice: Boolean,
    pendingLimit: Int? = null,
    saving: Boolean = false,
    onSelect: (Int) -> Unit,
    onConfirmTrim: () -> Unit = {},
    onDismissTrim: () -> Unit = {},
) {
    Text(stringResource(R.string.settings_history_limit), style = MaterialTheme.typography.titleMedium)
    Text(
        if (needsChoice) pluralStringResource(R.plurals.settings_history_limit_choose, count, count.toString())
        else pluralStringResource(R.plurals.settings_history_limit_body, limit, limit.toString()),
        color = Muted,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
    )
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HistoryLimit.CHOICES.forEach { candidate ->
            FilterChip(
                selected = !needsChoice && limit == candidate,
                onClick = { onSelect(candidate) },
                label = {
                    Text(
                        "$candidate",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    )
                },
            )
        }
    }
    if (pendingLimit != null) {
        val deleted = (count - pendingLimit).coerceAtLeast(0)
        Surface(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    pluralStringResource(R.plurals.settings_limit_confirm_title, pendingLimit, pendingLimit.toString()),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                )
                Text(
                    pluralStringResource(R.plurals.settings_limit_confirm_body, deleted, deleted.toString()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = Muted,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        enabled = !saving,
                        onClick = onConfirmTrim,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.settings_limit_confirm_action)) }
                    TextButton(onClick = onDismissTrim) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
            }
        }
    }
}
