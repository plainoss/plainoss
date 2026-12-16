package app.plainoss.suntracker.ui.components

import app.plainoss.suntracker.R
import androidx.compose.foundation.Canvas
import app.plainoss.suntracker.i18n.monthInitial
import app.plainoss.suntracker.i18n.shortLabelWithYear
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.Seasons
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.ui.theme.PhaseColors
import app.plainoss.suntracker.ui.charts.YearBands
import app.plainoss.suntracker.ui.charts.YearGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Twilight levels from darkest to brightest, the same colours as the time ribbon. */
private val LevelColors = listOf(PhaseColors.Astronomical, PhaseColors.Nautical, PhaseColors.Blue, PhaseColors.Day)

private const val MINUTES_PER_DAY = 1_440f

/**
 * A whole year as one strip: every day is a column painted with its night, twilight and
 * daylight hours, months and solstices/equinoxes are marked, and the selected day carries a
 * marker. Touch or drag anywhere to pick a day; [onScrubbingChange] brackets a drag.
 */
@Composable
fun YearStrip(
    place: Place,
    year: Int,
    selected: LocalDate,
    selectedMinute: Float,
    onSelect: (LocalDate) -> Unit,
    onScrubbingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = Color.White,
) {
    val graph by produceState<YearGraph?>(null, place.key, place.zoneId, year) {
        value = withContext(Dispatchers.Default) {
            YearBands.compute(year, place.point.latitude, place.point.longitude, place.zoneId)
        }
    }
    val seasons = remember(year, place.zoneId) {
        Seasons.forYear(year).values.map { SunCalendar.localDate(it, place.zoneId) }
    }
    val measurer = rememberTextMeasurer()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnScrubbing by rememberUpdatedState(onScrubbingChange)
    val currentSelected by rememberUpdatedState(selected)
    val first = LocalDate(year, 1, 1)
    val days = (LocalDate(year + 1, 1, 1).toEpochDays() - first.toEpochDays()).toInt()

    fun dayAt(x: Float, width: Float): LocalDate {
        val index = (x / width * days).toInt().coerceIn(0, days - 1)
        return first.plus(DatePeriod(days = index))
    }

    fun pick(x: Float, width: Float) {
        val date = dayAt(x, width)
        if (date != currentSelected) currentOnSelect(date)
    }

    val label = selected.shortLabelWithYear()
    val description = stringResource(R.string.date_year_strip, year)
    val previousDay = stringResource(R.string.date_previous_day)
    val nextDay = stringResource(R.string.date_next_day)
    val previousMonth = stringResource(R.string.date_previous_month)
    val nextMonth = stringResource(R.string.date_next_month)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val stripHeight = (78.dp + 18.dp * fontScale).coerceAtLeast(96.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(stripHeight)
            .clip(RoundedCornerShape(12.dp))
            .testTag("year_strip")
            .semantics {
                contentDescription = description
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo((selected.dayOfYear - 1).toFloat(), 0f..(days - 1).toFloat(), steps = days - 2)
                setProgress { value ->
                    currentOnSelect(first.plus(DatePeriod(days = value.toInt().coerceIn(0, days - 1))))
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(previousDay) { onSelect(selected.minus(DatePeriod(days = 1))); true },
                    CustomAccessibilityAction(nextDay) { onSelect(selected.plus(DatePeriod(days = 1))); true },
                    CustomAccessibilityAction(previousMonth) { onSelect(selected.minus(DatePeriod(months = 1))); true },
                    CustomAccessibilityAction(nextMonth) { onSelect(selected.plus(DatePeriod(months = 1))); true },
                )
            }
            .pointerInput(year, days) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
                        down.consume()
                        currentOnScrubbing(true)
                        pick(down.position.x, size.width.toFloat())
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            pick(change.position.x, size.width.toFloat())
                        }
                        currentOnScrubbing(false)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(stripHeight)) {
            val top = 4.dp.toPx()
            val labelBand = (16.dp * fontScale).toPx()
            val bottom = size.height - labelBand
            val bandHeight = bottom - top
            val column = size.width / days
            fun x(index: Int) = index * column
            fun y(minute: Float) = top + minute / MINUTES_PER_DAY * bandHeight

            drawRect(PhaseColors.Night, Offset(0f, top), Size(size.width, bandHeight))
            graph?.takeIf { it.year == year }?.let { g ->
                YearBands.levels.indices.forEach { level ->
                    val path = Path()
                    g.days.forEachIndexed { i, day ->
                        day.levels[level].forEach { r -> path.addRect(Rect(x(i), y(r.start), x(i) + column + 0.6f, y(r.end))) }
                    }
                    drawPath(path, LevelColors[level])
                }
            }
            // Month dividers and initials.
            val style = TextStyle(color = contentColor.copy(alpha = 0.7f), fontSize = 10.sp)
            for (month in 1..12) {
                val start = LocalDate(year, month, 1).toEpochDays() - first.toEpochDays()
                val end = (if (month == 12) LocalDate(year + 1, 1, 1) else LocalDate(year, month + 1, 1)).toEpochDays() - first.toEpochDays()
                if (month > 1) drawLine(contentColor.copy(alpha = 0.18f), Offset(x(start.toInt()), top), Offset(x(start.toInt()), bottom), 1.dp.toPx())
                val text = measurer.measure(monthInitial(month), style)
                drawText(text, topLeft = Offset((x(start.toInt()) + x(end.toInt())) / 2 - text.size.width / 2f, bottom + 2.dp.toPx()))
            }
            // Solstices and equinoxes.
            seasons.filter { it.year == year }.forEach { d ->
                val sx = x(d.dayOfYear - 1) + column / 2
                drawLine(contentColor.copy(alpha = 0.6f), Offset(sx, top), Offset(sx, bottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            }
            // Selected day.
            if (selected.year == year) {
                val sx = x(selected.dayOfYear - 1) + column / 2
                drawLine(Color.Black.copy(alpha = 0.45f), Offset(sx, top), Offset(sx, bottom), 4.dp.toPx())
                drawLine(contentColor, Offset(sx, top), Offset(sx, bottom), 2.dp.toPx())
                val sy = y(selectedMinute.coerceIn(0f, MINUTES_PER_DAY))
                drawCircle(PhaseColors.Sun, 6.dp.toPx(), Offset(sx, sy))
                drawCircle(Color.White, 6.dp.toPx(), Offset(sx, sy), style = Stroke(2.dp.toPx()))
            }
        }
    }
}
