package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.i18n.longLabel
import app.plainoss.suntracker.i18n.shortLabel
import app.plainoss.suntracker.i18n.shortLabelWithYear
import app.plainoss.suntracker.ui.theme.TabularNumbers
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private const val DAY_MILLIS = 86_400_000L

/**
 * Previous day, the date, next day, and a Now chip that appears whenever the view is not
 * following the clock. With a [place], tapping the date opens a year strip right above the row:
 * drag along it to reach any day of the year, with that day's sun times shown live. Without a
 * place (or via "Exact date") it opens the calendar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateBar(
    date: LocalDate,
    showNow: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onNow: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    place: Place? = null,
    selectedMinute: Float = 720f,
    onYearStripHeightChange: (Int) -> Unit = {},
) {
    var picking by remember { mutableStateOf(false) }
    var stripOpen by rememberSaveable { mutableStateOf(false) }
    var stripYear by rememberSaveable { mutableIntStateOf(date.year) }
    var scrubbing by remember { mutableStateOf(false) }
    val iconColors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    val reducedMotion = rememberReducedMotion()
    // The strip follows the date into another year unless the user is paging years themselves.
    LaunchedEffect(date.year) { if (!scrubbing) stripYear = date.year }

    Column(modifier) {
        if (place != null) {
            // Measured through a plain box so its height drops to zero once the exit animation ends.
            Column(Modifier.onSizeChanged { onYearStripHeightChange(it.height) }) {
            AnimatedVisibility(
                visible = stripOpen,
                enter = if (reducedMotion) EnterTransition.None else expandVertically() + fadeIn(),
                exit = if (reducedMotion) ExitTransition.None else shrinkVertically() + fadeOut(),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    YearStripHeader(
                        year = stripYear,
                        contentColor = contentColor,
                        onYear = { delta ->
                            stripYear += delta
                            onSelectDate(date.plus(DatePeriod(years = delta)))
                        },
                        onExact = { picking = true },
                        onDone = { stripOpen = false },
                    )
                    Box {
                        YearStrip(
                            place = place,
                            year = stripYear,
                            selected = date,
                            selectedMinute = selectedMinute,
                            onSelect = onSelectDate,
                            onScrubbingChange = { scrubbing = it },
                            contentColor = contentColor,
                        )
                        if (scrubbing) ScrubBubble(date, place, Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
                    }
                }
            }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LeftToRight {
            Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSelectDate(date.minus(DatePeriod(days = 1))) }, colors = iconColors) {
                Icon(AppIcons.ChevronLeft, contentDescription = stringResource(R.string.date_previous_day))
            }
            val dateDescription = stringResource(
                when {
                    place == null -> R.string.date_button_choose
                    stripOpen -> R.string.date_button_hide_year
                    else -> R.string.date_button_show_year
                },
                date.longLabel(),
            )
            TextButton(
                onClick = { if (place != null) stripOpen = !stripOpen else picking = true },
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = contentColor),
                modifier = Modifier.testTag("date_button").semantics { contentDescription = dateDescription },
            ) {
                Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(date.shortLabel(), style = MaterialTheme.typography.titleSmall)
            }
            IconButton(onClick = { onSelectDate(date.plus(DatePeriod(days = 1))) }, colors = iconColors) {
                Icon(AppIcons.ChevronRight, contentDescription = stringResource(R.string.date_next_day))
            }
            }
            }
            Spacer(Modifier.weight(1f))
            NowChip(visible = showNow, onClick = onNow)
        }
    }

    if (picking) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = date.toEpochDays() * DAY_MILLIS)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onSelectDate(LocalDate.fromEpochDays((it / DAY_MILLIS).toInt())) }
                    picking = false
                }) { Text(stringResource(R.string.date_show_day)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.app_cancel)) } },
        ) { DatePicker(pickerState) }
    }
}

/**
 * Lays out previous/next controls left to right in every language, matching the time ribbon
 * and year strip, which always run from earlier (left) to later (right).
 */
@Composable
private fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** Local minutes since midnight of the selected time, for the year strip's sun marker. */
fun minuteOfDay(state: SunState): Float =
    SunCalendar.localDateTime(state.epochMillis, state.zoneId).let { it.hour * 60f + it.minute }

@Composable
private fun YearStripHeader(year: Int, contentColor: Color, onYear: (Int) -> Unit, onExact: () -> Unit, onDone: () -> Unit) {
    val iconColors = IconButtonDefaults.iconButtonColors(contentColor = contentColor)
    val textColors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = contentColor)
    Row(verticalAlignment = Alignment.CenterVertically) {
        LeftToRight {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onYear(-1) }, colors = iconColors) { Icon(AppIcons.ChevronLeft, contentDescription = stringResource(R.string.date_previous_year)) }
                Text(year.toString(), style = MaterialTheme.typography.titleSmall.merge(TabularNumbers), color = contentColor)
                IconButton(onClick = { onYear(1) }, colors = iconColors) { Icon(AppIcons.ChevronRight, contentDescription = stringResource(R.string.date_next_year)) }
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onExact, colors = textColors) { Text(stringResource(R.string.date_exact)) }
        TextButton(onClick = onDone, colors = textColors, modifier = Modifier.testTag("year_strip_done")) { Text(stringResource(R.string.date_done)) }
    }
}

/** The day under the finger, with its sunrise, sunset and day length, while scrubbing the year. */
@Composable
private fun ScrubBubble(date: LocalDate, place: Place, modifier: Modifier = Modifier) {
    val day = remember(date, place.key) { SunCalendar.sunDay(date, place.point.latitude, place.point.longitude, place.zoneId) }
    val times = listOfNotNull(
        day.sunrise?.let { "↑ ${SunCalendar.formatTime(it, place.zoneId)}" },
        day.sunset?.let { "↓ ${SunCalendar.formatTime(it, place.zoneId)}" },
        Format.duration(day.dayLengthMillis).takeIf { day.dayLengthMillis in 1 until 86_400_000L },
    ).joinToString("  ")
    Surface(shape = RoundedCornerShape(12.dp), color = Color.White, contentColor = Color(0xFF0B0F1E), shadowElevation = 4.dp, modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(date.shortLabelWithYear(), style = MaterialTheme.typography.titleSmall)
            if (times.isNotEmpty()) Text(times, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers))
        }
    }
}

@Composable
fun NowChip(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.date_back_to_now)
    val reducedMotion = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reducedMotion) EnterTransition.None else fadeIn() + scaleIn(initialScale = 0.8f),
        exit = if (reducedMotion) ExitTransition.None else fadeOut() + scaleOut(targetScale = 0.8f),
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shadowElevation = 2.dp,
            modifier = Modifier.semantics { contentDescription = description },
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.History, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.date_now), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Tappable place name with its address line; opens location search. */
@Composable
fun LocationChip(
    place: Place,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val description = stringResource(R.string.app_location_chip, place.name, place.detail)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.semantics {
            role = Role.Button
            contentDescription = description
        },
    ) {
        Row(Modifier.padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.Center) {
                Text(place.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    place.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(AppIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}
