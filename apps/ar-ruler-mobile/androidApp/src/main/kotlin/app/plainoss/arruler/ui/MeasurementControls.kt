package app.plainoss.arruler.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.R
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementSnapshot
import app.plainoss.arruler.core.formatDistance

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MetricCard(
    snapshot: MeasurementSnapshot,
    preview: MeasurementSnapshot,
    unit: DistanceUnit,
    angleUnit: AngleUnit,
    hasPreview: Boolean,
    tracking: Boolean,
    editing: Boolean,
    saving: Boolean = false,
    reducedMotion: Boolean = false,
    copy: () -> Unit,
    save: () -> Unit,
    closeArea: () -> Unit,
    modifier: Modifier = Modifier,
    notice: String? = null,
    selectedPoint: Int? = null,
    practice: Boolean = false,
    selectPoint: (Int) -> Unit,
    cancelMove: () -> Unit,
    expanded: Boolean,
    toggleExpanded: () -> Unit,
    onModeChange: (MeasurementMode) -> Unit,
    guidance: String? = null,
    detailsMaxHeight: Dp = 280.dp,
) {
    val drawingArea = snapshot.mode == MeasurementMode.AREA && !snapshot.areaClosed
    val drawingDistance = snapshot.mode == MeasurementMode.DISTANCE && snapshot.points.size % 2 == 1
    val showPreview = hasPreview && (!snapshot.isReady || editing || drawingArea || drawingDistance)
    val modeLabel = stringResource(snapshot.mode.labelRes)
    val expandedState = stringResource(R.string.measure_details_expanded)
    val collapsedState = stringResource(R.string.measure_details_collapsed)
    val tnumCaption = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel.copy(alpha = .94f),
    ) {
        Column(
            Modifier
                .then(if (reducedMotion) Modifier else Modifier.animateContentSize())
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { stateDescription = if (expanded) expandedState else collapsedState }
                        .clickable(
                            role = Role.Button,
                            onClickLabel =
                                if (expanded) stringResource(R.string.measure_details_collapse)
                                else stringResource(R.string.measure_details_expand),
                            onClick = toggleExpanded,
                        )
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 2.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    val heading = when {
                        showPreview -> stringResource(R.string.measure_header_preview, modeLabel)
                        snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed ->
                            stringResource(R.string.measure_header_area_closed)
                        drawingArea -> stringResource(R.string.measure_header_area_drawing)
                        snapshot.mode == MeasurementMode.PATH ->
                            stringResource(R.string.measure_header_path_total)
                        else -> modeLabel
                    }
                    Text(
                        stringResource(
                            if (expanded) R.string.measure_header_expanded
                            else R.string.measure_header_collapsed,
                            heading,
                        ),
                        fontSize = 12.sp,
                        color = Muted,
                    )
                    Text(
                        when {
                            snapshot.mode == MeasurementMode.DISTANCE && showPreview -> formatDistance(preview.value, unit)
                            snapshot.mode == MeasurementMode.DISTANCE && snapshot.segments.size > 1 ->
                                snapshot.segments.size.let { count ->
                                    pluralStringResource(R.plurals.measure_distance_count, count, count.toString())
                                }
                            else -> (if (showPreview) preview else snapshot).formatted(unit, angleUnit)
                        },
                        style = TextStyle(
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (tracking) Lime else Muted,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        maxLines = 1,
                    )
                }
                FilledTonalButton(
                    onClick = if (drawingArea) closeArea else save,
                    enabled =
                        !saving &&
                            (if (drawingArea) snapshot.canCloseArea else snapshot.canSave) &&
                            tracking &&
                            !editing,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Lime)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.measure_saving))
                    } else {
                        Text(stringResource(if (drawingArea) R.string.measure_close_area else R.string.measure_save))
                    }
                }
            }
            val hint = notice ?: when {
                editing ->
                    if (practice) stringResource(R.string.dev_practice_move, "${selectedPoint!! + 1}")
                    else stringResource(R.string.measure_hint_move)
                drawingArea ->
                    if (snapshot.canCloseArea) stringResource(R.string.measure_hint_close_area)
                    else stringResource(R.string.measure_hint_area_min)
                else -> guidance
            }
            if (hint != null || editing) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (hint != null)
                        Text(
                            hint,
                            fontSize = 12.sp,
                            color = Muted,
                            modifier = Modifier.weight(1f),
                        )
                    if (editing) TextButton(onClick = cancelMove) { Text(stringResource(R.string.common_cancel)) }
                }
            }
            Spacer(Modifier.height(6.dp))
            ModeSelector(snapshot.mode, onModeChange)
            if (expanded) Column(
                Modifier.heightIn(max = detailsMaxHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Muted.copy(alpha = .2f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(
                            R.plurals.measure_point_count,
                            snapshot.points.size,
                            snapshot.points.size.toString(),
                        ),
                        style = tnumCaption,
                        color = Muted,
                        modifier = Modifier.weight(1f),
                    )
                    val copyDescription = stringResource(R.string.measure_copy_description)
                    TextButton(
                        onClick = copy,
                        enabled = snapshot.canSave && !editing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.semantics { contentDescription = copyDescription },
                    ) {
                        Glyph(
                            "copy",
                            Modifier.size(18.dp),
                            if (snapshot.canSave && !editing) Muted else Muted.copy(alpha = .3f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.common_copy))
                    }
                }
                if (snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed) {
                    Text(stringResource(R.string.measure_area_closed_detail), fontSize = 12.sp, color = Muted)
                } else if (hasPreview && snapshot.isReady && !editing) {
                    Text(
                        stringResource(R.string.measure_with_next_point, preview.formatted(unit, angleUnit)),
                        style = tnumCaption,
                        color = Muted,
                    )
                }
                if (snapshot.mode == MeasurementMode.AREA && snapshot.points.size >= 3) {
                    Text(
                        stringResource(
                            if (snapshot.areaClosed) R.string.measure_perimeter
                            else R.string.measure_perimeter_placed,
                            formatDistance(snapshot.perimeter, unit),
                        ),
                        style = tnumCaption,
                        color = Muted,
                    )
                } else if (snapshot.mode == MeasurementMode.PATH && snapshot.points.size >= 2) {
                    Text(
                        pluralStringResource(
                            R.plurals.measure_segment_count,
                            snapshot.points.size - 1,
                            (snapshot.points.size - 1).toString(),
                        ),
                        style = tnumCaption,
                        color = Muted,
                    )
                } else if (snapshot.mode == MeasurementMode.ANGLE) {
                    Text(stringResource(R.string.measure_angle_vertex_hint), fontSize = 12.sp, color = Muted)
                }
                snapshot.segments.forEach { segment ->
                    Text(
                        stringResource(
                            R.string.measure_segment_row,
                            "${segment.startIndex + 1}",
                            "${segment.endIndex + 1}",
                            formatDistance(segment.length, unit),
                        ),
                        style = tnumCaption,
                        color = Muted,
                    )
                }
                if (snapshot.points.isNotEmpty()) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.measure_move_point_label),
                            fontSize = 12.sp,
                            color = Muted,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        snapshot.points.indices.forEach { index ->
                            val chipDescription =
                                stringResource(R.string.measure_move_point_description, "${index + 1}")
                            FilterChip(
                                selected = selectedPoint == index,
                                onClick = { selectPoint(index) },
                                label = {
                                    Text(
                                        "${index + 1}",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFeatureSettings = "tnum",
                                        ),
                                    )
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = chipDescription
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModeSelector(mode: MeasurementMode, onSelect: (MeasurementMode) -> Unit) {
    val wrapRows = LocalDensity.current.fontScale >= 1.35f
    FlowRow(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
        maxItemsInEachRow = if (wrapRows) 2 else 4,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MeasurementMode.entries.forEach { candidate ->
            Box(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (candidate == mode) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent,
                    )
                    .semantics { selected = candidate == mode }
                    .clickable(role = Role.RadioButton) { onSelect(candidate) }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(candidate.labelRes),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (candidate == mode) Lime else Muted,
                    maxLines = if (wrapRows) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun CaptureRow(
    snapshot: MeasurementSnapshot,
    canAdd: Boolean,
    practice: Boolean,
    add: () -> Unit,
    undo: () -> Unit,
    clear: () -> Unit,
    editing: Boolean = false,
) {
    val undoDescription =
        stringResource(
            if (snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed) R.string.measure_reopen_area
            else R.string.measure_undo_description
        )
    val addDescription =
        stringResource(
            if (editing) R.string.measure_move_to_target
            else if (snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed)
                R.string.measure_new_area_at_target
            else if (practice) R.string.dev_practice_place_at_target
            else R.string.measure_place_at_target
        )
    val clearDescription = stringResource(R.string.measure_clear_description)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledTonalIconButton(
                onClick = undo,
                enabled = snapshot.points.isNotEmpty(),
                modifier =
                    Modifier.size(48.dp).semantics { contentDescription = undoDescription },
            ) {
                Glyph("undo", Modifier.size(22.dp), Muted)
            }
            Text(stringResource(R.string.measure_undo), fontSize = 11.sp, color = Muted)
        }
        Button(
            onClick = add,
            enabled = canAdd,
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp),
            modifier =
                Modifier.size(64.dp)
                    .semantics { contentDescription = addDescription }
                    .border(2.dp, if (canAdd) Lime else Muted.copy(alpha = .4f), CircleShape)
                    .padding(5.dp),
        ) {
            if (editing) Text(stringResource(R.string.measure_move), color = if (canAdd) Ink else Muted, fontSize = 14.sp)
            else Glyph("plus", Modifier.size(28.dp), if (canAdd) Ink else Muted)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledTonalIconButton(
                onClick = clear,
                enabled = snapshot.points.isNotEmpty(),
                modifier =
                    Modifier.size(48.dp).semantics { contentDescription = clearDescription },
            ) {
                Glyph("clear", Modifier.size(22.dp), Muted)
            }
            Text(stringResource(R.string.measure_clear), fontSize = 11.sp, color = Muted)
        }
    }
}

@Composable
internal fun SmallAction(description: String, icon: String, onClick: () -> Unit) {
    IconButton(
        onClick,
        modifier =
            Modifier.background(Panel.copy(alpha = .94f), CircleShape).semantics {
                contentDescription = description
            },
    ) {
        Glyph(icon, Modifier.size(21.dp), Color.White)
    }
}

@Composable
internal fun SheetTitle(title: String, subtitle: String) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Text(subtitle, color = Muted, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
}

@Composable
internal fun MeasurementUnitsSheet(unit: DistanceUnit, onSelect: (DistanceUnit) -> Unit) {
    Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
        SheetTitle(stringResource(R.string.unit_sheet_title), stringResource(R.string.unit_sheet_subtitle))
        DistanceUnit.entries.forEach { candidate ->
            ListItem(
                headlineContent = { Text(stringResource(candidate.nameRes)) },
                supportingContent = { Text(candidate.symbol) },
                leadingContent = { RadioButton(selected = candidate == unit, onClick = null) },
                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .semantics { selected = candidate == unit }
                    .clickable(role = Role.RadioButton) { onSelect(candidate) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
}
