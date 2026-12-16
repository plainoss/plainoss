package app.plainoss.speedometer.location

import app.plainoss.speedometer.core.LocationSample
import kotlinx.coroutines.flow.Flow

/** What the location permission allows. Speed needs [Precise]: approximate fixes are kilometres off. */
enum class LocationAccess { Precise, Approximate, None }

/** Satellites used in the current fix and in view, for "Searching · 4 of 11". */
data class Satellites(val used: Int, val visible: Int)

/**
 * Everything [app.plainoss.speedometer.session.SpeedSession] needs from the platform's
 * location stack: Android's LocationManager GPS provider, Core Location on iOS.
 */
interface LocationFeed {
    fun access(): LocationAccess
    fun isLocationEnabled(): Boolean

    /** Awaits any initial asynchronous system-services probe before the UI leaves its splash state. */
    suspend fun awaitReady() {}

    /** Fixes at about 1 Hz while collected; ends quietly when not permitted. */
    fun fixes(): Flow<LocationSample>

    /** Satellite counts while collected; platforms that do not report them never emit. */
    fun satellites(): Flow<Satellites>
}
