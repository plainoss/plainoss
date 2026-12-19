package app.plainoss.speedometer.ui.trip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970

/** Uses the user's region settings ([NSLocale.currentLocale]); "j" follows the 12- or 24-hour choice. */
@Composable
actual fun rememberDateTexts(languageTag: String): DateTexts = remember(languageTag) {
    fun formatter(template: String) = NSDateFormatter().apply {
        locale = NSLocale.currentLocale
        setLocalizedDateFormatFromTemplate(template)
    }
    val day = formatter("EEEdMMM")
    val time = formatter("jmm")
    object : DateTexts {
        override fun day(epochMs: Long): String = day.stringFromDate(date(epochMs))
        override fun time(epochMs: Long): String = time.stringFromDate(date(epochMs))
    }
}

private fun date(epochMs: Long): NSDate = NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)
