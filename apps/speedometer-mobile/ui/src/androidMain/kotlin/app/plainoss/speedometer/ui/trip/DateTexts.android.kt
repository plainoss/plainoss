package app.plainoss.speedometer.ui.trip

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
actual fun rememberDateTexts(languageTag: String): DateTexts {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, languageTag) {
        val locale = Locale.forLanguageTag(languageTag)
        val day = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale)
        // Follows the user's 12- or 24-hour setting.
        val time = DateFormat.getTimeFormat(context)
        object : DateTexts {
            override fun day(epochMs: Long): String = day.format(Date(epochMs))
            override fun time(epochMs: Long): String = time.format(Date(epochMs))
        }
    }
}
