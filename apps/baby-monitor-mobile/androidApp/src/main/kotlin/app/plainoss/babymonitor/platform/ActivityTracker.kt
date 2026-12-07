package app.plainoss.babymonitor.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

/** Knows the resumed activity, for the platform calls that need a window (screen dimming, permission prompts). */
class ActivityTracker(app: Application) {
    private var ref = WeakReference<Activity>(null)
    private val listeners = mutableListOf<(Activity) -> Unit>()

    val current: Activity? get() = ref.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    /** Called on the main thread whenever an activity resumes (re-applies window state). */
    fun onResumed(listener: (Activity) -> Unit) {
        listeners += listener
    }

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                ref = WeakReference(activity)
                listeners.forEach { it(activity) }
            }
            override fun onActivityDestroyed(activity: Activity) {
                if (ref.get() === activity) ref = WeakReference(null)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }
}
