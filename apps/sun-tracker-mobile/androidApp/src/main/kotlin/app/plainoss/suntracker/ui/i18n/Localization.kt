package app.plainoss.suntracker.ui.i18n

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.FormatLabels
import app.plainoss.suntracker.core.PolarCondition
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.i18n.shortLabel
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.ar.HorizontalRelative
import app.plainoss.suntracker.ui.ar.RelativeSun
import app.plainoss.suntracker.ui.ar.SunGuidance
import app.plainoss.suntracker.ui.ar.Turn
import app.plainoss.suntracker.ui.ar.VerticalRelative
import app.plainoss.suntracker.ui.charts.EventDetail
import app.plainoss.suntracker.ui.charts.EventRow
import app.plainoss.suntracker.ui.charts.signedDegrees
import app.plainoss.suntracker.ui.map.DayOverlay
import app.plainoss.suntracker.ui.map.MapGeometry
import app.plainoss.suntracker.ui.map.NoResultsKind
import app.plainoss.suntracker.ui.map.OverlaySummaryKind
import app.plainoss.suntracker.ui.map.SearchModel
import app.plainoss.suntracker.ui.sky.HorizonCountdown
import app.plainoss.suntracker.ui.sky.HorizonEvent
import app.plainoss.suntracker.ui.sky.countdownFor
import app.plainoss.suntracker.ui.sky.skyCompassIndex
import app.plainoss.suntracker.ui.theme.Names
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Puts the app language's words into the shared [Format] helpers. Called at the top of the app
 * so everything composed after it in the same frame already formats in the right language.
 */
@Composable
fun ApplyFormatLabels() {
    val compass = stringArrayResource(R.array.format_compass_points).toList()
    val hours = stringResource(R.string.format_hours)
    val minutes = stringResource(R.string.format_minutes)
    val seconds = stringResource(R.string.format_seconds)
    if (compass.size != 16 || listOf(hours, minutes, seconds).any { "%1\$d" !in it }) return
    val labels = FormatLabels(compass16 = compass, hours = hours, minutes = minutes, seconds = seconds)
    if (Format.labels != labels) Format.labels = labels
}

val MapStyle.labelRes: Int
    @StringRes get() = when (this) {
        MapStyle.Streets -> R.string.map_style_streets
        MapStyle.Dark -> R.string.map_style_dark
        MapStyle.Satellite -> R.string.map_style_satellite
    }

val Turn.labelRes: Int
    @StringRes get() = when (this) {
        Turn.Up -> R.string.ar_turn_up
        Turn.Right -> R.string.ar_turn_right
        Turn.Down -> R.string.ar_turn_down
        Turn.Left -> R.string.ar_turn_left
    }

@StringRes
fun OverlaySummaryKind.stringRes(): Int = when (this) {
    OverlaySummaryKind.SunriseSunsetLit -> R.string.map_overlay_summary
    OverlaySummaryKind.SunriseSunsetNight -> R.string.map_overlay_summary_night
    OverlaySummaryKind.SunriseOnlyLit -> R.string.map_overlay_summary_sunrise_only
    OverlaySummaryKind.SunriseOnlyNight -> R.string.map_overlay_summary_sunrise_only_night
    OverlaySummaryKind.SunsetOnlyLit -> R.string.map_overlay_summary_sunset_only
    OverlaySummaryKind.SunsetOnlyNight -> R.string.map_overlay_summary_sunset_only_night
    OverlaySummaryKind.NoEventsLit -> R.string.map_overlay_summary_no_events
    OverlaySummaryKind.NoEventsNight -> R.string.map_overlay_summary_no_events_night
}

@Composable
fun DayOverlay.Companion.summary(state: SunState, day: DayOverlay): String {
    val args = buildList {
        day.sunrise?.let { add(Format.degrees(it.azimuth, 0)); add(it.time) }
        day.sunset?.let { add(Format.degrees(it.azimuth, 0)); add(it.time) }
        state.shadow?.let {
            add(Format.length(it.length, state.unit))
            add(stringArrayResource(R.array.map_wind_names)[MapGeometry.windIndex(it.azimuth)])
        }
    }
    return stringResource(summaryKind(state, day).stringRes(), *args.toTypedArray())
}

@StringRes
fun SearchModel.noResultsMessage(query: String, canSearchAddresses: Boolean): Int =
    when (noResultsKind(query, canSearchAddresses)) {
        NoResultsKind.Coordinates -> R.string.place_no_results_coordinates
        NoResultsKind.SearchUnavailable -> R.string.place_no_results_no_search
        NoResultsKind.Generic -> R.string.place_no_results
    }

/** Isolates directional runs (such as "8 h 45 min" or "215° SW") so RTL paragraphs do not scramble number+unit order. */
internal fun bidiIsolate(text: String): String = "\u2068$text\u2069"

@Composable
fun countdownText(event: HorizonEvent, fromMillis: Long, zoneId: String): String =
    when (val c = countdownFor(event, fromMillis, zoneId)) {
        is HorizonCountdown.Soon -> stringResource(
            if (c.isSunrise) R.string.sky_countdown_sunrise_soon else R.string.sky_countdown_sunset_soon,
        )
        is HorizonCountdown.InDuration -> stringResource(
            if (c.isSunrise) R.string.sky_countdown_sunrise_in else R.string.sky_countdown_sunset_in,
            bidiIsolate(Format.duration(c.deltaMillis)),
        )
        is HorizonCountdown.OnDate -> stringResource(
            if (c.isSunrise) R.string.sky_countdown_sunrise_on else R.string.sky_countdown_sunset_on,
            c.date.shortLabel(),
        )
    }

@Composable
fun dayLengthText(day: SunDay): String = when (day.polar) {
    PolarCondition.MidnightSun -> stringResource(R.string.sky_day_length_midnight_sun)
    PolarCondition.PolarNight -> stringResource(R.string.sky_day_length_polar_night)
    PolarCondition.None -> bidiIsolate(Format.duration(day.dayLengthMillis))
}

@Composable
fun polarMessage(day: SunDay): String? = when (day.polar) {
    PolarCondition.MidnightSun -> stringResource(R.string.sky_polar_midnight_sun)
    PolarCondition.PolarNight -> stringResource(R.string.sky_polar_polar_night)
    PolarCondition.None -> null
}

@Composable
fun compassName(azimuth: Double): String =
    stringArrayResource(R.array.sky_compass_names)[skyCompassIndex(azimuth)]

@Composable
fun skyDescription(altitude: Double, azimuth: Double, phase: SunPhase): String {
    val degrees = abs(altitude).roundToInt()
    val text = if (altitude >= 0.0) R.string.sky_description_above else R.string.sky_description_below
    return stringResource(text, degrees, compassName(azimuth), stringResource(Names.phaseInSentenceRes(phase)))
}

@Composable
fun EventRow.name(): String =
    event?.let { Names.event(it) } ?: stringResource(R.string.event_solar_noon)

@Composable
fun EventDetail.text(): String = when (this) {
    EventDetail.Missing -> stringResource(R.string.chart_event_missing)
    is EventDetail.Noon -> stringResource(R.string.chart_event_detail_noon, signedDegrees(altitude, 1), Format.compass(azimuth))
    is EventDetail.Horizon -> azimuth?.let { stringResource(R.string.chart_event_detail_horizon, Format.compass(it)) }
        ?: stringResource(R.string.chart_event_detail_horizon_unknown)
    is EventDetail.Altitude -> {
        val degrees = signedDegrees(altitude, 0)
        when (phase) {
            SunPhase.BlueHour -> stringResource(R.string.chart_event_detail_blue_hour, degrees, bidiIsolate(Format.duration(phaseMillis)))
            SunPhase.GoldenHour -> stringResource(R.string.chart_event_detail_golden_hour, degrees, bidiIsolate(Format.duration(phaseMillis)))
            else -> stringResource(R.string.chart_event_detail_altitude, degrees)
        }
    }
}

@Composable
fun relativeLabel(deltaMillis: Long): String =
    if (deltaMillis < 60_000L) {
        stringResource(R.string.chart_relative_soon)
    } else {
        stringResource(R.string.chart_relative_in, bidiIsolate(Format.duration(deltaMillis)))
    }

@Composable
fun RelativeSun.text(): String {
    val res = when (horizontal) {
        HorizontalRelative.Ahead -> when (vertical) {
            VerticalRelative.Level -> R.string.ar_sun_ahead_level
            VerticalRelative.Up -> R.string.ar_sun_ahead_up
            VerticalRelative.Down -> R.string.ar_sun_ahead_down
        }
        HorizontalRelative.Behind -> when (vertical) {
            VerticalRelative.Level -> R.string.ar_sun_behind_level
            VerticalRelative.Up -> R.string.ar_sun_behind_up
            VerticalRelative.Down -> R.string.ar_sun_behind_down
        }
        HorizontalRelative.Right -> when (vertical) {
            VerticalRelative.Level -> R.string.ar_sun_right_level
            VerticalRelative.Up -> R.string.ar_sun_right_up
            VerticalRelative.Down -> R.string.ar_sun_right_down
        }
        HorizontalRelative.Left -> when (vertical) {
            VerticalRelative.Level -> R.string.ar_sun_left_level
            VerticalRelative.Up -> R.string.ar_sun_left_up
            VerticalRelative.Down -> R.string.ar_sun_left_down
        }
    }
    val args = buildList {
        if (horizontal == HorizontalRelative.Right || horizontal == HorizontalRelative.Left) add(horizontalDegrees)
        if (vertical != VerticalRelative.Level) add(verticalDegrees)
    }
    return stringResource(res, *args.toTypedArray())
}

@Composable
fun SunGuidance.describeText(pose: CameraPose, sunAzimuth: Double, sunAltitude: Double): String =
    describe(pose, sunAzimuth, sunAltitude).text()
