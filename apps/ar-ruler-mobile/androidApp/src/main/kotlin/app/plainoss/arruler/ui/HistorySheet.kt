package app.plainoss.arruler.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.R
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistorySheet(
    records: List<MeasurementRecord>,
    limit: Int?,
    confirmingClear: Boolean = false,
    photoShareError: Boolean = false,
    onRename: (String, String) -> Unit,
    copy: (String) -> Unit,
    share: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
    onConfirmClear: () -> Unit = {},
    onDismissClear: () -> Unit = {},
    onDismissPhotoShareError: () -> Unit = {},
    sharePhoto: (MeasurementRecord) -> Unit = {},
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var viewingId by remember { mutableStateOf<String?>(null) }
    val widthClass = rememberWindowWidthClass()
    val maxContentWidth = if (widthClass == WindowWidthClass.Compact) 600.dp else 640.dp

    val viewingRecord = records.firstOrNull { it.id == viewingId }
    BackHandler(viewingRecord != null) { viewingId = null }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        if (viewingRecord != null) {
            Column(
                Modifier.fillMaxWidth()
                    .widthIn(max = maxContentWidth)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { viewingId = null }) {
                        Text(stringResource(R.string.history_close_photo))
                    }
                    TextButton(onClick = { sharePhoto(viewingRecord) }) {
                        Text(stringResource(R.string.share_photo))
                    }
                }
                Text(viewingRecord.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(
                        R.string.history_photo_subtitle,
                        stringResource(viewingRecord.mode.labelRes),
                        viewingRecord.formatted,
                    ),
                    color = Lime,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                )
                HistoryPhoto(viewingRecord, enlarged = true)
            }
            return@Box
        }

        Column(Modifier.fillMaxWidth().widthIn(max = maxContentWidth).padding(horizontal = 24.dp)) {
            SheetTitle(
                stringResource(R.string.history_title),
                if (limit == null) stringResource(R.string.history_subtitle_no_limit, records.size.toString())
                else stringResource(R.string.history_subtitle, records.size.toString(), limit.toString()),
            )
            if (photoShareError) {
                Surface(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Panel,
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.share_photo_error_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.share_photo_error_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                        TextButton(onClick = onDismissPhotoShareError) {
                            Text(stringResource(R.string.common_ok))
                        }
                    }
                }
            }
            if (records.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    RulerMark(Modifier.size(48.dp), Lime)
                    Text(
                        stringResource(R.string.history_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                    Text(
                        stringResource(R.string.history_empty_body),
                        color = Muted,
                        modifier = Modifier.padding(top = 8.dp, bottom = 32.dp),
                    )
                }
            } else {
                // Resolved in composition, so sharing needs no string lookups.
                val recordTexts = records.associate { record ->
                    record.id to stringResource(
                        R.string.share_record_text,
                        stringResource(record.mode.labelRes),
                        record.formatted,
                        record.label,
                    )
                }
                val recordText = { record: MeasurementRecord -> recordTexts.getValue(record.id) }
                // Lines of a list, not fragments of a sentence.
                val allText = { records.joinToString("\n", transform = recordText) }
                if (confirmingClear) {
                    Surface(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = Panel,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.history_clear_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                pluralStringResource(
                                    R.plurals.history_clear_body,
                                    records.size,
                                    records.size.toString(),
                                ),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = Muted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(
                                    onClick = onConfirmClear,
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error,
                                    ),
                                ) { Text(stringResource(R.string.history_clear)) }
                                TextButton(onClick = onDismissClear) {
                                    Text(stringResource(R.string.common_cancel))
                                }
                            }
                        }
                    }
                } else {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = { share(allText()) }) {
                            Text(stringResource(R.string.history_share_all))
                        }
                        TextButton(onClick = { copy(allText()) }) {
                            Text(stringResource(R.string.history_copy_all))
                        }
                        TextButton(onClick = onClear) {
                            Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(records, key = { it.id }) { record ->
                        // Elevated card surface (Panel) over darker sheet background (Ink).
                        Surface(shape = RoundedCornerShape(20.dp), color = Panel) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Box(
                                    Modifier.fillMaxWidth().clickable(
                                        enabled = record.hasPhoto,
                                        onClickLabel = stringResource(R.string.history_open_photo),
                                        onClick = { viewingId = record.id },
                                    )
                                ) {
                                    HistoryPhoto(record)
                                }
                                if (editingId == record.id) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OutlinedTextField(
                                            value = name,
                                            onValueChange = { name = it.take(80) },
                                            label = { Text(stringResource(R.string.history_rename_label)) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                enabled = name.isNotBlank(),
                                                onClick = {
                                                    onRename(record.id, name.trim())
                                                    editingId = null
                                                },
                                            ) { Text(stringResource(R.string.history_rename_save)) }
                                            TextButton(onClick = { editingId = null }) {
                                                Text(stringResource(R.string.common_cancel))
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            record.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            formatDateTime(record.timestamp),
                                            color = Muted,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 11.sp,
                                                fontFeatureSettings = "tnum",
                                            ),
                                        )
                                    }
                                }
                                Text(
                                    record.formatted,
                                    color = Lime,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            editingId = record.id
                                            name = record.label
                                        },
                                    ) {
                                        Text(stringResource(R.string.history_rename))
                                    }
                                    if (record.hasPhoto) {
                                        TextButton(onClick = { sharePhoto(record) }) {
                                            Text(stringResource(R.string.share_photo))
                                        }
                                    }
                                }
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        pluralStringResource(
                                            R.plurals.history_record_summary,
                                            record.points.size,
                                            stringResource(record.mode.labelRes),
                                            record.points.size.toString(),
                                        ),
                                        color = Muted,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { copy(record.formatted) }) {
                                            Text(stringResource(R.string.common_copy))
                                        }
                                        TextButton(onClick = { share(recordText(record)) }) {
                                            Text(stringResource(R.string.share_text))
                                        }
                                        val deleteDescription =
                                            stringResource(R.string.history_delete_description, record.formatted)
                                        IconButton(
                                            onClick = { onDelete(record.id) },
                                            modifier = Modifier.semantics {
                                                contentDescription = deleteDescription
                                            },
                                        ) {
                                            Glyph("clear", Modifier.size(18.dp), Muted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
