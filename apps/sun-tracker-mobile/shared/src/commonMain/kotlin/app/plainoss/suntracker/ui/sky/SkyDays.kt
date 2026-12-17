package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.core.PhaseSpan
import app.plainoss.suntracker.core.PhaseTimeline
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.core.getOrPutBounded
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

private const val MINUTE = 60_000L
private const val DAY = 86_400_000L

/** A sunrise or sunset moment. */
data class HorizonEvent(val epochMillis: Long, val isSunrise: Boolean)

/** Structured countdown classification to the next horizon event. */
sealed interface HorizonCountdown {
    val isSunrise: Boolean

    data class Soon(override val isSunrise: Boolean) : HorizonCountdown
    data class InDuration(override val isSunrise: Boolean, val deltaMillis: Long) : HorizonCountdown
    data class OnDate(override val isSunrise: Boolean, val date: LocalDate) : HorizonCountdown
}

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

    @OptIn(ExperimentalAtomicApi::class)
    companion object {
        private const val MAX_CACHE = 8
        private const val RETAIN_CACHE = 4
        private data class Key(val placeKey: String, val zoneId: String, val epochDays: Long)
        private val cache = AtomicReference<Map<Key, SkyDay>>(emptyMap())

        fun compute(place: Place, date: LocalDate): SkyDay {
            val key = Key(place.key, place.zoneId, date.toEpochDays())
            return cache.getOrPutBounded(key, MAX_CACHE, RETAIN_CACHE) {
                val lat = place.point.latitude
                val lon = place.point.longitude
                fun day(d: LocalDate) = SunCalendar.sunDay(d, lat, lon, place.zoneId)
                val today = day(date)
                SkyDay(
                    previous = day(date.minus(DatePeriod(days = 1))),
                    today = today,
                    next = day(date.plus(DatePeriod(days = 1))),
                    track = SunTrack.forDay(today, lat, lon),
                    spans = PhaseTimeline.spans(today, lat, lon),
                )
            }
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

/** Classifies [event] countdown relative to [fromMillis] in [zoneId]. */
fun countdownFor(event: HorizonEvent, fromMillis: Long, zoneId: String): HorizonCountdown {
    val delta = event.epochMillis - fromMillis
    return when {
        delta < MINUTE -> HorizonCountdown.Soon(event.isSunrise)
        delta < DAY -> HorizonCountdown.InDuration(event.isSunrise, delta)
        else -> HorizonCountdown.OnDate(event.isSunrise, SunCalendar.localDate(event.epochMillis, zoneId))
    }
}

/** "07:41–08:40 · 15:23–16:22" for every stretch of [phase] today, or null if there is none. */
fun phaseWindows(spans: List<PhaseSpan>, phase: SunPhase, zoneId: String): String? =
    spans.filter { it.phase == phase }
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ") { "${SunCalendar.formatTime(it.startMillis, zoneId)}–${SunCalendar.formatTime(it.endMillis, zoneId)}" }
