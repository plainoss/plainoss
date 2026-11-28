package app.plainoss.suntracker.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The app's small line-icon set, drawn on a 24-unit grid with 1.8 strokes. Kept in-app so
 * the APK does not need the large Material icons artifact.
 */
object AppIcons {
    private fun icon(
        name: String,
        filled: Boolean = false,
        autoMirror: Boolean = false,
        block: PathBuilder.() -> Unit,
    ): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            path(
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = if (filled) null else SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    val Sun = icon("Sun") {
        moveTo(12f, 8f); arcToRelative(4f, 4f, 0f, true, true, 0f, 8f); arcToRelative(4f, 4f, 0f, true, true, 0f, -8f); close()
        moveTo(12f, 2.5f); verticalLineTo(4.5f); moveTo(12f, 19.5f); verticalLineTo(21.5f)
        moveTo(2.5f, 12f); horizontalLineTo(4.5f); moveTo(19.5f, 12f); horizontalLineTo(21.5f)
        moveTo(5.3f, 5.3f); lineTo(6.7f, 6.7f); moveTo(17.3f, 17.3f); lineTo(18.7f, 18.7f)
        moveTo(5.3f, 18.7f); lineTo(6.7f, 17.3f); moveTo(17.3f, 6.7f); lineTo(18.7f, 5.3f)
    }
    val Map = icon("Map") {
        moveTo(3.5f, 6f); lineTo(9f, 3.8f); lineTo(15f, 6.2f); lineTo(20.5f, 4f); verticalLineTo(18f)
        lineTo(15f, 20.2f); lineTo(9f, 17.8f); lineTo(3.5f, 20f); close()
        moveTo(9f, 3.8f); verticalLineTo(17.8f); moveTo(15f, 6.2f); verticalLineTo(20.2f)
    }
    val Camera = icon("Camera") {
        moveTo(4f, 7.5f); horizontalLineTo(7.5f); lineTo(9f, 5f); horizontalLineTo(15f); lineTo(16.5f, 7.5f); horizontalLineTo(20f)
        verticalLineTo(19f); horizontalLineTo(4f); close()
        moveTo(12f, 9.8f); arcToRelative(3.3f, 3.3f, 0f, true, true, 0f, 6.6f); arcToRelative(3.3f, 3.3f, 0f, true, true, 0f, -6.6f); close()
    }
    val Search = icon("Search") {
        moveTo(10.5f, 4f); arcToRelative(6.5f, 6.5f, 0f, true, true, 0f, 13f); arcToRelative(6.5f, 6.5f, 0f, true, true, 0f, -13f); close()
        moveTo(15.3f, 15.3f); lineTo(20.5f, 20.5f)
    }
    val MyLocation = icon("MyLocation") {
        moveTo(12f, 6.5f); arcToRelative(5.5f, 5.5f, 0f, true, true, 0f, 11f); arcToRelative(5.5f, 5.5f, 0f, true, true, 0f, -11f); close()
        moveTo(12f, 2.5f); verticalLineTo(6.5f); moveTo(12f, 17.5f); verticalLineTo(21.5f)
        moveTo(2.5f, 12f); horizontalLineTo(6.5f); moveTo(17.5f, 12f); horizontalLineTo(21.5f)
    }
    val Pin = icon("Pin") {
        moveTo(12f, 21f); curveTo(12f, 21f, 5f, 14.6f, 5f, 9.5f); arcToRelative(7f, 7f, 0f, false, true, 14f, 0f); curveTo(19f, 14.6f, 12f, 21f, 12f, 21f); close()
        moveTo(12f, 7f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, 5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, -5f); close()
    }
    /** A pin inside viewfinder corners: "bring the pin into view". */
    val FocusPin = icon("FocusPin") {
        moveTo(3.5f, 8f); verticalLineTo(3.5f); horizontalLineTo(8f)
        moveTo(16f, 3.5f); horizontalLineTo(20.5f); verticalLineTo(8f)
        moveTo(20.5f, 16f); verticalLineTo(20.5f); horizontalLineTo(16f)
        moveTo(8f, 20.5f); horizontalLineTo(3.5f); verticalLineTo(16f)
        moveTo(12f, 17f); curveTo(12f, 17f, 8f, 13.4f, 8f, 10.5f); arcToRelative(4f, 4f, 0f, false, true, 8f, 0f); curveTo(16f, 13.4f, 12f, 17f, 12f, 17f); close()
    }
    val Star = icon("Star", filled = true) {
        moveTo(12f, 3f); lineTo(14.7f, 8.6f); lineTo(20.8f, 9.3f); lineTo(16.3f, 13.5f); lineTo(17.5f, 19.6f)
        lineTo(12f, 16.6f); lineTo(6.5f, 19.6f); lineTo(7.7f, 13.5f); lineTo(3.2f, 9.3f); lineTo(9.3f, 8.6f); close()
    }
    val StarOutline = icon("StarOutline") {
        moveTo(12f, 3f); lineTo(14.7f, 8.6f); lineTo(20.8f, 9.3f); lineTo(16.3f, 13.5f); lineTo(17.5f, 19.6f)
        lineTo(12f, 16.6f); lineTo(6.5f, 19.6f); lineTo(7.7f, 13.5f); lineTo(3.2f, 9.3f); lineTo(9.3f, 8.6f); close()
    }
    /** Previous/next arrows flip in right-to-left languages, where time runs right to left. */
    val ChevronLeft = icon("ChevronLeft", autoMirror = true) { moveTo(14.5f, 5.5f); lineTo(8f, 12f); lineTo(14.5f, 18.5f) }
    val ChevronRight = icon("ChevronRight", autoMirror = true) { moveTo(9.5f, 5.5f); lineTo(16f, 12f); lineTo(9.5f, 18.5f) }
    val ChevronDown = icon("ChevronDown") { moveTo(5.5f, 9.5f); lineTo(12f, 16f); lineTo(18.5f, 9.5f) }
    val Close = icon("Close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Check = icon("Check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Plus = icon("Plus") { moveTo(12f, 5f); verticalLineTo(19f); moveTo(5f, 12f); horizontalLineTo(19f) }
    val Minus = icon("Minus") { moveTo(5f, 12f); horizontalLineTo(19f) }
    val History = icon("History") {
        moveTo(4f, 12f); arcToRelative(8f, 8f, 0f, true, false, 2.4f, -5.7f); moveTo(4f, 4.5f); verticalLineTo(8.5f); horizontalLineTo(8f)
        moveTo(12f, 8f); verticalLineTo(12.5f); lineTo(15f, 14.5f)
    }
    val Pole = icon("Pole") {
        moveTo(8f, 3.5f); verticalLineTo(19f); moveTo(8f, 19f); lineTo(20f, 15f); moveTo(4f, 19f); horizontalLineTo(12f)
    }
    val Compass = icon("Compass") {
        moveTo(12f, 3f); arcToRelative(9f, 9f, 0f, true, true, 0f, 18f); arcToRelative(9f, 9f, 0f, true, true, 0f, -18f); close()
        moveTo(15.5f, 8.5f); lineTo(13.4f, 13.4f); lineTo(8.5f, 15.5f); lineTo(10.6f, 10.6f); close()
    }
    val Calendar = icon("Calendar") {
        moveTo(4f, 6f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(4f); close()
        moveTo(4f, 10f); horizontalLineTo(20f); moveTo(8f, 3.5f); verticalLineTo(7f); moveTo(16f, 3.5f); verticalLineTo(7f)
    }
    val Layers = icon("Layers") {
        moveTo(12f, 4f); lineTo(21f, 9f); lineTo(12f, 14f); lineTo(3f, 9f); close()
        moveTo(3f, 13.5f); lineTo(12f, 18.5f); lineTo(21f, 13.5f)
    }
}
