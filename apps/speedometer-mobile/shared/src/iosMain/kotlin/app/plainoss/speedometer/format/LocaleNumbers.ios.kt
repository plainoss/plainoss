package app.plainoss.speedometer.format

import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSNumberFormatterRoundHalfEven
import platform.Foundation.currentLocale
import platform.Foundation.localeWithLocaleIdentifier

/**
 * Formats numbers using [languageTag] (falling back to [NSLocale.currentLocale]), so in-app
 * locale overrides (e.g. RTL/Arabic snapshots) and region formats match the active SwiftUI locale.
 */
actual class LocaleNumbers actual constructor(languageTag: String) {
    private val targetLocale: NSLocale =
        languageTag.takeIf { it.isNotBlank() }?.let { NSLocale.localeWithLocaleIdentifier(it) }
            ?: NSLocale.currentLocale
    private val integers = HashMap<Int, NSNumberFormatter>()
    private val decimals = HashMap<Int, NSNumberFormatter>()

    actual fun integer(value: Long, minDigits: Int): String =
        integers.getOrPut(minDigits) {
            NSNumberFormatter().apply {
                locale = targetLocale
                numberStyle = NSNumberFormatterDecimalStyle
                usesGroupingSeparator = false
                maximumFractionDigits = 0u
                minimumIntegerDigits = minDigits.toULong()
            }
        }.stringFromNumber(NSNumber(longLong = value)) ?: value.toString()

    actual fun decimal(value: Double, places: Int): String =
        decimals.getOrPut(places) {
            NSNumberFormatter().apply {
                locale = targetLocale
                numberStyle = NSNumberFormatterDecimalStyle
                usesGroupingSeparator = true
                minimumFractionDigits = places.toULong()
                maximumFractionDigits = places.toULong()
                roundingMode = NSNumberFormatterRoundHalfEven
            }
        }.stringFromNumber(NSNumber(double = value)) ?: value.toString()
}
