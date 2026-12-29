package app.plainoss.speedometer

import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LatLon
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.state.SpeedActions
import app.plainoss.speedometer.state.SpeedState

/** Small deterministic PRNG (xorshift64*) so traces with jitter are reproducible. */
class SeededRandom(seed: Long) {
    private var state = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed

    fun nextLong(): Long {
        var x = state
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        state = x
        return x * 0x2545F4914F6CDD1DL
    }

    /** Uniform in [0, 1). */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()

    /** Uniform in [-amplitude, amplitude]. */
    fun jitter(amplitude: Double): Double = (nextDouble() * 2 - 1) * amplitude
}

/** Builders for synthetic GNSS traces: a straight eastbound road starting in Munich. */
object Traces {
    val ORIGIN = LatLon(48.137, 11.575)
    const val T0 = 1_000_000L

    fun fix(
        elapsedMs: Long,
        at: LatLon = ORIGIN,
        speedMps: Double? = null,
        speedAccMps: Double? = 0.5,
        hAccM: Double = 4.0,
        bearingDeg: Double? = null,
        bearingAccDeg: Double? = 5.0,
        altMslM: Double? = null,
        vAccM: Double? = null,
        satsUsed: Int? = 10,
        satsVisible: Int? = 14,
    ) = LocationSample(
        elapsedMs = elapsedMs,
        lat = at.lat,
        lon = at.lon,
        hAccM = hAccM,
        speedMps = speedMps,
        speedAccMps = if (speedMps == null) null else speedAccMps,
        bearingDeg = bearingDeg,
        bearingAccDeg = bearingAccDeg,
        altMslM = altMslM,
        vAccM = vAccM,
        satsUsed = satsUsed,
        satsVisible = satsVisible,
    )

    /**
     * One fix per second for [seconds] + 1 fixes along an eastbound road. [speedAt] gives the
     * true speed at second t; positions integrate it (trapezoid). Optional jitter on
     * positions (meters, random direction) and Doppler speed; [skip] drops fixes (tunnels).
     */
    fun drive(
        seconds: Int,
        speedAt: (Int) -> Double,
        startMs: Long = T0,
        startDistanceM: Double = 0.0,
        rng: SeededRandom? = null,
        positionJitterM: Double = 0.0,
        speedJitterMps: Double = 0.0,
        doppler: Boolean = true,
        speedAccMps: Double? = 0.5,
        hAccM: Double = 4.0,
        skip: (Int) -> Boolean = { false },
        altitude: ((Int) -> Double)? = null,
    ): List<LocationSample> {
        val out = ArrayList<LocationSample>()
        var distance = startDistanceM
        for (t in 0..seconds) {
            if (t > 0) distance += (speedAt(t - 1) + speedAt(t)) / 2
            if (skip(t)) continue
            var p = Geo.destination(ORIGIN.lat, ORIGIN.lon, 90.0, distance)
            if (rng != null && positionJitterM > 0) {
                p = Geo.destination(p.lat, p.lon, rng.nextDouble() * 360, rng.nextDouble() * positionJitterM)
            }
            val v = speedAt(t)
            val measured = if (rng != null && speedJitterMps > 0) (v + rng.jitter(speedJitterMps)).coerceAtLeast(0.0) else v
            out += fix(
                elapsedMs = startMs + t * 1000L,
                at = p,
                speedMps = if (doppler) measured else null,
                speedAccMps = speedAccMps,
                hAccM = hAccM,
                bearingDeg = if (v > 0) 90.0 else null,
                altMslM = altitude?.invoke(t),
                vAccM = altitude?.let { 5.0 },
            )
        }
        return out
    }

    /** Feeds [samples] in order, ticking the clock at each fix like the app does. */
    fun run(state: SpeedState, samples: List<LocationSample>): SpeedState =
        samples.fold(state) { s, sample -> SpeedActions.onTick(SpeedActions.onSample(s, sample), sample.elapsedMs) }

    /** Like [run] but records every intermediate state. */
    fun history(state: SpeedState, samples: List<LocationSample>): List<SpeedState> =
        samples.runningFold(state) { s, sample -> SpeedActions.onSample(s, sample) }.drop(1)
}
