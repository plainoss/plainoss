package app.plainoss.suntracker.ui.sky

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.charts.AltitudeCard
import app.plainoss.suntracker.ui.charts.DayModel
import app.plainoss.suntracker.ui.charts.EventColumn
import app.plainoss.suntracker.ui.charts.YearBands
import app.plainoss.suntracker.ui.charts.YearCard
import app.plainoss.suntracker.ui.charts.YearGraph
import app.plainoss.suntracker.ui.components.AboutFooter
import app.plainoss.suntracker.ui.theme.SunTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The day and year charts inside the Sky details sheet: the day's altitude curve, every sun
 * event, and the year's sun graph. Always drawn in the dark theme so they sit on the ink sheet.
 */
@Composable
internal fun SkyCharts(state: SunState, actions: SunUiActions, modifier: Modifier = Modifier) {
    val place = state.place
    val date = state.date
    val model = remember(place, date) { DayModel(place, date) }
    // Only computed once the sheet is open; about a year of sun events.
    val yearGraph by produceState<YearGraph?>(null, place, date.year) {
        value = withContext(Dispatchers.Default) { YearBands.compute(date.year, place.point.latitude, place.point.longitude, place.zoneId) }
    }
    SunTheme(dark = true) {
        Column(modifier.testTag(SkyTags.CHARTS), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AltitudeCard(model, state, actions::scrubTo, Modifier.fillMaxWidth())
            YearCard(yearGraph, state, actions::selectDate, Modifier.fillMaxWidth())
            // The long list goes last so both charts stay near the top of the sheet.
            SectionTitle(stringResource(R.string.sky_sun_events_title))
            EventColumn(model, state, actions::scrubTo, Modifier.fillMaxWidth())
            AboutFooter(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}
