package app.plainoss.babymonitor.service

import android.Manifest
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.MainActivity
import app.plainoss.babymonitor.MonitorApplication
import app.plainoss.babymonitor.platform.AlarmKind
import app.plainoss.babymonitor.platform.AndroidNotifier
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The foreground services start from the visible app with the right types, update, and stop. */
@RunWith(AndroidJUnit4::class)
class SessionServiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app get() = context.applicationContext as MonitorApplication
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        app.sessionHost.stop()
        waitFor { NurseryService.instance == null && ParentService.instance == null }
        scenario.close()
    }

    private fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            instrumentation.waitForIdleSync()
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun notification(id: Int) =
        context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id }

    @Test
    fun nurseryServiceRunsWithMicrophoneAndCameraTypes() {
        app.sessionHost.startNursery("Mila")
        assertTrue(waitFor { NurseryService.instance != null && notification(AndroidNotifier.ID_NURSERY) != null })
        val service = NurseryService.instance!!
        val types = service.foregroundServiceType
        assertTrue(types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0)
        assertTrue(types and ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA != 0)
        val n = notification(AndroidNotifier.ID_NURSERY)!!.notification
        assertEquals("Listening for Mila", n.extras.getString("android.title"))
        assertEquals(1, n.actions.size)

        // Without a running engine the notification says it's still connecting; the camera type stays declared.
        app.sessionHost.updateNursery(cameraOn = true)
        assertTrue(waitFor { NurseryService.instance!!.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA != 0 })

        app.sessionHost.stop()
        assertTrue(waitFor { NurseryService.instance == null })
        assertNull(notification(AndroidNotifier.ID_NURSERY))
    }

    @Test
    fun parentServiceRunsAsMediaPlayback() {
        app.sessionHost.startParent("Mila")
        assertTrue(waitFor { ParentService.instance != null && notification(AndroidNotifier.ID_PARENT) != null })
        assertTrue(ParentService.instance!!.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK != 0)
        assertNotNull(notification(AndroidNotifier.ID_PARENT))
    }

    @Test
    fun alertNotificationShowsAndClears() {
        // While MainActivity is visible in the foreground, AlertGate suppresses the heads-up alarm notification.
        app.notifier.showAlert("Mila is crying", "Tap to listen", AlarmKind.CRY)
        instrumentation.waitForIdleSync()
        assertNull(notification(AndroidNotifier.ID_ALERT))

        // Once the app leaves the foreground, AlertGate posts the alarm notification with its 2 actions.
        scenario.moveToState(Lifecycle.State.CREATED)
        instrumentation.runOnMainSync { app.notifier.setAppVisible(false) }
        assertTrue(waitFor { notification(AndroidNotifier.ID_ALERT) != null })
        assertTrue(app.notifier.alertActive.value)
        // "I'm going" and "Pause alerts 5 min", right from the lock screen.
        assertEquals(2, notification(AndroidNotifier.ID_ALERT)!!.notification.actions.size)
        app.notifier.clearAlert()
        assertTrue(waitFor { notification(AndroidNotifier.ID_ALERT) == null })
    }
}
