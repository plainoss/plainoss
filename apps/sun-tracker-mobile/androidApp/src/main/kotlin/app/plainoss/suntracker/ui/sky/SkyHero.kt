package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.i18n.bidiIsolate
import app.plainoss.suntracker.ui.theme.Names
import app.plainoss.suntracker.ui.theme.TabularNumbers
import kotlin.math.min

/** Hero time size at 100% font scale; larger than displayLarge's 57 sp so the time leads the screen. */
private val HeroFontSize = 84.sp

/**
 * Largest rendered hero size. At big font scales the time stops growing here so it still fits
 * one line on a narrow phone; everything else keeps scaling with the user's setting.
 */
private val HeroMaxSize = 112.dp

/** Large selected time, phase name and a one-line readout of where the sun is. */
@Composable
internal fun SkyHero(state: SunState, chrome: SkyChrome, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val heroSize = with(density) { min(HeroFontSize.toPx(), HeroMaxSize.toPx()).toSp() }
    val sun = state.sun
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics(mergeDescendants = true) {}) {
        Text(
            state.timeText(),
            style = MaterialTheme.typography.displayLarge.merge(TabularNumbers).copy(fontSize = heroSize, lineHeight = heroSize * 1.05f),
            color = chrome.content,
            maxLines = 1,
            modifier = Modifier.testTag(SkyTags.TIME),
        )
        Text(
            Names.phase(state.phase),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
            color = chrome.content,
            modifier = Modifier.testTag(SkyTags.PHASE),
        )
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val readout = MaterialTheme.typography.bodyMedium.merge(TabularNumbers)
            val muted = chrome.content.copy(alpha = 0.82f)
            val altitude = bidiIsolate(
                if (sun.altitude >= 0) {
                    stringResource(R.string.sky_altitude_above, Format.degrees(sun.altitude))
                } else {
                    stringResource(R.string.sky_altitude_below, Format.degrees(-sun.altitude))
                },
            )
            Text(altitude, style = readout, color = muted)
            Text(bidiIsolate("${Format.degrees(sun.azimuth, 0)} ${Format.compass(sun.azimuth)}"), style = readout, color = muted)
            state.shadow?.let { Text(bidiIsolate(stringResource(R.string.sky_shadow, Format.length(it.length, state.unit))), style = readout, color = muted) }
        }
    }
}
