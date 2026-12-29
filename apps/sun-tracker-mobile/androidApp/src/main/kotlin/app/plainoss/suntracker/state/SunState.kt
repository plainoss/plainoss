package app.plainoss.suntracker.state

import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.core.Shadow
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.core.SunPosition
import app.plainoss.suntracker.geo.GeoPoint
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toInstant

/** A named location with the IANA time zone used to show its local times. */
data class Place(
    val name: String,
    val detail: String,
    val point: GeoPoint,
    val zoneId: String,
) {
    val key: String get() = "${(point.latitude * 1e4).toLong()},${(point.longitude * 1e4).toLong()}"
}

enum class PlaceSource { Device, Search, Map, Saved }

/**
 * Everything the screens share. [followNow] keeps the selected time ticking with the
 * clock until the user scrubs; the Now action turns it back on.
 */
data class SunState(
    val place: Place,
    val placeSource: PlaceSource,
    val epochMillis: Long,
    val followNow: Boolean,
    val poleHeightMeters: Double,
    val unit: LengthUnit,
) {
    val latitude: Double get() = place.point.latitude
    val longitude: Double get() = place.point.longitude
    val zoneId: String get() = place.zoneId

    val sun: SunPosition by lazy { SolarCalculator.position(epochMillis, latitude, longitude) }
    val phase: SunPhase by lazy { SunPhase.of(sun.geometricAltitude) }
    val shadow: Shadow? by lazy { Shadow.of(poleHeightMeters, sun) }
    val date: LocalDate by lazy { SunCalendar.localDate(epochMillis, zoneId) }
    val day: SunDay by lazy { SunCalendar.sunDay(date, latitude, longitude, zoneId) }

    fun timeText(): String = SunCalendar.formatTime(epochMillis, zoneId)

    companion object {
        const val DEFAULT_POLE_HEIGHT_M = 2.0
        const val MIN_POLE_HEIGHT_M = 0.1
        const val MAX_POLE_HEIGHT_M = 500.0
    }
}

/** Pure state transitions; the platform layer owns persistence and the clock. */
object SunActions {
    fun scrubTo(state: SunState, epochMillis: Long) = state.copy(epochMillis = epochMillis, followNow = false)

    fun tick(state: SunState, nowMillis: Long) = if (state.followNow) state.copy(epochMillis = nowMillis) else state

    fun backToNow(state: SunState, nowMillis: Long) = state.copy(epochMillis = nowMillis, followNow = true)

    fun selectDate(state: SunState, date: LocalDate) =
        state.copy(epochMillis = SunCalendar.withDate(state.epochMillis, date, state.zoneId), followNow = false)

    /** Changing place keeps the same local wall-clock time and date at the new place. */
    fun selectPlace(state: SunState, place: Place, source: PlaceSource, nowMillis: Long): SunState {
        if (state.followNow) return state.copy(place = place, placeSource = source, epochMillis = nowMillis)
        val local = SunCalendar.localDateTime(state.epochMillis, state.zoneId)
        val moved = local.toInstant(SunCalendar.zone(place.zoneId)).toEpochMilliseconds()
        return state.copy(place = place, placeSource = source, epochMillis = moved)
    }

    fun setPoleHeight(state: SunState, meters: Double) =
        state.copy(poleHeightMeters = meters.coerceIn(SunState.MIN_POLE_HEIGHT_M, SunState.MAX_POLE_HEIGHT_M))

    fun setUnit(state: SunState, unit: LengthUnit) = state.copy(unit = unit)
}
