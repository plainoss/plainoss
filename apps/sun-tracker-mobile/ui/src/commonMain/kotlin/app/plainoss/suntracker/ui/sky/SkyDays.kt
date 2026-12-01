package app.plainoss.suntracker.ui.sky

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import app.plainoss.suntracker.resources.*
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.PhaseSpan
import app.plainoss.suntracker.core.PhaseTimeline
import app.plainoss.suntracker.core.PolarCondition
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.ui.i18n.shortLabel
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private const val MINUTE = 60_000L
private const val DAY = 86_400_000L

/** A sunrise or sunset moment. */
data class HorizonEvent(val epochMillis: Long, val isSunrise: Boolean)

fun SunDay.horizonEvents(): List<HorizonEvent> =
    listOfNotNull(sunrise?.let { HorizonEvent(it, true) }, sunset?.let { HorizonEvent(it, false) }).sortedBy { it.epochMillis }

/**
 * Everything the Sky tab derives once per place and date, so scrubbing within a day only
 * costs one sun position per frame.
 */
class SkyDay(
    val previous: SunDay,
    val today: SunDay,
    val next: SunDay,
    val track: SunTrack,
    val spans: List<PhaseSpan>,
) {
    /** Today's and tomorrow's sunrises and sunsets in time order. */
    val horizonEvents: List<HorizonEvent> = today.horizonEvents() + next.horizonEvents()

    val dayLengthChangeMillis: Long get() = today.dayLengthMillis - previous.dayLengthMillis

    companion object {
        fun compute(place: Place, date: LocalDate): SkyDay {
            val lat = place.point.latitude
            val lon = place.point.longitude
            fun day(d: LocalDate) = SunCalendar.sunDay(d, lat, lon, place.zoneId)
            val today = day(date)
            return SkyDay(
                previous = day(date.minus(DatePeriod(days = 1))),
                today = today,
                next = day(date.plus(DatePeriod(days = 1))),
                track = SunTrack.forDay(today, lat, lon),
                spans = PhaseTimeline.spans(today, lat, lon),
            )
        }
    }
}

/**
 * First sunrise or sunset on or after [from], searching day by day up to [maxDays]. Used for
 * polar nights and midnight suns, where the next horizon crossing can be weeks away.
 */
fun firstHorizonEventFrom(from: LocalDate, place: Place, maxDays: Int = 200): HorizonEvent? =
    (0 until maxDays).firstNotNullOfOrNull { offset ->
        SunCalendar.sunDay(from.plus(DatePeriod(days = offset)), place.point.latitude, place.point.longitude, place.zoneId)
            .horizonEvents()
            .firstOrNull()
    }

fun nextHorizonEvent(events: List<HorizonEvent>, fromMillis: Long): HorizonEvent? =
    events.filter { it.epochMillis > fromMillis }.minByOrNull { it.epochMillis }

/**
 * "Sunset in 1 h 12 min" for events within a day, "Sunrise on Fri, 15 Jan" for later ones.
 */
@Composable
fun countdownText(event: HorizonEvent, fromMillis: Long, zoneId: String): String {
    val delta = event.epochMillis - fromMillis
    val sunrise = event.isSunrise
    return when {
        delta < MINUTE -> stringResource(if (sunrise) Res.string.sky_countdown_sunrise_soon else Res.string.sky_countdown_sunset_soon)
        delta < DAY -> stringResource(
            if (sunrise) Res.string.sky_countdown_sunrise_in else Res.string.sky_countdown_sunset_in,
            Format.duration(delta),
        )
        else -> stringResource(
            if (sunrise) Res.string.sky_countdown_sunrise_on else Res.string.sky_countdown_sunset_on,
            SunCalendar.localDate(event.epochMillis, zoneId).shortLabel(),
        )
    }
}

/** Day length with a plain-language note on polar days. */
@Composable
fun dayLengthText(day: SunDay): String = when (day.polar) {
    PolarCondition.MidnightSun -> stringResource(Res.string.sky_day_length_midnight_sun)
    PolarCondition.PolarNight -> stringResource(Res.string.sky_day_length_polar_night)
    PolarCondition.None -> Format.duration(day.dayLengthMillis)
}

/** Message for days without a sunrise or sunset, or null on ordinary days. */
@Composable
fun polarMessage(day: SunDay): String? = when (day.polar) {
    PolarCondition.MidnightSun -> stringResource(Res.string.sky_polar_midnight_sun)
    PolarCondition.PolarNight -> stringResource(Res.string.sky_polar_polar_night)
    PolarCondition.None -> null
}

/** "07:41–08:40 · 15:23–16:22" for every stretch of [phase] today, or null if there is none. */
fun phaseWindows(spans: List<PhaseSpan>, phase: SunPhase, zoneId: String): String? =
    spans.filter { it.phase == phase }
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ") { "${SunCalendar.formatTime(it.startMillis, zoneId)}–${SunCalendar.formatTime(it.endMillis, zoneId)}" }
