package app.plainoss.arruler.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.ar.ScreenPoint
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.core.ClipPoint
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.HistoryLimit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.platform.ArSession
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.platform.MeasurementSharing
import app.plainoss.arruler.platform.MeasurementStore
import app.plainoss.arruler.platform.RulerPlatform
import app.plainoss.arruler.state.RulerUiState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class FakeArSession : ArSession {
    override var mode: MeasurementMode = MeasurementMode.DISTANCE
    override fun requestAddPoint() = Unit
    override fun requestAddPoint(x: Float, y: Float) = Unit
    override fun closeArea() = Unit
    override fun undo() = Unit
    override fun clear() = Unit
    override fun requestSelectPoint(index: Int) = Unit
    override fun requestCancelSelection() = Unit
    override fun requestCapture(callback: (Result<ArCapture>) -> Unit) = Unit
    override fun cancelCapture() = Unit

    @Composable
    override fun CameraView(modifier: Modifier) {
        Canvas(modifier) {
            drawRect(
                Brush.verticalGradient(
                    listOf(Color(0xFF28322C), Color(0xFF1A221D), Color(0xFF141A16))
                )
            )
            // Subtle perspective floor grid so AR overlays look grounded in snapshots.
            val step = size.width / 8f
            for (i in 0..8) {
                val x = i * step
                drawLine(Color(0x22FFFFFF), Offset(x, size.height * 0.25f), Offset(x, size.height * 0.78f), 1f)
            }
            for (j in 2..7) {
                val y = size.height * (j / 10f)
                drawLine(Color(0x22FFFFFF), Offset(0f, y), Offset(size.width, y), 1f)
            }
        }
    }
}

private class FakeMeasurementStore(
    private var records: List<MeasurementRecord> = emptyList(),
) : MeasurementStore {
    override val needsHistoryLimitChoice: Boolean = false
    override val historyLimit: Int = HistoryLimit.DEFAULT_RECORDS
    override var unit: DistanceUnit = DistanceUnit.METERS
    override var angleUnit: AngleUnit = AngleUnit.DEGREES
    override var permissionAsked: Boolean = true

    override fun loadHistory(): List<MeasurementRecord> = records
    override fun saveHistory(records: List<MeasurementRecord>, limit: Int?): List<MeasurementRecord> {
        this.records = records.take(limit ?: historyLimit)
        return this.records
    }

    override suspend fun saveMeasurement(
        record: MeasurementRecord,
        capture: ArCapture?,
        density: Density,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord> = saveHistory(listOf(record) + history, limit)

    override fun loadPhotoImage(id: String, maxSize: Int): ImageBitmap? = null
}

private class FakeMeasurementSharing : MeasurementSharing {
    override fun copyText(text: String, label: String) = Unit
    override fun shareText(text: String, chooserTitle: String) = Unit
    override suspend fun sharePhoto(record: MeasurementRecord) = Unit
}

private class FakeRulerPlatform(
    records: List<MeasurementRecord> = emptyList(),
) : RulerPlatform {
    override val appName: String = "AR Ruler"
    override val developerTools: Boolean = false
    override val ar: ArSession = FakeArSession()
    override val store: MeasurementStore = FakeMeasurementStore(records)
    override val sharing: MeasurementSharing = FakeMeasurementSharing()

    @Composable
    override fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit = { onResult(true) }

    override fun openAppSettings() = Unit
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
class RulerRoborazziTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val width = 1080
    private val height = 2400

    private fun sampleRecords(): List<MeasurementRecord> = listOf(
        MeasurementRecord(
            id = "rec-1",
            timestamp = 1_760_000_000_000L,
            mode = MeasurementMode.DISTANCE,
            value = 1.42,
            unit = DistanceUnit.METERS,
            angleUnit = AngleUnit.DEGREES,
            points = listOf(Point3D.ZERO, Point3D(1.42, 0.0, 0.0)),
            label = "Kitchen counter",
            hasPhoto = false,
        ),
        MeasurementRecord(
            id = "rec-2",
            timestamp = 1_760_000_060_000L,
            mode = MeasurementMode.AREA,
            value = 12.0,
            unit = DistanceUnit.METERS,
            angleUnit = AngleUnit.DEGREES,
            points = listOf(
                Point3D.ZERO,
                Point3D(4.0, 0.0, 0.0),
                Point3D(4.0, 0.0, 3.0),
                Point3D(0.0, 0.0, 3.0),
            ),
            label = "Living room rug",
            hasPhoto = false,
        ),
        MeasurementRecord(
            id = "rec-3",
            timestamp = 1_760_000_120_000L,
            mode = MeasurementMode.ANGLE,
            value = 90.0,
            unit = DistanceUnit.METERS,
            angleUnit = AngleUnit.DEGREES,
            points = listOf(Point3D(1.0, 0.0, 0.0), Point3D.ZERO, Point3D(0.0, 0.0, 1.0)),
            label = "Wall corner",
            hasPhoto = false,
        ),
    )

    private fun renderApp(state: RulerUiState, rtl: Boolean = false) {
        val platform = FakeRulerPlatform(state.history)
        composeRule.setContent {
            val dir = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(
                LocalRulerPlatform provides platform,
                LocalLayoutDirection provides dir,
            ) {
                RulerApp(state = state, onAction = {})
            }
        }
    }

    @Test
    fun captureDistanceMode() {
        val frame = ArFrame(
            points = listOf(Point3D.ZERO, Point3D(1.42, 0.0, 0.0)),
            projectedPoints = listOf(ScreenPoint(280f, 1080f), ScreenPoint(800f, 1080f)),
            target = Point3D(0.71, 0.0, 0.0),
            targetScreen = ScreenPoint(540f, 1200f),
            tracking = true,
            status = ArText.ArStatusSurfaceFound,
            width = width,
            height = height,
            mode = MeasurementMode.DISTANCE,
            clipPoints = listOf(
                ClipPoint(-0.48, 0.1, 0.0, 1.0),
                ClipPoint(0.48, 0.1, 0.0, 1.0),
            ),
            targetClipPoint = ClipPoint(0.0, 0.0, 0.0, 1.0),
        )
        renderApp(
            RulerUiState(
                mode = MeasurementMode.DISTANCE,
                cameraGranted = true,
                permissionAsked = true,
                frame = frame,
            )
        )
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun capturePathModeExpanded() {
        val frame = ArFrame(
            points = listOf(Point3D.ZERO, Point3D(1.5, 0.0, 0.0), Point3D(1.5, 0.0, 2.0)),
            projectedPoints = listOf(
                ScreenPoint(220f, 1120f),
                ScreenPoint(540f, 940f),
                ScreenPoint(860f, 1100f),
            ),
            target = Point3D(0.5, 0.0, 2.0),
            targetScreen = ScreenPoint(540f, 1280f),
            tracking = true,
            status = ArText.ArStatusSurfaceFound,
            width = width,
            height = height,
            mode = MeasurementMode.PATH,
            clipPoints = listOf(
                ClipPoint(-0.58, 0.08, 0.0, 1.0),
                ClipPoint(0.0, 0.22, 0.0, 1.0),
                ClipPoint(0.58, 0.10, 0.0, 1.0),
            ),
            targetClipPoint = ClipPoint(0.0, -0.08, 0.0, 1.0),
        )
        renderApp(
            RulerUiState(
                mode = MeasurementMode.PATH,
                cameraGranted = true,
                permissionAsked = true,
                frame = frame,
                detailsExpanded = true,
            )
        )
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureAreaModeClosed() {
        val frame = ArFrame(
            points = listOf(
                Point3D.ZERO,
                Point3D(4.0, 0.0, 0.0),
                Point3D(4.0, 0.0, 3.0),
                Point3D(0.0, 0.0, 3.0),
            ),
            projectedPoints = listOf(
                ScreenPoint(280f, 880f),
                ScreenPoint(800f, 880f),
                ScreenPoint(840f, 1280f),
                ScreenPoint(240f, 1280f),
            ),
            target = Point3D(2.0, 0.0, 1.5),
            targetScreen = ScreenPoint(540f, 1200f),
            tracking = true,
            status = ArText.ArStatusSurfaceFound,
            width = width,
            height = height,
            mode = MeasurementMode.AREA,
            clipPoints = listOf(
                ClipPoint(-0.48, 0.26, 0.0, 1.0),
                ClipPoint(0.48, 0.26, 0.0, 1.0),
                ClipPoint(0.56, -0.06, 0.0, 1.0),
                ClipPoint(-0.56, -0.06, 0.0, 1.0),
            ),
            targetClipPoint = ClipPoint(0.0, 0.0, 0.0, 1.0),
            areaClosed = true,
        )
        renderApp(
            RulerUiState(
                mode = MeasurementMode.AREA,
                cameraGranted = true,
                permissionAsked = true,
                frame = frame,
            )
        )
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureAngleMode() {
        val frame = ArFrame(
            points = listOf(Point3D(1.0, 0.0, 0.0), Point3D.ZERO, Point3D(0.0, 0.0, 1.0)),
            projectedPoints = listOf(
                ScreenPoint(280f, 1180f),
                ScreenPoint(540f, 920f),
                ScreenPoint(800f, 1180f),
            ),
            target = Point3D.ZERO,
            targetScreen = ScreenPoint(540f, 1200f),
            tracking = true,
            status = ArText.ArStatusSurfaceFound,
            width = width,
            height = height,
            mode = MeasurementMode.ANGLE,
            clipPoints = listOf(
                ClipPoint(-0.48, 0.02, 0.0, 1.0),
                ClipPoint(0.0, 0.24, 0.0, 1.0),
                ClipPoint(0.48, 0.02, 0.0, 1.0),
            ),
            targetClipPoint = ClipPoint(0.0, 0.0, 0.0, 1.0),
        )
        renderApp(
            RulerUiState(
                mode = MeasurementMode.ANGLE,
                cameraGranted = true,
                permissionAsked = true,
                frame = frame,
            )
        )
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureHistorySheet() {
        val records = sampleRecords()
        val platform = FakeRulerPlatform(records)
        composeRule.setContent {
            CompositionLocalProvider(LocalRulerPlatform provides platform) {
                MaterialTheme(colorScheme = RulerColors) {
                    Surface(
                        Modifier.fillMaxSize(),
                        color = Panel,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Box(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                            HistorySheet(
                                records = records,
                                limit = HistoryLimit.DEFAULT_RECORDS,
                                onRename = { _, _ -> },
                                copy = {},
                                share = {},
                                onDelete = {},
                                onClear = {},
                            )
                        }
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }

    @Test
    fun captureSettingsSheet() {
        val state = RulerUiState(
            history = sampleRecords(),
            historyLimit = 20,
            angleUnit = AngleUnit.DEGREES,
        )
        composeRule.setContent {
            MaterialTheme(colorScheme = RulerColors) {
                Surface(
                    Modifier.fillMaxSize(),
                    color = Panel,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                        SettingsSheetContent(
                            state = state,
                            developerTools = false,
                            usesGoogleArServices = true,
                            onOpenUri = {},
                            onAction = {},
                        )
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage()
    }
}
