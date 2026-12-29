package app.plainoss.suntracker.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.platform.StaticPlatform
import app.plainoss.suntracker.platform.SunPlatform
import app.plainoss.suntracker.ui.theme.SunTheme
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunActions
import app.plainoss.suntracker.state.SunState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/** Deterministic places and state for UI tests; no network, clock or sensors involved. */
object Fixtures {
    val munich = Place("Munich", "Marienplatz, Bavaria, Germany", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    val tromso = Place("Tromsø", "Troms, Norway", GeoPoint(69.6492, 18.9553), "Europe/Oslo")
    val sydney = Place("Sydney", "New South Wales, Australia", GeoPoint(-33.8568, 151.2153), "Australia/Sydney")

    fun at(place: Place, y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.of(place.zoneId)).toEpochMilliseconds()

    fun state(
        place: Place = munich,
        epochMillis: Long = at(place, 2026, 11, 28, 14, 30),
        followNow: Boolean = false,
        recents: List<Place> = listOf(tromso, sydney),
        favorites: List<Place> = listOf(sydney),
    ) = AppUiState(
        sun = SunState(place, PlaceSource.Saved, epochMillis, followNow, poleHeightMeters = 2.0, unit = LengthUnit.Meters),
        recents = recents,
        favorites = favorites,
        ready = true,
    )
}

/** Records calls and applies them to an in-memory state, like the real view model. */
class FakeActions(initial: AppUiState = Fixtures.state()) : SunUiActions {
    var ui: AppUiState = initial
        private set
    val calls = mutableListOf<String>()
    var searchResults: List<Place> = listOf(Fixtures.tromso, Fixtures.sydney)

    override fun scrubTo(epochMillis: Long) { calls += "scrubTo"; ui = ui.copy(sun = SunActions.scrubTo(ui.sun, epochMillis)) }
    override fun backToNow() { calls += "backToNow"; ui = ui.copy(sun = SunActions.backToNow(ui.sun, ui.sun.epochMillis)) }
    override fun selectDate(date: LocalDate) { calls += "selectDate:$date"; ui = ui.copy(sun = SunActions.selectDate(ui.sun, date)) }
    override fun selectPlace(place: Place, source: PlaceSource) { calls += "selectPlace:${place.name}"; ui = ui.copy(sun = SunActions.selectPlace(ui.sun, place, source, ui.sun.epochMillis)) }
    override fun useDeviceLocation() { calls += "useDeviceLocation" }
    override fun setPoleHeight(meters: Double) { calls += "setPoleHeight"; ui = ui.copy(sun = SunActions.setPoleHeight(ui.sun, meters)) }
    override fun setUnit(unit: LengthUnit) { calls += "setUnit:$unit"; ui = ui.copy(sun = SunActions.setUnit(ui.sun, unit)) }
    override fun toggleFavorite(place: Place) { calls += "toggleFavorite:${place.name}" }
    override fun removeRecent(place: Place) { calls += "removeRecent:${place.name}" }
    override fun setMapStyle(style: MapStyle) { calls += "setMapStyle:$style"; ui = ui.copy(mapStyle = style) }
    override suspend fun search(query: String): List<Place> { calls += "search:$query"; return searchResults }
    override suspend fun placeAt(point: GeoPoint): Place { calls += "placeAt"; return Place("Dropped pin", "Test", point, "Europe/Berlin") }
}

/** Shows [content] in the app theme with a [StaticPlatform] (or the one given), like the app's root. */
@Composable
fun TestTheme(
    dark: Boolean = isSystemInDarkTheme(),
    platform: SunPlatform = StaticPlatform(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSunPlatform provides platform) { SunTheme(dark, content) }
}

/**
 * Evaluates composable text helpers in a real composition and returns what [block] produced.
 * Call once per test, since a compose rule takes content only once.
 */
fun <T> ComposeContentTestRule.evaluate(block: @Composable () -> T): T {
    var value: Any? = Unset
    setContent { TestTheme { value = block() } }
    waitForIdle()
    check(value !== Unset) { "Nothing was composed" }
    @Suppress("UNCHECKED_CAST")
    return value as T
}

private object Unset
