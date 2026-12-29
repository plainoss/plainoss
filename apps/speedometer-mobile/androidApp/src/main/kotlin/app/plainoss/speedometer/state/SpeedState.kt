package app.plainoss.speedometer.state

import app.plainoss.speedometer.core.FixQuality
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.MotionDetector
import app.plainoss.speedometer.core.SpeedAlert
import app.plainoss.speedometer.core.SpeedFilter
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.TripAccumulator
import app.plainoss.speedometer.core.TripStats
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.trip.OverLimitSegment
import app.plainoss.speedometer.trip.SpeedSeries

/** User choices the engine needs. The app persists them and applies changes via [SpeedActions]. */
data class SpeedSettings(
    val unit: SpeedUnit = SpeedUnit.KMH,
    /** Speed alert limit in m/s, snapped to a whole [unit]; null = alert off. */
    val limitMps: Double? = null,
    val alertVibrate: Boolean = true,
    val alertChime: Boolean = false,
    /** Start a trip automatically when moving. */
    val autoTrip: Boolean = true,
    /** Freeze moving time while stopped. */
    val autoPause: Boolean = true,
) {
    /** The limit in whole units, or null when off. */
    val limitInUnit: Int? get() = limitMps?.let { Units.limitInUnit(it, unit) }
}

enum class TripStatus {
    /** Not recording; totals still run like a resettable trip meter but nothing is saved. */
    Idle,
    Recording,
    /** Manually paused: nothing accumulates except the odometer. */
    Paused,
}

/**
 * The current trip. Offsets ([series], [overLimit], [TripStats.maxAtOffsetMs]) are
 * relative to [startMs] on the elapsed clock.
 */
data class TripSession(
    val status: TripStatus = TripStatus.Idle,
    /** Elapsed-clock start; null until the first fix or tick after a reset. */
    val startMs: Long? = null,
    /** Up to when [TripStats.elapsedMs] has been counted. */
    val clockMs: Long? = null,
    val stats: TripStats = TripStats(),
    val series: SpeedSeries? = null,
    val overLimit: List<OverLimitSegment> = emptyList(),
    /** Start offset of the over-limit stretch in progress. */
    val overSinceOffsetMs: Long? = null,
) {
    internal fun clockTo(nowMs: Long): TripSession {
        if (status == TripStatus.Paused) return this
        val start = startMs ?: nowMs
        val clock = clockMs ?: nowMs
        if (nowMs < clock) return this
        return copy(
            startMs = start,
            clockMs = nowMs,
            stats = stats.copy(elapsedMs = stats.elapsedMs + (nowMs - clock)),
            series = series ?: SpeedSeries.trip(start),
        )
    }

    internal fun trackOver(over: Boolean, nowMs: Long): TripSession {
        val start = startMs ?: return this
        val offset = nowMs - start
        return when {
            over && overSinceOffsetMs == null -> copy(overSinceOffsetMs = offset)
            !over && overSinceOffsetMs != null -> closeOver(nowMs)
            else -> this
        }
    }

    internal fun closeOver(nowMs: Long): TripSession {
        val since = overSinceOffsetMs ?: return this
        val start = startMs ?: return copy(overSinceOffsetMs = null)
        val end = (nowMs - start).coerceAtLeast(since)
        return copy(overLimit = overLimit + OverLimitSegment(since, end), overSinceOffsetMs = null)
    }
}

/**
 * Live snapshot for every surface (screen, Float, notification, HUD, PiP). Build the
 * first one with [initial]; change it only through [SpeedActions].
 *
 * The properties under "engine internals" are public for tests and debugging; the UI
 * should read the derived properties instead.
 */
data class SpeedState(
    val settings: SpeedSettings = SpeedSettings(),
    /** Latest time the engine has seen (fix or tick), elapsed clock. */
    val nowMs: Long = 0,
    val lastFix: LocationSample? = null,
    /** Filtered, zero-clamped speed at the last fix; null before any usable reading. */
    val speedMps: Double? = null,
    val satsUsed: Int? = null,
    val satsVisible: Int? = null,
    /** Smoothed altitude (EMA); null until a fix with vertical accuracy ≤ 15 m. */
    val altitudeM: Double? = null,
    /** Last trustworthy heading; see [headingStale]. */
    val headingDeg: Double? = null,
    val headingFresh: Boolean = false,
    /** Lifetime distance; restored by the app at start-up, never reset by the engine. */
    val odometerM: Double = 0.0,
    val trip: TripSession = TripSession(),
    val alert: SpeedAlert = SpeedAlert(),
    /** Last 90 s, offsets are absolute elapsed ms. */
    val recent: SpeedSeries = SpeedSeries.recent(),
    // Engine internals.
    val filter: SpeedFilter = SpeedFilter(),
    /** Accuracy of the Doppler reading behind [speedMps], for the zero clamp. */
    val dopplerAccMps: Double? = null,
    val motion: MotionDetector = MotionDetector(),
    val accumulator: TripAccumulator = TripAccumulator(),
    /** Auto-start may fire; false after a manual stop until the vehicle stops once. */
    val autoStartArmed: Boolean = true,
) {
    /** Age of the last fix; null when there was none. */
    val fixAgeMs: Long? get() = lastFix?.let { nowMs - it.elapsedMs }

    /** No fix for more than 3 s: dim the digits and show Searching. */
    val dimmed: Boolean get() = fixAgeMs?.let { it > DIM_AFTER_MS } ?: true

    /** Speed to show in m/s; null (shown as "–") with no fix or none for more than 6 s. */
    val displaySpeedMps: Double? get() = fixAgeMs?.takeIf { it <= HIDE_AFTER_MS }?.let { speedMps }

    /** [displaySpeedMps] as the whole number the digits show, in the chosen unit. */
    val displaySpeed: Int? get() = displaySpeedMps?.let(settings.unit::display)

    val quality: FixQuality get() = FixQuality.of(lastFix?.hAccM, satsUsed, dimmed)

    /** Horizontal accuracy of the last fix, for "±N m"; null with no fix. */
    val accuracyM: Double? get() = lastFix?.hAccM

    val moving: Boolean get() = motion.moving

    /** Recording but stopped: moving time and distance are frozen. */
    val autoPaused: Boolean get() = trip.status == TripStatus.Recording && settings.autoPause && !moving

    /** Show the heading dimmed (last value) when it is not current. */
    val headingStale: Boolean get() = !headingFresh || dimmed

    val tripStats: TripStats get() = trip.stats

    /** "+N over" when positive. */
    val overBy: Int get() = alert.overBy

    companion object {
        const val DIM_AFTER_MS = 3_000L
        const val HIDE_AFTER_MS = 6_000L

        /** Start-up state with persisted [settings] (limit snapped) and the saved [odometerM]. */
        fun initial(settings: SpeedSettings = SpeedSettings(), odometerM: Double = 0.0): SpeedState =
            SpeedActions.restoreOdometer(SpeedActions.applySettings(SpeedState(), settings), odometerM)
    }
}
