package app.plainoss.speedometer.ui.trip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.resources.Res
import app.plainoss.speedometer.resources.chart_legend_limit
import app.plainoss.speedometer.resources.chart_legend_over
import app.plainoss.speedometer.resources.chart_legend_range
import app.plainoss.speedometer.resources.chart_legend_speed
import app.plainoss.speedometer.resources.summary_altitude
import app.plainoss.speedometer.resources.summary_altitude_range
import app.plainoss.speedometer.resources.summary_average
import app.plainoss.speedometer.resources.summary_confirm_body
import app.plainoss.speedometer.resources.summary_distance
import app.plainoss.speedometer.resources.summary_duration
import app.plainoss.speedometer.resources.summary_keep
import app.plainoss.speedometer.resources.summary_max
import app.plainoss.speedometer.resources.summary_moving
import app.plainoss.speedometer.resources.summary_on_device
import app.plainoss.speedometer.resources.summary_over_limit_time
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.components.StatTile
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.rememberSpeedFormat
import app.plainoss.speedometer.ui.theme.LabelStyle
import app.plainoss.speedometer.ui.theme.SpeedTheme
import org.jetbrains.compose.resources.stringResource

/** The chart, its legend and the stats of [trip]; shared by the summary and trip detail. */
@Composable
fun TripReport(trip: TripSummary, unit: SpeedUnit, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val format = rememberSpeedFormat()
    val speedSymbol = format.speedSymbol(unit)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(208.dp)
                .background(colors.surface1, RoundedCornerShape(18.dp)),
        ) {
            SpeedChart(trip, unit, Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp).testTag(SPEED_CHART_TAG))
        }
        ChartLegend(trip, Modifier.padding(start = 4.dp, bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                stringResource(Res.string.summary_distance),
                format.distanceNumber(trip.distanceM, unit.distanceUnit),
                Modifier.weight(1f),
                unit = format.distanceSymbol(unit.distanceUnit),
            )
            StatTile(stringResource(Res.string.summary_duration), format.duration(trip.durationMs), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(stringResource(Res.string.summary_moving), format.duration(trip.movingMs), Modifier.weight(1f))
            StatTile(
                stringResource(Res.string.summary_average),
                trip.avgMps?.let { format.int(unit.display(it)) } ?: SpeedFormat.BLANK,
                Modifier.weight(1f),
                unit = speedSymbol,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(stringResource(Res.string.summary_max), format.int(unit.display(trip.maxMps)), Modifier.weight(1f), unit = speedSymbol)
            val low = trip.altMinM
            val high = trip.altMaxM
            val length = unit.altitudeUnit
            StatTile(
                stringResource(Res.string.summary_altitude),
                if (low != null && high != null) {
                    stringResource(
                        Res.string.summary_altitude_range,
                        format.int(Units.altitude(low, length)),
                        format.int(Units.altitude(high, length)),
                        format.lengthSymbol(length),
                    )
                } else {
                    SpeedFormat.BLANK
                },
                Modifier.weight(1f),
                dimmed = low == null,
            )
        }
        if (trip.overLimitMs > 0) {
            Text(
                stringResource(Res.string.summary_over_limit_time, format.duration(trip.overLimitMs)),
                color = colors.red,
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun ChartLegend(trip: TripSummary, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(stringResource(Res.string.chart_legend_speed)) { drawLine(colors.amber, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), StrokeCap.Round) }
        LegendItem(stringResource(Res.string.chart_legend_range)) { drawRoundRect(colors.amber.copy(alpha = 0.3f), cornerRadius = CornerRadius(3.dp.toPx())) }
        if (trip.overLimit.isNotEmpty()) {
            LegendItem(stringResource(Res.string.chart_legend_over)) { drawRoundRect(colors.red.copy(alpha = 0.7f), cornerRadius = CornerRadius(3.dp.toPx())) }
        }
        if (trip.limitMps != null) {
            LegendItem(stringResource(Res.string.chart_legend_limit)) {
                drawLine(
                    colors.muted,
                    Offset(0f, size.height / 2),
                    Offset(size.width, size.height / 2),
                    1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
                )
            }
        }
    }
}

@Composable
private fun LegendItem(label: String, swatch: DrawScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(12.dp, 10.dp), onDraw = swatch)
        Text(label, color = SpeedTheme.colors.muted, fontSize = 12.sp, maxLines = 1)
    }
}

/** How a trip action button looks. */
enum class TripButtonKind { Primary, Tonal, Danger }

/** A 52 dp button in the trip screens' style. */
@Composable
fun TripButton(text: String, onClick: () -> Unit, kind: TripButtonKind, modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    val (container, content) = when (kind) {
        TripButtonKind.Primary -> colors.amber to colors.onAmber
        TripButtonKind.Tonal -> colors.surface2 to colors.ink
        TripButtonKind.Danger -> colors.red to colors.onRed
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(26.dp),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
    ) { Text(text, style = LabelStyle.copy(fontSize = 16.sp, letterSpacing = 0.4.sp)) }
}

/** The inline "Discard this trip?" card: never a separate dialog. */
@Composable
fun ConfirmCard(
    title: String,
    confirmLabel: String,
    onKeep: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    body: String = stringResource(Res.string.summary_confirm_body),
) {
    val colors = SpeedTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .testTag(CONFIRM_CARD_TAG)
            .background(colors.surface1, RoundedCornerShape(20.dp))
            .border(1.dp, colors.red.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = LabelStyle.copy(fontSize = 18.sp, letterSpacing = 0.sp), color = colors.ink, modifier = Modifier.semantics { heading() })
        Text(body, color = colors.muted, fontSize = 14.sp)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TripButton(stringResource(Res.string.summary_keep), onKeep, TripButtonKind.Tonal, Modifier.weight(1f).testTag(CONFIRM_KEEP_TAG))
            TripButton(confirmLabel, onConfirm, TripButtonKind.Danger, Modifier.weight(1f).testTag(CONFIRM_YES_TAG))
        }
    }
}

/** A lock and "Stored only on this phone" under a trip. */
@Composable
fun OnDeviceNote(modifier: Modifier = Modifier) {
    val colors = SpeedTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(LockIcon, null, Modifier.size(14.dp), tint = colors.muted)
        Text(
            stringResource(Res.string.summary_on_device),
            color = colors.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

private val LockIcon: ImageVector = ImageVector.Builder("Lock", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(7f, 11f); horizontalLineTo(17f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); verticalLineTo(19f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f); horizontalLineTo(7f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        verticalLineTo(13f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
        moveTo(8f, 11f); verticalLineTo(8f); arcToRelative(4f, 4f, 0f, false, true, 8f, 0f); verticalLineTo(11f)
    }
}.build()

const val CONFIRM_CARD_TAG = "confirm_card"
const val CONFIRM_KEEP_TAG = "confirm_keep"
const val CONFIRM_YES_TAG = "confirm_yes"
