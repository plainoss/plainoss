package app.plainoss.foundation.testing

import android.app.Activity
import android.os.Bundle
import android.os.LocaleList
import androidx.test.runner.AndroidJUnitRunner
import java.util.Locale

/**
 * Runs the UI tests in English whatever language the device uses, since they assert on the
 * English strings. Only the test process changes; the device settings stay as they are.
 */
class EnglishTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        useEnglish()
        super.onCreate(arguments)
    }

    // Launching an activity applies the device configuration again, which resets the default.
    override fun callActivityOnCreate(activity: Activity, icicle: Bundle?) {
        useEnglish()
        super.callActivityOnCreate(activity, icicle)
    }

    private fun useEnglish() {
        LocaleList.setDefault(LocaleList(Locale.US))
    }
}
