package app.plainoss.speedometer.ui.format

import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSNumberFormatterRoundHalfEven
import platform.Foundation.currentLocale

/**
 * iOS formats numbers by the user's region settings ([NSLocale.currentLocale]), like other
 * iOS apps; [languageTag] only picks the strings.
 */
actual class LocaleNumbers actual constructor(languageTag: String) {
    private val integers = HashMap<Int, NSNumberFormatter>()
    private val decimals = HashMap<Int, NSNumberFormatter>()

    actual fun integer(value: Long, minDigits: Int): String =
        integers.getOrPut(minDigits) {
            NSNumberFormatter().apply {
                locale = NSLocale.currentLocale
                numberStyle = NSNumberFormatterDecimalStyle
                usesGroupingSeparator = false
                maximumFractionDigits = 0u
                minimumIntegerDigits = minDigits.toULong()
            }
        }.stringFromNumber(NSNumber(longLong = value)) ?: value.toString()

    actual fun decimal(value: Double, places: Int): String =
        decimals.getOrPut(places) {
            NSNumberFormatter().apply {
                locale = NSLocale.currentLocale
                numberStyle = NSNumberFormatterDecimalStyle
                usesGroupingSeparator = true
                minimumFractionDigits = places.toULong()
                maximumFractionDigits = places.toULong()
                roundingMode = NSNumberFormatterRoundHalfEven
            }
        }.stringFromNumber(NSNumber(double = value)) ?: value.toString()
}
