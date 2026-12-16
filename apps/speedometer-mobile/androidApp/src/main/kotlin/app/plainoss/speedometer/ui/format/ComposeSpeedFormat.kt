package app.plainoss.speedometer.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import androidx.compose.ui.unit.LayoutDirection
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.format.FormatStrings
import app.plainoss.speedometer.format.SpeedFormat

@Composable
fun rememberFormatStrings(): FormatStrings = FormatStrings(
    kmh = stringResource(R.string.unit_kmh),
    mph = stringResource(R.string.unit_mph),
    knots = stringResource(R.string.unit_knots),
    km = stringResource(R.string.unit_km),
    mi = stringResource(R.string.unit_mi),
    nmi = stringResource(R.string.unit_nmi),
    m = stringResource(R.string.unit_m),
    ft = stringResource(R.string.unit_ft),
    valueUnit = stringResource(R.string.format_value_unit),
    heading = stringResource(R.string.format_heading),
    compass = stringArrayResource(R.array.compass_points_8).toList(),
)

/** [SpeedFormat] for the current language and layout direction. */
@Composable
fun rememberSpeedFormat(): SpeedFormat {
    val strings = rememberFormatStrings()
    val tag = Locale.current.toLanguageTag()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(strings, tag, rtl) { SpeedFormat(strings, tag, rtl = rtl) }
}

/** "72 kilometres per hour" for screen readers. */
@Composable
fun SpeedFormat.spokenSpeed(value: Int, unit: SpeedUnit): String = pluralStringResource(
    when (unit) {
        SpeedUnit.KMH -> R.plurals.speak_speed_kmh
        SpeedUnit.MPH -> R.plurals.speak_speed_mph
        SpeedUnit.KNOTS -> R.plurals.speak_speed_knots
    },
    value,
    int(value),
)

/** Upper case by [locale]'s rules (a dotted İ in Turkish, ...). */
fun String.uppercase(locale: Locale): String = toUpperCase(locale)
