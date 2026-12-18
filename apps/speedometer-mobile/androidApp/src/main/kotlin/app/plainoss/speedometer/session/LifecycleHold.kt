package app.plainoss.speedometer.session

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** Holds [session] while this owner is started (Android activities: visible or in picture-in-picture). */
fun LifecycleOwner.holdWhileStarted(session: SpeedSession) {
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = session.hold(owner)
        override fun onStop(owner: LifecycleOwner) = session.release(owner)
    })
}
