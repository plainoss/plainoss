package app.plainoss.foundation.compose

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.isReducedMotionEnabled
import app.plainoss.foundation.observeReducedMotion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class FoundationComposeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun isReducedMotionEnabledReadsAnimatorDurationScaleSafely() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertFalse(isReducedMotionEnabled(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(isReducedMotionEnabled(context))

        val nullResolverContext = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getContentResolver() = null
        }
        assertFalse(isReducedMotionEnabled(nullResolverContext))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun observeReducedMotionEmitsInitialAndSettingChanges() = runTest {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        val emissions = mutableListOf<Boolean>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            observeReducedMotion(context).take(2).toList(emissions)
        }
        assertEquals(listOf(false), emissions)

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        context.contentResolver.notifyChange(uri, null)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(false, true), emissions)
        job.join()
    }

    @Test
    fun observeReducedMotionHandlesNullResolverSafely() = runTest {
        val base = RuntimeEnvironment.getApplication()
        val nullResolverContext = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getContentResolver() = null
        }
        assertFalse(observeReducedMotion(nullResolverContext).first())
    }

    @Test
    fun rememberReducedMotionReactsToChangesAndOnResume() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        val lifecycleOwner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        lifecycleOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        var current = true
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                current = rememberReducedMotion()
            }
        }
        composeRule.waitForIdle()
        assertFalse(current)

        // Setting change with ContentObserver notification updates immediately.
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        context.contentResolver.notifyChange(uri, null)
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        assertTrue(current)

        // Setting change without ContentObserver notification refreshes on ON_RESUME.
        lifecycleOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        lifecycleOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        assertFalse(current)
    }

    @Test
    fun rememberWindowWidthClassUsesWindowInfoAndFallsBackToConfiguration() {
        val context = RuntimeEnvironment.getApplication()
        val config400 = Configuration(context.resources.configuration).apply { screenWidthDp = 400 }
        val config700 = Configuration(context.resources.configuration).apply { screenWidthDp = 700 }
        val config900 = Configuration(context.resources.configuration).apply { screenWidthDp = 900 }

        var containerSize by mutableStateOf(IntSize.Zero)
        var activeConfig by mutableStateOf(config700)
        var measured: WindowWidthClass? = null

        composeRule.setContent {
            val windowInfo = object : WindowInfo {
                override val isWindowFocused: Boolean = true
                override val containerSize: IntSize get() = containerSize
            }
            CompositionLocalProvider(
                LocalWindowInfo provides windowInfo,
                LocalConfiguration provides activeConfig,
            ) {
                measured = rememberWindowWidthClass()
            }
        }
        composeRule.waitForIdle()
        assertEquals(WindowWidthClass.Medium, measured)

        // Robolectric default density is 1.0f, so 900px == 900dp -> Expanded even when config says 400dp.
        containerSize = IntSize(width = 900, height = 1200)
        activeConfig = config400
        composeRule.waitForIdle()
        assertEquals(WindowWidthClass.Expanded, measured)

        // Falls back to LocalConfiguration when containerSize is zero.
        containerSize = IntSize.Zero
        activeConfig = config900
        composeRule.waitForIdle()
        assertEquals(WindowWidthClass.Expanded, measured)

        activeConfig = config400
        composeRule.waitForIdle()
        assertEquals(WindowWidthClass.Compact, measured)
    }
}
