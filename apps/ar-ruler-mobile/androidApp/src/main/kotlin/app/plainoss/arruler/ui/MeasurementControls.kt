package app.plainoss.arruler.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.plainoss.arruler.R
import app.plainoss.arruler.core.*
import androidx.annotation.StringRes

@Composable
internal fun MetricCard(
    snapshot: MeasurementSnapshot,
    preview: MeasurementSnapshot,
    unit: DistanceUnit,
    angleUnit: AngleUnit,
    hasPreview: Boolean,
    tracking: Boolean,
    editing: Boolean,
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
    detailsMaxHeight: Dp = 240.dp,
) {
    val drawingArea = snapshot.mode == MeasurementMode.AREA && !snapshot.areaClosed
    val drawingDistance = snapshot.mode == MeasurementMode.DISTANCE && snapshot.points.size % 2 == 1
    val showPreview = hasPreview && (!snapshot.isReady || editing || drawingArea || drawingDistance)
    val modeLabel = stringResource(snapshot.mode.labelRes)
    val expandedState = stringResource(R.string.measure_details_expanded)
    val collapsedState = stringResource(R.string.measure_details_collapsed)
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel.copy(alpha = .8f),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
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
                    val isMultiDistanceSummary =
                        snapshot.mode == MeasurementMode.DISTANCE && !showPreview && snapshot.segments.size > 1
                    Text(
                        when {
                            snapshot.mode == MeasurementMode.DISTANCE && showPreview -> formatDistance(preview.value, unit)
                            isMultiDistanceSummary ->
                                snapshot.segments.size.let { count ->
                                    pluralStringResource(R.plurals.measure_distance_count, count, count.toString())
                                }
                            else -> (if (showPreview) preview else snapshot).formatted(unit, angleUnit)
                        },
                        style =
                            if (isMultiDistanceSummary) LocalTextStyle.current
                            else LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (tracking) Lime else Muted,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        maxLines = 1,
                    )
                }
                FilledTonalButton(
                    onClick = if (drawingArea) closeArea else save,
                    enabled =
                        (if (drawingArea) snapshot.canCloseArea else snapshot.canSave) &&
                            tracking &&
                            !editing,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(stringResource(if (drawingArea) R.string.measure_close_area else R.string.measure_save))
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
                Modifier.heightIn(max = detailsMaxHeight).verticalScroll(rememberScrollState())
            ) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Muted.copy(alpha = .2f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(
                            R.plurals.measure_point_count,
                            snapshot.points.size,
                            snapshot.points.size.toString(),
                        ),
                        fontSize = 12.sp,
                        color = Muted,
                        modifier = Modifier.weight(1f),
                    )
                    val copyDescription = stringResource(R.string.measure_copy_description)
                    TextButton(
                        onClick = copy,
                        enabled = snapshot.canSave && !editing,
                        modifier = Modifier.semantics { contentDescription = copyDescription },
                    ) {
                        Glyph(
                            "copy",
                            Modifier.size(18.dp),
                            if (snapshot.canSave && !editing) Lime else Muted.copy(alpha = .35f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.common_copy),
                            color = if (snapshot.canSave && !editing) Lime else Muted.copy(alpha = .35f),
                        )
                    }
                }
                if (snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed) {
                    Text(stringResource(R.string.measure_area_closed_detail), fontSize = 12.sp, color = Muted)
                } else if (hasPreview && snapshot.isReady && !editing) {
                    Text(
                        stringResource(R.string.measure_with_next_point, preview.formatted(unit, angleUnit).rtlIsolated()),
                        fontSize = 12.sp,
                        color = Muted,
                    )
                }
                if (snapshot.mode == MeasurementMode.AREA && snapshot.points.size >= 3) {
                    Text(
                        stringResource(
                            if (snapshot.areaClosed) R.string.measure_perimeter
                            else R.string.measure_perimeter_placed,
                            formatDistance(snapshot.perimeter, unit).rtlIsolated(),
                        ),
                        fontSize = 12.sp,
                        color = Muted,
                    )
                } else if (snapshot.mode == MeasurementMode.PATH && snapshot.points.size >= 2) {
                    Text(
                        pluralStringResource(
                            R.plurals.measure_segment_count,
                            snapshot.points.size - 1,
                            (snapshot.points.size - 1).toString(),
                        ),
                        fontSize = 12.sp,
                        color = Muted,
                    )
                } else if (snapshot.mode == MeasurementMode.ANGLE) {
                    Text(stringResource(R.string.measure_angle_vertex_hint), fontSize = 12.sp, color = Muted)
                }
                snapshot.segments.forEach { segment ->
                    Text(stringResource(R.string.measure_segment_row, "${segment.startIndex + 1}",
                        "${segment.endIndex + 1}", formatDistance(segment.length, unit).rtlIsolated()),
                        fontSize = 12.sp, color = Muted)
                }
                if (snapshot.points.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.measure_move_point_label), fontSize = 12.sp, color = Muted)
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            snapshot.points.indices.forEach { index ->
                                val chipDescription =
                                    stringResource(R.string.measure_move_point_description, "${index + 1}")
                                FilterChip(
                                    selected = selectedPoint == index,
                                    onClick = { selectPoint(index) },
                                    label = { Text("${index + 1}") },
                                    modifier =
                                        Modifier.semantics {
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
}

@Composable
internal fun ModeSelector(mode: MeasurementMode, onSelect: (MeasurementMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(Panel.copy(alpha = .35f)).padding(4.dp)
    ) {
        MeasurementMode.entries.forEach { candidate ->
            Box(
                Modifier.weight(1f)
                    .clip(CircleShape)
                    .background(if (candidate == mode) Lime.copy(alpha = .2f) else Color.Transparent)
                    .semantics { selected = candidate == mode }
                    .clickable(role = Role.RadioButton) { onSelect(candidate) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(candidate.labelRes),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (candidate == mode) Lime else Muted,
                    maxLines = 1,
                    softWrap = false,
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
            Text(
                stringResource(
                    if (snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed) R.string.measure_reopen
                    else R.string.measure_undo
                ),
                fontSize = 11.sp,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(
            onClick = add,
            enabled = canAdd,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = if (editing) 16.dp else 0.dp),
            modifier =
                Modifier.widthIn(min = 64.dp)
                    .height(64.dp)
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
            Text(
                stringResource(R.string.measure_clear),
                fontSize = 11.sp,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SmallAction(description: String, icon: String, onClick: () -> Unit) {
    IconButton(
        onClick,
        modifier =
            Modifier.background(Panel.copy(alpha = .88f), CircleShape).semantics {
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
internal fun MeasurementUnitsSheet(
    unit: DistanceUnit,
    angleUnit: AngleUnit,
    mode: MeasurementMode,
    onSelect: (DistanceUnit) -> Unit,
    onSelectAngleUnit: (AngleUnit) -> Unit,
) {
    val angleSection: @Composable () -> Unit = {
        Text(
            stringResource(R.string.settings_angle_units),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
        AngleUnit.entries.forEach { candidate ->
            ListItem(
                headlineContent = {
                    Text(
                        stringResource(
                            if (candidate == AngleUnit.DEGREES) R.string.unit_degrees
                            else R.string.unit_radians
                        )
                    )
                },
                supportingContent = { Text(candidate.symbol) },
                leadingContent = { RadioButton(selected = candidate == angleUnit, onClick = null) },
                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .semantics { selected = candidate == angleUnit }
                    .clickable(role = Role.RadioButton) { onSelectAngleUnit(candidate) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
    val distanceSection: @Composable () -> Unit = {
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
    Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
        SheetTitle(stringResource(R.string.unit_sheet_title), stringResource(R.string.unit_sheet_subtitle))
        if (mode == MeasurementMode.ANGLE) {
            angleSection()
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Muted.copy(alpha = .2f))
            distanceSection()
        } else {
            distanceSection()
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Muted.copy(alpha = .2f))
            angleSection()
        }
    }
}

internal val DistanceUnit.nameRes: Int
    get() =
        when (this) {
            DistanceUnit.METERS -> R.string.unit_meters
            DistanceUnit.CENTIMETERS -> R.string.unit_centimeters
            DistanceUnit.MILLIMETERS -> R.string.unit_millimeters
            DistanceUnit.INCHES -> R.string.unit_inches
            DistanceUnit.FEET -> R.string.unit_feet
            DistanceUnit.YARDS -> R.string.unit_yards
        }

/** Localized mode name; the shared module's English label is not shown in the UI. */
val MeasurementMode.labelRes: Int
    get() =
        when (this) {
            MeasurementMode.DISTANCE -> R.string.mode_distance
            MeasurementMode.PATH -> R.string.mode_path
            MeasurementMode.AREA -> R.string.mode_area
            MeasurementMode.ANGLE -> R.string.mode_angle
        }

@Composable
internal fun String.rtlIsolated(): String =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u2066$this\u2069" else this
