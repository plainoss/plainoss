package app.plainoss.babymonitor.platform

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

class AndroidDevice(
    private val context: Context,
    private val activities: ActivityTracker,
    private val vibration: AndroidVibration,
) : DevicePlatform {
    private val main = Handler(Looper.getMainLooper())

    private val _battery = MutableStateFlow(Battery(-1, false))
    override val battery: StateFlow<Battery> = _battery.asStateFlow()

    private val _online = MutableStateFlow(true)
    override val online: StateFlow<Boolean> = _online.asStateFlow()
    private val _networkChanges = MutableStateFlow(0L)
    override val networkChanges: StateFlow<Long> = _networkChanges.asStateFlow()

    private var screenOn = false
    private var brightness: Float? = null

    init {
        activities.onResumed { applyWindow(it) }
        // Register battery and connectivity listeners off the main thread so cold launch never stalls on system IPC.
        Executors.newSingleThreadExecutor { Thread(it, "bm-device") }.also { exec ->
            exec.execute {
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) = updateBattery(intent)
                }
                runCatching {
                    ContextCompat.registerReceiver(
                        context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
                    )?.let(::updateBattery)
                }
                runCatching {
                    val cm = context.getSystemService(ConnectivityManager::class.java)
                    _online.value = cm.activeNetwork?.let(cm::getNetworkCapabilities)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                    cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                        // The default network is another one now (or back): sockets on the old one may be dead.
                        override fun onAvailable(network: Network) {
                            _online.value = true
                            _networkChanges.update { it + 1 }
                        }
                        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                            _online.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        }
                        override fun onLost(network: Network) {
                            _online.value = false
                            _networkChanges.update { it + 1 }
                        }
                    })
                }
                exec.shutdown()
            }
        }
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        _battery.value = Battery(percent, charging)
    }

    override val deviceName: String by lazy {
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.trim()?.takeIf { it.isNotEmpty() }
            ?: Build.MODEL.trim().ifEmpty { "Android" }
    }

    override fun keepScreenOn(on: Boolean) {
        main.post {
            screenOn = on
            activities.current?.let(::applyWindow)
        }
    }

    override fun setScreenBrightness(level: Float?) {
        main.post {
            brightness = level
            activities.current?.let(::applyWindow)
        }
    }

    private fun applyWindow(activity: Activity) {
        val window = activity.window
        val hasKeepScreenOn = (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        if (screenOn != hasKeepScreenOn) {
            if (screenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val attrs = window.attributes
        val target = brightness?.coerceIn(DIM_BRIGHTNESS, 1f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (attrs.screenBrightness != target) {
            attrs.screenBrightness = target
            window.attributes = attrs
        }
    }

    /** An alert's vibration (the gentle style's): as an alarm, so also in silent mode. */
    override fun vibrate(pattern: LongArray) = vibration.vibrate(pattern, alarm = true)

    override fun nowMs(): Long = System.currentTimeMillis()
    /** Counts deep sleep too, so a phone that dozed still sees how long it has been. */
    override fun elapsedMs(): Long = android.os.SystemClock.elapsedRealtime()

    private companion object {
        /** Lowest brightness that still lets the parent see the screen when they look. */
        const val DIM_BRIGHTNESS = 0.01f
    }
}
