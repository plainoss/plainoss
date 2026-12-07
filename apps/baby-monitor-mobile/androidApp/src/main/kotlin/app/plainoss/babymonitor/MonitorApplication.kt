package app.plainoss.babymonitor

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.plainoss.babymonitor.media.AndroidMedia
import app.plainoss.babymonitor.media.YamnetClassifier
import app.plainoss.babymonitor.platform.ActivityTracker
import app.plainoss.babymonitor.platform.AndroidDevice
import app.plainoss.babymonitor.platform.AndroidDeviceKeys
import app.plainoss.babymonitor.platform.AndroidNotifier
import app.plainoss.babymonitor.platform.AndroidPermissions
import app.plainoss.babymonitor.platform.AndroidSessionHost
import app.plainoss.babymonitor.platform.AndroidSound
import app.plainoss.babymonitor.platform.AndroidVibration
import app.plainoss.babymonitor.platform.EncryptedStore
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.platform.PrefsStore
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.ui.LocalizedAlertStrings
import app.plainoss.babymonitor.ui.LocalizedNoticeStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Owns the process-wide [AppController] and the Android platform layer. */
class MonitorApplication : Application() {
    /** Process-wide scope for the session engines; lives as long as the process. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var activities: ActivityTracker
        private set
    lateinit var notifier: AndroidNotifier
        private set
    /** Texts of the ongoing notifications and their buttons, translated once loaded. */
    val noticeStrings = LocalizedNoticeStrings()
    lateinit var sessionHost: AndroidSessionHost
        private set
    lateinit var permissions: AndroidPermissions
        private set
    lateinit var media: AndroidMedia
        private set
    lateinit var platform: Platform
        private set
    lateinit var controller: AppController
        private set

    private val _pendingPairingLink = MutableStateFlow<String?>(null)

    /**
     * A pairing link (https://babymonitor.plainoss.app/p#bm1:…) the app was opened with, for the pairing screen.
     * The UI parses it with `PairingInvite.parse` and calls [consumePairingLink] once handled.
     */
    val pendingPairingLink: StateFlow<String?> = _pendingPairingLink.asStateFlow()

    fun offerPairingLink(link: String) {
        _pendingPairingLink.value = link
        controller.offerPairingLink(link)
    }

    fun consumePairingLink() {
        _pendingPairingLink.value = null
    }

    private val _stopRequested = MutableStateFlow(false)

    /** A notification's Stop action (either phone): the activity asks for confirmation before stopping. */
    val stopRequested: StateFlow<Boolean> = _stopRequested.asStateFlow()

    fun requestStop(requested: Boolean) {
        _stopRequested.value = requested
    }

    override fun onCreate() {
        super.onCreate()
        activities = ActivityTracker(this)
        notifier = AndroidNotifier(this, noticeStrings)
        // Translated notification texts, also when the system restarts a session without showing the UI.
        scope.launch { runCatching { LocalizedAlertStrings.load() } }
        sessionHost = AndroidSessionHost(this, notifier)
        permissions = AndroidPermissions(this, activities)
        media = AndroidMedia(this)
        if (BuildConfig.DEBUG) registerTestToneReceiver()
        val vibration = AndroidVibration(this)
        val androidDevice = AndroidDevice(this, activities, vibration)
        val androidSound = AndroidSound(this, vibration)
        val app = this
        platform = object : Platform {
            override val media = app.media
            override val sound = androidSound
            override val device = androidDevice
            override val storage = PrefsStore(app, "settings")
            override val secure = EncryptedStore(app, "secure")
            override val keys = AndroidDeviceKeys()
            override val session = app.sessionHost
            override val notifier = app.notifier
            override val permissions = app.permissions
            override val classifier = YamnetClassifier(app)
        }
        controller = AppController(
            scope = scope,
            platform = platform,
            serverUrl = BuildConfig.SIGNAL_URL,
            // Android keeps the parent's socket alive in a foreground service; no need for a silent call.
            keepCallInBackground = false,
            strings = LocalizedAlertStrings(),
        )

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                notifier.setAppVisible(true)
                controller.setInBackground(false)
            }
            override fun onStop(owner: LifecycleOwner) {
                notifier.setAppVisible(false)
                controller.setInBackground(true)
            }
        })
    }

    /**
     * Debug builds only: replaces what WebRTC sends with a tone, for testing talk-back and live sound on emulators
     * without a working microphone:
     * `adb shell am broadcast -a app.plainoss.babymonitor.TEST_TONE --ef hz 440 -p app.plainoss.babymonitor.debug` (0 = off).
     */
    private fun registerTestToneReceiver() {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                media.testToneHz = intent.getFloatExtra("hz", 0f).toDouble()
                android.util.Log.i("BabyMonitor", "test tone ${media.testToneHz} Hz")
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this, receiver, android.content.IntentFilter("app.plainoss.babymonitor.TEST_TONE"),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
    }
}
