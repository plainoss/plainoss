package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.i18n.dayMonthLabel
import kotlin.time.Clock
import app.plainoss.suntracker.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.Season
import app.plainoss.suntracker.core.Seasons
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.i18n.monthInitial
import app.plainoss.suntracker.i18n.shortLabel
import app.plainoss.suntracker.ui.theme.PhaseColors
import kotlinx.datetime.LocalDate

/** Fill for each of [YearBands.levels], darkest first, painted over a night background. */
private val LevelColors = listOf(PhaseColors.Astronomical, PhaseColors.Nautical, PhaseColors.Blue, PhaseColors.Day)
private val LegendEntries = listOf(
    R.string.chart_legend_night to PhaseColors.Night,
    R.string.chart_legend_astronomical to PhaseColors.Astronomical,
    R.string.chart_legend_nautical to PhaseColors.Nautical,
    R.string.chart_legend_civil to PhaseColors.Blue,
    R.string.chart_legend_daylight to PhaseColors.Day,
)

/** Plot area of the year graph: one column per day, local clock time running down from midnight. */
private class YearFrame(size: Size, density: Density, fontScale: Float) {
    val left = with(density) { (20.dp + 10.dp * fontScale).toPx() }
    val right = size.width
    val top = 0f
    val bottom = size.height - with(density) { (18.dp * fontScale).toPx() }
    val width get() = right - left

    fun x(dayIndex: Int, days: Int) = left + width * dayIndex / days
    fun y(minute: Float) = top + (bottom - top) * minute / MINUTES_PER_DAY
}

/**
 * The classic sun graph for the selected year with season shortcuts. [graph] is null while it is
 * still being computed in the background; a placeholder keeps the layout steady meanwhile.
 */
@Composable
internal fun YearCard(
    graph: YearGraph?,
    sun: SunState,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    val year = sun.date.year
    val reducedMotion = rememberReducedMotion()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val chartHeight = (204.dp + 36.dp * fontScale).coerceAtLeast(240.dp)
    val subtitle = graph?.let {
        stringResource(
            R.string.chart_year_subtitle,
            it.shortest.date.dayMonthLabel(),
            Format.duration(it.shortest.dayLengthMillis),
            it.longest.date.dayMonthLabel(),
            Format.duration(it.longest.dayLengthMillis),
        )
    } ?: stringResource(R.string.chart_year_computing)
    ChartCard(modifier) {
        CardTitle(stringResource(R.string.chart_year_title, year), subtitle)
        Spacer(Modifier.height(16.dp))
        Crossfade(graph, animationSpec = tween(if (reducedMotion) 0 else 400), label = "yearGraph") { g ->
            val chartModifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).height(chartHeight)
            if (g == null) YearPlaceholder(chartModifier) else YearChart(g, sun, fontScale, onSelectDate, chartModifier, clock)
        }
        Spacer(Modifier.height(12.dp))
        Legend()
        Spacer(Modifier.height(12.dp))
        SeasonChips(year, sun, onSelectDate)
    }
}

@Composable
private fun YearChart(
    graph: YearGraph,
    sun: SunState,
    fontScale: Float,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier,
    clock: () -> Long,
) {
    val measurer = rememberTextMeasurer()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val selectedColor = MaterialTheme.colorScheme.primary
    val currentDate by rememberUpdatedState(sun.date)
    val currentOnSelect by rememberUpdatedState(onSelectDate)
    val today = remember(sun.zoneId, clock) { SunCalendar.localDate(clock(), sun.zoneId) }
    val description = stringResource(
        R.string.chart_year_description,
        graph.year,
        graph.shortest.date.dayMonthLabel(),
        Format.duration(graph.shortest.dayLengthMillis),
        graph.longest.date.dayMonthLabel(),
        Format.duration(graph.longest.dayLengthMillis),
        sun.date.shortLabel(),
    )
    val monthLetters = remember { (1..12).map { monthInitial(it) } }

    fun pick(x: Float, width: Float, density: Density) {
        val frame = YearFrame(Size(width, 1f), density, fontScale)
        val date = graph.days[graph.dayIndexAt(x - frame.left, frame.width)].date
        if (date != currentDate) currentOnSelect(date)
    }

    Box(
        modifier
            .semantics {
                testTag = "chart_year"
                contentDescription = description
            }
            .pointerInput(graph) { detectTapGestures { pick(it.x, size.width.toFloat(), this) } }
            .pointerInput(graph) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    pick(change.position.x, size.width.toFloat(), this)
                }
            },
    ) {
        // Static bands, built once per size into one path per level.
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val frame = YearFrame(size, this, fontScale)
                val n = graph.days.size
                val column = frame.width / n + 0.6f
                val paths = YearBands.levels.indices.map { level ->
                    Path().apply {
                        graph.days.forEachIndexed { i, day ->
                            day.levels[level].forEach { r ->
                                addRect(Rect(frame.x(i, n), frame.y(r.start), frame.x(i, n) + column, frame.y(r.end)))
                            }
                        }
                    }
                }
                val labelStyle = TextStyle(color = labelColor, fontSize = 11.sp, fontFeatureSettings = "tnum")
                val hourLabels = (0..24 step 6).map { it to measurer.measure(it.toString().padStart(2, '0'), labelStyle) }
                val monthStarts = graph.days.withIndex().filter { it.value.date.day == 1 }.map { it.index }
                val monthLabels = monthLetters.map { measurer.measure(it, labelStyle) }
                onDrawBehind {
                    drawRect(PhaseColors.Night, Offset(frame.left, frame.top), Size(frame.width, frame.bottom - frame.top))
                    paths.forEachIndexed { level, path -> drawPath(path, LevelColors[level]) }
                    hourLabels.forEach { (hour, layout) ->
                        val y = frame.y(hour * 60f)
                        drawLine(Color.White.copy(alpha = 0.12f), Offset(frame.left, y), Offset(frame.right, y), 1.dp.toPx())
                        val ly = (y - layout.size.height / 2f).coerceIn(0f, frame.bottom - layout.size.height)
                        drawText(layout, topLeft = Offset(frame.left - layout.size.width - 6.dp.toPx(), ly))
                    }
                    monthStarts.forEachIndexed { month, index ->
                        val x = frame.x(index, n)
                        if (month > 0) drawLine(Color.White.copy(alpha = 0.12f), Offset(x, frame.top), Offset(x, frame.bottom), 1.dp.toPx())
                        val next = monthStarts.getOrNull(month + 1) ?: n
                        val layout = monthLabels[month]
                        val mid = (x + frame.x(next, n)) / 2
                        drawText(layout, topLeft = Offset(mid - layout.size.width / 2f, frame.bottom + 3.dp.toPx()))
                    }
                }
            },
        )
        // Today and the selected date.
        Canvas(Modifier.fillMaxSize()) {
            val frame = YearFrame(size, this, fontScale)
            val n = graph.days.size
            val column = frame.width / n
            if (today.year == graph.year) {
                val x = frame.x(today.dayOfYear - 1, n) + column / 2
                drawLine(
                    Color.White.copy(alpha = 0.7f),
                    Offset(x, frame.top),
                    Offset(x, frame.bottom),
                    1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                )
            }
            val x = frame.x(sun.date.dayOfYear - 1, n) + column / 2
            val y = frame.y(DayClock(sun.date, sun.zoneId).minuteOf(sun.epochMillis))
            drawLine(selectedColor, Offset(x, frame.top), Offset(x, frame.bottom), 2.dp.toPx())
            drawCircle(PhaseColors.Sun, 6.dp.toPx(), Offset(x, y))
            drawCircle(Color.White, 6.dp.toPx(), Offset(x, y), style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
private fun YearPlaceholder(modifier: Modifier) {
    Box(
        modifier
            .testTag("chart_year")
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.chart_year_calculating), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Legend() {
    val swatchShape = RoundedCornerShape(3.dp)
    val swatchBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LegendEntries.forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, swatchShape).border(1.dp, swatchBorder, swatchShape))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SeasonChips(year: Int, sun: SunState, onSelectDate: (LocalDate) -> Unit) {
    val seasons = remember(year, sun.zoneId) { Seasons.forYear(year).mapValues { SunCalendar.localDate(it.value, sun.zoneId) } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        seasons.forEach { (season, date) ->
            FilterChip(
                selected = sun.date == date,
                onClick = { onSelectDate(date) },
                label = { Text(stringResource(R.string.chart_season_chip, stringResource(seasonName(season)), date.dayMonthLabel())) },
                modifier = Modifier.testTag("chart_season_${season.name}"),
            )
        }
    }
}

private fun seasonName(season: Season): Int = when (season) {
    Season.MarchEquinox -> R.string.chart_season_march_equinox
    Season.JuneSolstice -> R.string.chart_season_june_solstice
    Season.SeptemberEquinox -> R.string.chart_season_september_equinox
    Season.DecemberSolstice -> R.string.chart_season_december_solstice
}
