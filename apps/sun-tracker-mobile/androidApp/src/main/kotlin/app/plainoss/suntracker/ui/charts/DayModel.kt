package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.PhaseTimeline
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunEvents
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.math.ceil
import kotlin.math.max

/** A phase stretch on the local clock of the day. */
internal data class MinuteSpan(val phase: SunPhase, val start: Float, val end: Float)

internal data class AltitudeSample(val minute: Float, val altitude: Double)

/**
 * Everything the charts draw for one place and date. Building it costs a few milliseconds,
 * so the screen remembers it per place and date and scrubbing within the day reuses it.
 */
internal class DayModel(val place: Place, val date: LocalDate) {
    private val latitude = place.point.latitude
    private val longitude = place.point.longitude

    val clock = DayClock(date, place.zoneId)
    val day = SunEvents.forDay(clock.startMillis, clock.endMillis, latitude, longitude)
    private val previousDay = SunCalendar.sunDay(date.minus(DatePeriod(days = 1)), latitude, longitude, place.zoneId)

    /** Day length compared with yesterday. */
    val dayLengthChangeMillis: Long = day.dayLengthMillis - previousDay.dayLengthMillis

    val spans: List<MinuteSpan> = PhaseTimeline.spans(day, latitude, longitude)
        .map { MinuteSpan(it.phase, clock.minuteOf(it.startMillis), clock.minuteOf(it.endMillis)) }

    val rows: List<EventRow> = EventRows.build(day) { SolarCalculator.position(it, latitude, longitude).azimuth }

    /** Instants the dial and charts gently snap to. */
    val snapTargets: List<Long> = listOfNotNull(day.sunrise, day.solarNoonMillis, day.sunset)

    /** Every event of the day, for haptic ticks while scrubbing. */
    val eventTimes: List<Long> = rows.mapNotNull { it.timeMillis }.sorted()

    /** Altitude every [ALTITUDE_STEP_MILLIS] through the day, laid out on the local clock. */
    val altitude: List<AltitudeSample> =
        (clock.startMillis..clock.endMillis step ALTITUDE_STEP_MILLIS).map {
            AltitudeSample(clock.minuteOf(it), SolarCalculator.position(it, latitude, longitude).geometricAltitude)
        }

    /** Upper end of the altitude chart: a round number with some headroom above the noon sun. */
    val altitudeTop: Double = altitudeTop(day.noonAltitude)

    companion object {
        const val ALTITUDE_STEP_MILLIS = 10 * 60_000L
        const val ALTITUDE_BOTTOM = -30.0

        fun altitudeTop(noonAltitude: Double): Double = max(10.0, ceil((noonAltitude + 5.0) / 10.0) * 10.0).coerceAtMost(90.0)
    }
}
