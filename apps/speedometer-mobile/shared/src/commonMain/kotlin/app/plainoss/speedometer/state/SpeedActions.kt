package app.plainoss.speedometer.state

import app.plainoss.speedometer.core.FixQuality
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.SpeedFilter
import app.plainoss.speedometer.core.SpeedMeasurement
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.TripAccumulator
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.trip.SpeedSeries
import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripSummary

/** Result of [SpeedActions.endTrip]: the reset state and the finished trip (null when none was running). */
data class TripEnd(val state: SpeedState, val summary: TripSummary?)

/**
 * Pure state transitions. The platform layer owns the clock, persistence and side effects;
 * every function returns a new [SpeedState] and never blocks.
 */
object SpeedActions {
    /** Max only counts fixes whose Doppler accuracy is at least this good. */
    const val MAX_SPEED_ACC_MPS = 1.5
    const val ALTITUDE_MAX_VACC_M = 15.0
    const val ALTITUDE_ALPHA = 0.2
    const val HEADING_MIN_MPS = 2.0
    const val HEADING_MAX_ACC_DEG = 20.0

    /** Applies one GNSS fix. Out-of-order and duplicate fixes are ignored. */
    fun onSample(state: SpeedState, sample: LocationSample): SpeedState {
        val previous = state.lastFix
        if (previous != null && sample.elapsedMs <= previous.elapsedMs) return state
        if (!sample.lat.isFinite() || !sample.lon.isFinite() || !sample.hAccM.isFinite()) return state
        val t = sample.elapsedMs
        val settings = state.settings

        val measurement = SpeedMeasurement.from(sample, previous)
        val filter = measurement?.let { state.filter.update(t, it) } ?: state.filter
        val accepted = measurement != null && filter.updatedAtMs == t
        val dopplerAcc = if (accepted) sample.speedAccMps.takeIf { measurement.doppler } else state.dopplerAccMps
        val speed = if (filter.isReady) SpeedFilter.clamp(filter.speedMps, dopplerAcc) else null

        val satsUsed = sample.satsUsed ?: state.satsUsed
        val quality = FixQuality.of(sample.hAccM, satsUsed, stale = false)
        val motion = state.motion.update(t, speed ?: 0.0)

        var armed = state.autoStartArmed || !motion.moving
        var trip = state.trip.clockTo(t)
        if (trip.status == TripStatus.Idle && settings.autoTrip && armed && motion.moving) {
            // Back-date to the first fast fix so the confirming intervals belong to the trip:
            // the pending ones plus this fix's own interval, which the accumulator adds too.
            val interval = state.accumulator.lastFixMs?.let { t - it }?.takeIf { it <= TripAccumulator.CONTINUOUS_MS } ?: 0L
            val start = t - state.accumulator.startPending.movingMs - interval
            trip = started(start, t)
            armed = false
        }

        val (accumulator, delta) = state.accumulator.onFix(sample, speed ?: 0.0, state.motion, motion, settings.autoPause)

        val altitude = smoothAltitude(state.altitudeM, sample)
        val headingOk = speed != null && speed > HEADING_MIN_MPS && sample.bearingDeg?.isFinite() == true &&
            (sample.bearingAccDeg == null || sample.bearingAccDeg <= HEADING_MAX_ACC_DEG)

        val alert = state.alert.update(t, speed, settings.limitMps, settings.unit, settings.alertVibrate, settings.alertChime)

        if (trip.status != TripStatus.Paused) {
            val offset = t - (trip.startMs ?: t)
            var stats = trip.stats + delta
            val maxEligible = accepted &&
                (sample.speedAccMps?.let { it <= MAX_SPEED_ACC_MPS && measurement.doppler } ?: (quality == FixQuality.Good))
            if (maxEligible && speed != null) stats = stats.withMax(speed, offset)
            if (altitude != null && altitude != state.altitudeM) stats = stats.withAltitude(altitude)
            val series = if (speed != null) trip.series?.add(t, speed) else trip.series
            trip = trip.copy(stats = stats, series = series).trackOver(alert.over, t)
        }

        return state.copy(
            nowMs = maxOf(state.nowMs, t),
            lastFix = sample,
            speedMps = speed,
            satsUsed = satsUsed,
            satsVisible = sample.satsVisible ?: state.satsVisible,
            altitudeM = altitude,
            headingDeg = if (headingOk) sample.bearingDeg else state.headingDeg,
            headingFresh = headingOk,
            odometerM = state.odometerM + delta.distanceM,
            trip = trip,
            alert = alert,
            recent = if (speed != null) state.recent.add(t, speed) else state.recent,
            filter = filter,
            dopplerAccMps = dopplerAcc,
            motion = motion,
            accumulator = accumulator,
            autoStartArmed = armed,
        )
    }

    /** Satellite counts from the GNSS status callback, between fixes. */
    fun onSatellites(state: SpeedState, used: Int, visible: Int): SpeedState =
        state.copy(satsUsed = used.coerceAtLeast(0), satsVisible = visible.coerceAtLeast(0))

    /**
     * Advances the clock (call about once a second while anything is shown): ages the fix
     * for the dim/"–" states, counts trip time and drops the alert once the speed is gone.
     */
    fun onTick(state: SpeedState, nowMs: Long): SpeedState {
        if (nowMs < state.nowMs) return state
        var next = state.copy(nowMs = nowMs, trip = if (state.trip.startMs != null) state.trip.clockTo(nowMs) else state.trip)
        if (next.displaySpeedMps == null && (next.alert.over || next.alert.aboveSinceMs != null)) {
            next = next.copy(alert = next.alert.quiet(), trip = next.trip.closeOver(nowMs))
        }
        return next
    }

    /** Starts recording a fresh trip. No-op while one is recording or paused. */
    fun startTrip(state: SpeedState, nowMs: Long): SpeedState {
        if (state.trip.status != TripStatus.Idle) return state
        return state.copy(trip = started(nowMs, nowMs).trackOver(state.alert.over, nowMs), autoStartArmed = false)
    }

    fun pauseTrip(state: SpeedState, nowMs: Long): SpeedState {
        if (state.trip.status != TripStatus.Recording) return state
        val trip = state.trip.clockTo(nowMs).closeOver(nowMs).copy(status = TripStatus.Paused, clockMs = null)
        return state.copy(trip = trip)
    }

    fun resumeTrip(state: SpeedState, nowMs: Long): SpeedState {
        if (state.trip.status != TripStatus.Paused) return state
        val trip = state.trip.copy(status = TripStatus.Recording, clockMs = nowMs).trackOver(state.alert.over, nowMs)
        return state.copy(trip = trip)
    }

    /**
     * Stops the trip: returns its summary (wall-clock times from [nowEpochMs]) and an Idle
     * state. Auto-start then waits until the vehicle has stopped once, so ending a trip
     * while driving does not immediately start another. The summary is null when Idle.
     */
    fun endTrip(state: SpeedState, nowMs: Long, nowEpochMs: Long): TripEnd {
        if (state.trip.status == TripStatus.Idle) return TripEnd(state, null)
        val session = state.trip.clockTo(nowMs).closeOver(nowMs)
        val start = session.startMs ?: nowMs
        val stats = session.stats
        val summary = TripSummary(
            startEpochMs = nowEpochMs - (nowMs - start).coerceAtLeast(0),
            endEpochMs = nowEpochMs,
            durationMs = stats.elapsedMs,
            movingMs = stats.movingMs,
            distanceM = stats.distanceM,
            maxMps = stats.maxMps,
            maxAtOffsetMs = stats.maxAtOffsetMs,
            altMinM = stats.altMinM,
            altMaxM = stats.altMaxM,
            limitMps = state.settings.limitMps,
            series = session.series?.points.orEmpty(),
            overLimit = session.overLimit,
        )
        return TripEnd(state.copy(trip = TripSession(), autoStartArmed = !state.moving), summary)
    }

    /**
     * The running or paused trip as a [TripCheckpoint] at [nowMs] (elapsed clock) and
     * [nowEpochMs] (wall clock); null when Idle. Pure: the live trip is not changed.
     */
    fun checkpoint(state: SpeedState, nowMs: Long, nowEpochMs: Long): TripCheckpoint? {
        if (state.trip.status == TripStatus.Idle) return null
        val session = state.trip.clockTo(nowMs).closeOver(nowMs)
        val start = session.startMs ?: return null
        val span = (nowMs - start).coerceAtLeast(0)
        val series = session.series ?: SpeedSeries.trip(start)
        return TripCheckpoint(
            paused = session.status == TripStatus.Paused,
            startEpochMs = nowEpochMs - span,
            savedAtEpochMs = nowEpochMs,
            spanMs = span,
            stats = session.stats,
            bucketMs = series.bucketMs,
            series = series.points,
            overLimit = session.overLimit,
        )
    }

    /**
     * Picks up a checkpointed trip after the process was killed, always as Paused so the
     * user decides whether to go on. The time the app was gone (by wall clock, never
     * negative) counts like a manual pause: it widens the span, not the duration. No-op
     * unless Idle.
     */
    fun restoreTrip(state: SpeedState, checkpoint: TripCheckpoint, nowMs: Long, nowEpochMs: Long): SpeedState {
        if (state.trip.status != TripStatus.Idle) return state
        val gone = (nowEpochMs - checkpoint.savedAtEpochMs).coerceAtLeast(0)
        val start = nowMs - checkpoint.spanMs - gone
        val trip = TripSession(
            status = TripStatus.Paused,
            startMs = start,
            clockMs = null,
            stats = checkpoint.stats,
            series = SpeedSeries(start, checkpoint.bucketMs, SpeedSeries.TRIP_MAX_POINTS, null, checkpoint.series),
            overLimit = checkpoint.overLimit,
        )
        return state.copy(trip = trip, autoStartArmed = false)
    }

    /** Tap or long-press on Max. */
    fun resetMax(state: SpeedState): SpeedState =
        state.copy(trip = state.trip.copy(stats = state.trip.stats.copy(maxMps = 0.0, maxAtOffsetMs = null)))

    /** Restores a previously reset Max speed if it still exceeds any new peak recorded since reset. */
    fun restoreMax(state: SpeedState, maxMps: Double, maxAtOffsetMs: Long?): SpeedState {
        val current = state.trip.stats
        if (maxMps <= current.maxMps) return state
        return state.copy(trip = state.trip.copy(stats = current.copy(maxMps = maxMps, maxAtOffsetMs = maxAtOffsetMs)))
    }

    /** Sets the alert limit (m/s, snapped to a whole unit) or turns it off with null. */
    fun setLimit(state: SpeedState, limitMps: Double?): SpeedState =
        applySettings(state, state.settings.copy(limitMps = limitMps))

    /** Sets the limit from the dial value in the current unit; null turns it off. */
    fun setLimitInUnit(state: SpeedState, value: Int?): SpeedState =
        setLimit(state, value?.let { state.settings.unit.toMps(it.toDouble()) })

    /** ± buttons: moves the limit by whole units, starting at the unit default when off. */
    fun stepLimit(state: SpeedState, steps: Int): SpeedState =
        setLimit(state, Units.stepLimit(state.settings.limitMps, state.settings.unit, steps))

    fun setAlertVibrate(state: SpeedState, on: Boolean) = applySettings(state, state.settings.copy(alertVibrate = on))

    fun setAlertChime(state: SpeedState, on: Boolean) = applySettings(state, state.settings.copy(alertChime = on))

    /** Changes the unit and re-snaps the limit to a whole value of the new unit. */
    fun setUnit(state: SpeedState, unit: SpeedUnit) = applySettings(state, state.settings.copy(unit = unit))

    /** The unit chip: km/h → mph → kn. */
    fun cycleUnit(state: SpeedState) = setUnit(state, state.settings.unit.next())

    fun setAutoTrip(state: SpeedState, on: Boolean) = applySettings(state, state.settings.copy(autoTrip = on))

    fun setAutoPause(state: SpeedState, on: Boolean) = applySettings(state, state.settings.copy(autoPause = on))

    /** Replaces all settings at once (e.g. loaded from storage); the limit is snapped. */
    fun applySettings(state: SpeedState, settings: SpeedSettings): SpeedState {
        val limit = settings.limitMps?.takeIf { it.isFinite() && it > 0 }?.let { Units.snapLimit(settings.unit.fromMps(it), settings.unit) }
        val next = settings.copy(limitMps = limit)
        if (limit != null) return state.copy(settings = next)
        return state.copy(settings = next, alert = state.alert.quiet(), trip = state.trip.closeOver(state.nowMs))
    }

    /** Restores the persisted odometer, e.g. when the saved value loads after start-up. */
    fun restoreOdometer(state: SpeedState, meters: Double): SpeedState =
        state.copy(odometerM = meters.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: state.odometerM)

    private fun started(startMs: Long, nowMs: Long) = TripSession(
        status = TripStatus.Recording,
        startMs = startMs,
        clockMs = startMs,
        series = SpeedSeries.trip(startMs),
    ).clockTo(nowMs)

    private fun smoothAltitude(current: Double?, sample: LocationSample): Double? {
        val alt = sample.altMslM?.takeIf { it.isFinite() } ?: return current
        val vAcc = sample.vAccM ?: return current
        if (vAcc > ALTITUDE_MAX_VACC_M) return current
        return current?.let { it + ALTITUDE_ALPHA * (alt - it) } ?: alt
    }
}
