package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.R
import app.plainoss.foundation.compose.rememberReducedMotion
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.i18n.name
import app.plainoss.suntracker.ui.i18n.relativeLabel
import app.plainoss.suntracker.ui.i18n.text
import app.plainoss.suntracker.ui.theme.PhaseColors
import app.plainoss.suntracker.ui.theme.TabularNumbers

private val GroupCorner = 24.dp
private val InnerCorner = 6.dp

/**
 * The day's events as one grouped card. The next event after the selected time is highlighted
 * with how long until it happens; earlier events are dimmed. Tap a row to go there.
 */
@Composable
internal fun EventColumn(model: DayModel, sun: SunState, onScrub: (Long) -> Unit, modifier: Modifier = Modifier) {
    val next = EventRows.nextIndex(model.rows, sun.epochMillis)
    Column(modifier) {
        model.rows.indices.forEach { index -> GroupedEventRow(model, sun, index, next, onScrub, Modifier) }
    }
}

@Composable
private fun GroupedEventRow(model: DayModel, sun: SunState, index: Int, next: Int, onScrub: (Long) -> Unit, modifier: Modifier) {
    val rows = model.rows
    val row = rows[index]
    val first = index == 0
    val last = index == rows.lastIndex
    val shape = RoundedCornerShape(
        topStart = if (first) GroupCorner else InnerCorner,
        topEnd = if (first) GroupCorner else InnerCorner,
        bottomStart = if (last) GroupCorner else InnerCorner,
        bottomEnd = if (last) GroupCorner else InnerCorner,
    )
    val rowTime = row.timeMillis
    EventRowItem(
        row = row,
        zoneId = model.place.zoneId,
        isNext = index == next,
        isPast = rowTime != null && rowTime <= sun.epochMillis,
        relative = if (index == next && rowTime != null) relativeLabel(rowTime - sun.epochMillis) else null,
        onClick = { rowTime?.let(onScrub) },
        modifier = modifier.padding(bottom = 2.dp).clip(shape).background(cardColor),
    )
}

@Composable
private fun EventRowItem(
    row: EventRow,
    zoneId: String,
    isNext: Boolean,
    isPast: Boolean,
    relative: String?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val reducedMotion = rememberReducedMotion()
    val highlight by animateColorAsState(
        targetValue = if (isNext) colors.primaryContainer else Color.Transparent,
        animationSpec = if (reducedMotion) snap() else spring(),
        label = "eventHighlight",
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (isPast) 0.55f else 1f,
        animationSpec = if (reducedMotion) snap() else spring(),
        label = "eventAlpha",
    )
    val swatch = row.event?.let(PhaseColors::ofEvent) ?: PhaseColors.Sun
    val time = row.timeMillis?.let { SunCalendar.formatTime(it, zoneId) } ?: "—"
    val name = row.name()
    val detail = row.detail.text()
    val interaction = if (row.timeMillis != null) {
        Modifier.clickable(onClickLabel = stringResource(R.string.chart_event_show_on_dial, name), onClick = onClick)
    } else {
        Modifier.semantics(mergeDescendants = true) {}
    }
    Row(
        modifier
            .testTag("chart_event_${row.key}")
            .then(interaction)
            .background(highlight)
            .heightIn(min = 64.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .alpha(contentAlpha),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .background(swatch, CircleShape)
                .border(1.dp, colors.outlineVariant, CircleShape),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Normal,
                color = colors.onSurface,
            )
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            FadingText(
                time,
                style = MaterialTheme.typography.titleMedium.merge(TabularNumbers),
                color = if (isNext) colors.onPrimaryContainer else colors.onSurface,
            )
            if (relative != null) {
                Text(relative, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        }
    }
}
