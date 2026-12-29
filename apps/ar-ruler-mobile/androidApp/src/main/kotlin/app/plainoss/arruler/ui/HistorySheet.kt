package app.plainoss.arruler.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.plainoss.arruler.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.core.*

@Composable
internal fun HistorySheet(
    records: List<MeasurementRecord>,
    limit: Int?,
    onRename: (String, String) -> Unit,
    copy: (String) -> Unit,
    share: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
    sharePhoto: (MeasurementRecord) -> Unit = {},
) {
    var renaming by remember { mutableStateOf<MeasurementRecord?>(null) }
    var name by remember { mutableStateOf("") }
    var viewing by remember { mutableStateOf<String?>(null) }
    records.firstOrNull { it.id == viewing }?.let { record ->
        HistoryPhotoDialog(record, onShare = { sharePhoto(record) }) { viewing = null }
    }
    renaming?.let { record ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.history_rename_title)) },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it.take(80) },
                    label = { Text(stringResource(R.string.history_rename_label)) }, singleLine = true)
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    onRename(record.id, name.trim())
                    renaming = null
                }) { Text(stringResource(R.string.history_rename_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        SheetTitle(
            stringResource(R.string.history_title),
            if (limit == null) stringResource(R.string.history_subtitle_no_limit, records.size.toString())
            else stringResource(R.string.history_subtitle, records.size.toString(), limit.toString()),
        )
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
                    record.formatted.rtlIsolated(),
                    record.label,
                )
            }
            val recordText = { record: MeasurementRecord -> recordTexts.getValue(record.id) }
            // Lines of a list, not fragments of a sentence.
            val allText = { records.joinToString("\n", transform = recordText) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { share(allText()) }) { Text(stringResource(R.string.history_share_all)) }
                TextButton(onClick = { copy(allText()) }) { Text(stringResource(R.string.history_copy_all)) }
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error)
                }
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 520.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(records, key = { it.id }) { record ->
                    Surface(shape = RoundedCornerShape(20.dp), color = Ink) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(
                                        enabled = record.hasPhoto,
                                        onClickLabel = stringResource(R.string.history_open_photo),
                                        onClick = { viewing = record.id },
                                    )
                            ) {
                                HistoryPhoto(record)
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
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
                                    fontSize = 10.sp,
                                )
                            }
                            Text(
                                record.formatted,
                                color = Lime,
                                style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr),
                            )
                            Text(
                                pluralStringResource(
                                    R.plurals.history_record_summary,
                                    record.points.size,
                                    stringResource(record.mode.labelRes),
                                    record.points.size.toString(),
                                ),
                                color = Muted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            var menuExpanded by remember(record.id) { mutableStateOf(false) }
                            val moreDescription = stringResource(R.string.common_more_actions)
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (record.hasPhoto) {
                                    TextButton(onClick = { sharePhoto(record) }) {
                                        Text(stringResource(R.string.share_photo))
                                    }
                                } else {
                                    TextButton(onClick = { share(recordText(record)) }) {
                                        Text(stringResource(R.string.share_text))
                                    }
                                }
                                TextButton(onClick = { copy(record.formatted) }) {
                                    Text(stringResource(R.string.common_copy))
                                }
                                Spacer(Modifier.weight(1f))
                                Box {
                                    IconButton(
                                        onClick = { menuExpanded = true },
                                        modifier = Modifier.semantics { contentDescription = moreDescription },
                                    ) {
                                        Glyph("more_horiz", Modifier.size(20.dp), Muted)
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.history_rename)) },
                                            onClick = {
                                                menuExpanded = false
                                                renaming = record
                                                name = record.label
                                            },
                                        )
                                        if (record.hasPhoto) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.share_text)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    share(recordText(record))
                                                },
                                            )
                                        }
                                        val deleteDescription =
                                            stringResource(R.string.history_delete_description, record.formatted.rtlIsolated())
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    deleteDescription,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            leadingIcon = {
                                                Glyph(
                                                    "trash",
                                                    Modifier.size(18.dp),
                                                    MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onDelete(record.id)
                                            },
                                        )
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
