package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.ui.components.PreviewActions
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.plainoss.suntracker.state.SunUiState
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.platform.StaticPlatform
import androidx.compose.ui.tooling.preview.Preview
import app.plainoss.suntracker.SunViewModel
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.theme.SunTheme
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/** Fixed places and times for previews; no clock, network or sensors. */
private object SkyPreviewData {
    val munich = Place("Munich", "Marienplatz, Bavaria, Germany", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    val tromso = Place("Tromsø", "Troms, Norway", GeoPoint(69.6492, 18.9553), "Europe/Oslo")

    fun state(place: Place, month: Int, day: Int, hour: Int, minute: Int, favorite: Boolean = false) = SunUiState(
        sun = SunState(
            place = place,
            placeSource = PlaceSource.Saved,
            epochMillis = LocalDateTime(2026, month, day, hour, minute).toInstant(TimeZone.of(place.zoneId)).toEpochMilliseconds(),
            followNow = false,
            poleHeightMeters = SunState.DEFAULT_POLE_HEIGHT_M,
            unit = LengthUnit.Meters,
        ),
        favorites = if (favorite) listOf(place) else emptyList(),
        ready = true,
    )
}


@Composable
private fun SkyPreview(ui: SunUiState, dark: Boolean) {
    CompositionLocalProvider(LocalSunPlatform provides StaticPlatform()) {
        SunTheme(dark = dark) { SkyScreen(ui, PreviewActions, onOpenSearch = {}, onRequestLocationPermission = {}) }
    }
}

@Preview(name = "Munich afternoon · light", showSystemUi = true)
@Composable
private fun MunichAfternoonLight() = SkyPreview(SkyPreviewData.state(SkyPreviewData.munich, 11, 28, 14, 30, favorite = true), dark = false)

@Preview(name = "Munich afternoon · dark", showSystemUi = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MunichAfternoonDark() = SkyPreview(SkyPreviewData.state(SkyPreviewData.munich, 11, 28, 14, 30), dark = true)

@Preview(name = "Munich golden hour", showSystemUi = true)
@Composable
private fun MunichGoldenHour() = SkyPreview(SkyPreviewData.state(SkyPreviewData.munich, 11, 28, 15, 55), dark = false)

@Preview(name = "Tromsø polar night", showSystemUi = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TromsoPolarNight() = SkyPreview(SkyPreviewData.state(SkyPreviewData.tromso, 12, 15, 11, 45), dark = true)

@Preview(name = "Tromsø midnight sun", showSystemUi = true)
@Composable
private fun TromsoMidnightSun() = SkyPreview(SkyPreviewData.state(SkyPreviewData.tromso, 6, 21, 23, 30), dark = false)

@Preview(name = "Fallback place", showSystemUi = true)
@Composable
private fun FallbackPlace() = SkyPreview(SkyPreviewData.state(SunViewModel.FALLBACK_PLACE, 11, 28, 12, 0), dark = false)

@Preview(name = "Large font", showSystemUi = true, fontScale = 2f)
@Composable
private fun LargeFont() = SkyPreview(SkyPreviewData.state(SkyPreviewData.munich, 11, 28, 14, 30), dark = false)
