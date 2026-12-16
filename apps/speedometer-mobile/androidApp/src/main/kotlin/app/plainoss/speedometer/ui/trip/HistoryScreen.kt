package app.plainoss.speedometer.ui.trip

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.compose.rememberWindowWidthClass
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.data.StoredTrip
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.components.AppIcons
import app.plainoss.speedometer.ui.components.ScreenScaffold
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.gauge.rememberReducedMotion
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.NumeralStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import app.plainoss.speedometer.ui.theme.TabularNumbers

const val HISTORY_TAG = "history"
const val HISTORY_EMPTY_TAG = "history_empty"
const val HISTORY_DELETE_ALL_TAG = "history_delete_all"
const val HISTORY_OFF_TAG = "history_off"

/** Test tag of the history row of trip [id]. */
fun historyRowTag(id: String) = "history_row_$id"

/**
 * Saved trips, newest first: when, a sparkline, how far and how long, and the top speed
 * (red if it went over the limit). Tap opens the trip. "Delete all" asks once, inline.
 * With trip history off, a note says new trips are not saved.
 */
@Composable
fun HistoryScreen(
    trips: List<StoredTrip>?,
    unit: SpeedUnit,
    saveHistory: Boolean,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onDeleteAll: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = SpeedTheme.colors
    val reduced = rememberReducedMotion()
    val widthClass = rememberWindowWidthClass()
    val contentMax = if (widthClass == WindowWidthClass.Compact) androidx.compose.ui.unit.Dp.Unspecified else 680.dp
    LaunchedEffect(Unit) { onRefresh() }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = confirmAll) { confirmAll = false }
    val list = trips.orEmpty()
    ScreenScaffold(
        title = stringResource(R.string.history_title),
        subtitle = stringResource(R.string.history_subtitle),
        onBack = onBack,
        modifier = Modifier.testTag(HISTORY_TAG),
        actions = {
            if (list.isNotEmpty() && !confirmAll) {
                TextButton(onClick = { confirmAll = true }, modifier = Modifier.testTag(HISTORY_DELETE_ALL_TAG).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.history_delete_all), color = colors.muted, fontSize = 14.sp)
                }
            }
        },
    ) {
        AnimatedVisibility(
            confirmAll && list.isNotEmpty(),
            enter = if (reduced) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reduced) ExitTransition.None else fadeOut() + shrinkVertically(),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ConfirmCard(
                    title = pluralStringResource(R.plurals.history_delete_all_title, list.size, list.size),
                    confirmLabel = stringResource(R.string.history_delete_all),
                    onKeep = { confirmAll = false },
                    onConfirm = {
                        confirmAll = false
                        onDeleteAll()
                    },
                    modifier = Modifier.widthIn(max = contentMax).padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
        }
        if (!saveHistory) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.history_off),
                    color = colors.amber,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .testTag(HISTORY_OFF_TAG)
                        .widthIn(max = contentMax)
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .fillMaxWidth()
                        .background(colors.amber.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        when {
            trips == null -> Unit
            list.isEmpty() -> EmptyHistory(Modifier.weight(1f))
            else -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.widthIn(max = contentMax).fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(list, key = { it.id }) { trip ->
                        HistoryRow(trip, unit, onOpen = { onOpen(trip.id) }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(trip: StoredTrip, unit: SpeedUnit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val text = rememberTripText(format)
    val s = trip.summary
    val over = s.wentOver()
    val date = text.dayTime(s.startEpochMs)
    val distance = format.distance(s.distanceM, unit.distanceUnit)
    val duration = text.shortDuration(s.durationMs)
    val max = format.speedMps(s.maxMps, unit)
    val description = stringResource(if (over) R.string.history_row_description_over else R.string.history_row_description, date, distance, duration, max)
    val openLabel = stringResource(R.string.history_open)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(colors.surface1, RoundedCornerShape(18.dp))
            .testTag(historyRowTag(trip.id))
            .clickable(onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(openLabel) {
                    onOpen()
                    true
                }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MiniSpeedChart(s, unit, Modifier.size(64.dp, 36.dp))
        Column(Modifier.weight(1f)) {
            Text(date, color = colors.ink, style = TabularNumbers.copy(fontSize = 14.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.history_row, distance, duration),
                color = colors.muted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TabularNumbers,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (over) {
                    Icon(AppIcons.Warning, null, Modifier.size(15.dp), tint = colors.red)
                }
                Text(
                    format.int(unit.display(s.maxMps)),
                    style = NumeralStyle.copy(fontSize = 22.sp, lineHeight = 24.sp),
                    color = if (over) colors.red else colors.ink,
                    maxLines = 1,
                )
            }
            Text(
                stringResource(R.string.history_max_label, format.speedSymbol(unit)),
                style = LabelStyle.copy(fontSize = 10.5.sp, letterSpacing = 0.2.sp),
                color = colors.muted,
                maxLines = 1,
            )
        }
    }
}

/** Over the alert at some point: shaded stretches, or a max above the limit of the time. */
private fun TripSummary.wentOver(): Boolean = overLimit.isNotEmpty() || (limitMps?.let { maxMps > it } ?: false)

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Box(modifier.fillMaxSize().testTag(HISTORY_EMPTY_TAG).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // A quiet flat line with a gentle rise: a trip chart waiting for a trip.
            Canvas(Modifier.size(120.dp, 56.dp)) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(0f, h * 0.85f)
                    cubicTo(w * 0.3f, h * 0.85f, w * 0.35f, h * 0.25f, w * 0.55f, h * 0.3f)
                    cubicTo(w * 0.75f, h * 0.35f, w * 0.8f, h * 0.6f, w, h * 0.55f)
                }
                drawPath(path, colors.surface3, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                drawLine(colors.line, Offset(0f, h - 1.dp.toPx()), Offset(w, h - 1.dp.toPx()), 1.dp.toPx())
            }
            Text(stringResource(R.string.history_empty_title), style = LabelStyle.copy(fontSize = 20.sp, letterSpacing = 0.sp), color = colors.ink)
            Text(stringResource(R.string.history_empty_body), color = colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
    }
}
