package app.plainoss.speedometer.ui.format

import java.text.NumberFormat
import java.util.Locale

actual class LocaleNumbers actual constructor(languageTag: String) {
    private val locale = Locale.forLanguageTag(languageTag)
    private val integers = HashMap<Int, NumberFormat>()
    private val decimals = HashMap<Int, NumberFormat>()

    actual fun integer(value: Long, minDigits: Int): String =
        integers.getOrPut(minDigits) {
            NumberFormat.getIntegerInstance(locale).apply {
                isGroupingUsed = false
                minimumIntegerDigits = minDigits
            }
        }.format(value)

    actual fun decimal(value: Double, places: Int): String =
        decimals.getOrPut(places) {
            NumberFormat.getNumberInstance(locale).apply {
                minimumFractionDigits = places
                maximumFractionDigits = places
            }
        }.format(value)
}
