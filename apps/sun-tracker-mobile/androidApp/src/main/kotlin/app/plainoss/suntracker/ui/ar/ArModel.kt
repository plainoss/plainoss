package app.plainoss.suntracker.ui.ar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.sky.SkyPalette
import app.plainoss.suntracker.state.SunState
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val NOW_REFRESH_MILLIS = 30_000L

/**
 * Builds the overlay content for [state]. The day's path is sampled only when the place or
 * date changes; scrubbing the time just moves the sun and its label.
 */
@Composable
fun rememberOverlayModel(state: SunState, paintSky: Boolean, clock: () -> Long): OverlayModel {
    val path = remember(state.place.key, state.date) { SunPath.of(state.day, state.latitude, state.longitude, state.zoneId) }
    val now by produceState(clock(), clock) {
        while (true) {
            delay(NOW_REFRESH_MILLIS)
            value = clock()
        }
    }
    val sun = Direction(state.sun.azimuth, state.sun.altitude)
    val nowSun = remember(state.followNow, now, state.place.key) {
        if (state.followNow) null else SolarCalculator.position(now, state.latitude, state.longitude).let { Direction(it.azimuth, it.altitude) }
    }?.takeUnless { abs(wrap180(it.azimuth - sun.azimuth)) < 0.3 && abs(it.altitude - sun.altitude) < 0.3 }
    val sky = if (paintSky) PaintedSky.from(SkyPalette.forAltitude(state.sun.altitude)) else null
    return OverlayModel(path, sun, state.timeText(), nowSun, sky)
}
