package app.plainoss.suntracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.platform.StaticCamera
import app.plainoss.suntracker.platform.StaticPlatform
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.ar.ArContent
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.ar.PoseSource
import app.plainoss.suntracker.ui.charts.DayModel
import app.plainoss.suntracker.ui.charts.EventColumn
import app.plainoss.suntracker.ui.charts.YearBands
import app.plainoss.suntracker.ui.charts.YearCard
import app.plainoss.suntracker.ui.components.AboutFooter
import app.plainoss.suntracker.ui.i18n.ApplyFormatLabels
import app.plainoss.suntracker.ui.map.DayOverlay
import app.plainoss.suntracker.ui.map.MapBottomCard
import app.plainoss.suntracker.ui.map.MapController
import app.plainoss.suntracker.ui.map.ShadowPanel
import app.plainoss.suntracker.ui.map.SunOverlay
import app.plainoss.suntracker.ui.sky.SkyScreen
import app.plainoss.suntracker.ui.theme.SunTheme
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.cos

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
class SunTrackerRoborazziTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setEnglishLocale() {
        Locale.setDefault(Locale.US)
    }

    private class FakeMapController(
        private val center: GeoPoint,
        private val centerPx: Offset = Offset(618f, 920f),
        private val pxPerMeter: Float = 24f,
    ) : MapController {
        override val isReady: Boolean = true
        override val cameraVersion: Int = 1
        override val bearing: Double = 0.0
        override val offline: Boolean = false

        override fun toScreen(point: GeoPoint): Offset {
            val dLatMeters = (point.latitude - center.latitude) * 111_320.0
            val dLonMeters = (point.longitude - center.longitude) * 111_320.0 * cos(Math.toRadians(center.latitude))
            return Offset(
                centerPx.x + (dLonMeters * pxPerMeter).toFloat(),
                centerPx.y - (dLatMeters * pxPerMeter).toFloat(),
            )
        }

        override fun fromScreen(offset: Offset): GeoPoint = center
        override fun cameraTarget(): GeoPoint = center
        override fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float) = Unit
        override fun setPadding(top: Int, bottom: Int) = Unit
        override fun resetNorth() = Unit
        override fun retryStyle() = Unit
    }

    private class FakePoses(
        initialPose: CameraPose?,
        override val available: Boolean = true,
        override val compassUnreliable: Boolean = false,
    ) : PoseSource {
        override var pose by mutableStateOf(initialPose)
        override var headingOffset by mutableStateOf(0.0)
        override fun applyHeadingOffset(degrees: Double) {
            headingOffset = degrees
        }
    }

    @Test
    fun captureSkyDayLight() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 6, 21, 13, 30))
        composeRule.setContent {
            TestTheme(dark = false) {
                ApplyFormatLabels()
                SkyScreen(ui, FakeActions(ui), onOpenSearch = {}, onRequestLocationPermission = {})
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureSkyNightDark() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 21, 30))
        composeRule.setContent {
            TestTheme(dark = true) {
                ApplyFormatLabels()
                SkyScreen(ui, FakeActions(ui), onOpenSearch = {}, onRequestLocationPermission = {})
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureSkyRtl() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 14, 30))
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TestTheme(dark = false) {
                    ApplyFormatLabels()
                    SkyScreen(ui, FakeActions(ui), onOpenSearch = {}, onRequestLocationPermission = {})
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureMapOverlayAndBottomCard() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 14, 30))
        val day = DayOverlay.of(ui.sun)
        val controller = FakeMapController(ui.sun.place.point)
        composeRule.setContent {
            TestTheme(dark = false) {
                ApplyFormatLabels()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                    SunOverlay(
                        controller = controller,
                        sun = ui.sun,
                        day = day,
                        mapStyle = MapStyle.Streets,
                        followCamera = false,
                        pending = null,
                        dragPoint = null,
                        showHandle = true,
                        visible = Rect(0f, 180f, 1236f, 1750f),
                        modifier = Modifier.fillMaxSize(),
                    )
                    MapBottomCard(
                        sun = ui.sun,
                        actions = FakeActions(ui),
                        expanded = false,
                        onToggle = {},
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage(
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.0005f),
            ),
        )
    }

    @Test
    fun captureShadowPanelDark() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 12, 30))
        composeRule.setContent {
            TestTheme(dark = true) {
                ApplyFormatLabels()
                Surface(Modifier.fillMaxSize()) {
                    ShadowPanel(
                        sun = ui.sun,
                        onPoleHeight = {},
                        onUnit = {},
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureArHudAndOverlay() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 11, 28, 14, 30))
        val sun = ui.sun.sun
        val poses = FakePoses(CameraPose.fromHeadingPitch(sun.azimuth - 12.0, sun.altitude - 5.0))
        val camera = StaticCamera(initial = CameraAccess.Declined, answer = CameraAccess.Declined)
        composeRule.setContent {
            TestTheme(dark = true, platform = StaticPlatform(camera = camera, poses = poses)) {
                ApplyFormatLabels()
                ArContent(ui, FakeActions(ui), poses, CameraAccess.Declined, clock = { ui.sun.epochMillis })
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureChartsDark() {
        val ui = Fixtures.state(epochMillis = Fixtures.at(Fixtures.munich, 2026, 6, 21, 13, 30))
        val sun = ui.sun
        val model = DayModel(sun.place, sun.date)
        val graph = YearBands.compute(sun.date.year, sun.latitude, sun.longitude, sun.zoneId)
        composeRule.setContent {
            TestTheme(dark = true) {
                ApplyFormatLabels()
                SunTheme(dark = true) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            YearCard(
                                graph,
                                sun,
                                onSelectDate = {},
                                modifier = Modifier.fillMaxWidth(),
                                clock = { Fixtures.at(Fixtures.munich, 2026, 12, 17, 12, 0) },
                            )
                            EventColumn(model, sun, onScrub = {}, modifier = Modifier.fillMaxWidth())
                            AboutFooter(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }
}
