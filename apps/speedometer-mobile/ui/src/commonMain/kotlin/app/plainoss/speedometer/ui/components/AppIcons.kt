package app.plainoss.speedometer.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The app's small line-icon set on a 24-unit grid with 1.8 strokes, kept in-app so the APK
 * does not need the large Material icons artifact. Tint with Icon's tint.
 */
object AppIcons {
    private fun icon(name: String, filled: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = if (filled) null else SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    /** Float: a phone with a small pill over it. */
    val Float = ImageVector.Builder("Float", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(7f, 3f); horizontalLineTo(17f); arcToRelative(3f, 3f, 0f, false, true, 3f, 3f); verticalLineTo(18f)
            arcToRelative(3f, 3f, 0f, false, true, -3f, 3f); horizontalLineTo(7f); arcToRelative(3f, 3f, 0f, false, true, -3f, -3f)
            verticalLineTo(6f); arcToRelative(3f, 3f, 0f, false, true, 3f, -3f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(10.5f, 10f); horizontalLineTo(15.5f); arcToRelative(2.5f, 2.5f, 0f, false, true, 0f, 5f); horizontalLineTo(10.5f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, 0f, -5f); close()
        }
    }.build()

    /** HUD: a windshield with a reflected line. */
    val Hud = icon("Hud") {
        moveTo(3f, 7f); curveTo(9f, 4f, 15f, 4f, 21f, 7f); lineTo(19f, 16f); curveTo(14f, 14f, 10f, 14f, 5f, 16f); close()
        moveTo(9f, 11.5f); horizontalLineTo(15f)
    }

    /** Unit chip: two opposed arrows. */
    val Swap = icon("Swap") {
        moveTo(4f, 9f); horizontalLineTo(17f); lineTo(14f, 6f)
        moveTo(20f, 15f); horizontalLineTo(7f); lineTo(10f, 18f)
    }

    val ChevronUp = icon("ChevronUp") { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }

    val Back = icon("Back") { moveTo(19f, 12f); horizontalLineTo(5f); moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f) }

    val History = icon("History") {
        moveTo(3f, 12f); arcToRelative(9f, 9f, 0f, true, false, 3f, -6.7f); lineTo(3f, 8f)
        moveTo(3f, 3f); verticalLineTo(8f); horizontalLineTo(8f)
        moveTo(12f, 7f); verticalLineTo(12f); lineTo(15f, 14f)
    }

    val Settings = icon("Settings") {
        moveTo(4f, 7f); horizontalLineTo(14f); moveTo(18f, 7f); horizontalLineTo(20f)
        moveTo(4f, 17f); horizontalLineTo(8f); moveTo(12f, 17f); horizontalLineTo(20f)
        moveTo(16f, 5f); arcToRelative(2f, 2f, 0f, true, true, 0f, 4f); arcToRelative(2f, 2f, 0f, true, true, 0f, -4f); close()
        moveTo(10f, 15f); arcToRelative(2f, 2f, 0f, true, true, 0f, 4f); arcToRelative(2f, 2f, 0f, true, true, 0f, -4f); close()
    }

    val Vibrate = icon("Vibrate") {
        moveTo(10f, 4f); horizontalLineTo(14f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); verticalLineTo(18f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f); horizontalLineTo(10f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        verticalLineTo(6f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
        moveTo(4f, 9f); verticalLineTo(15f); moveTo(20f, 9f); verticalLineTo(15f)
    }

    val Bell = icon("Bell") {
        moveTo(6f, 16f); verticalLineTo(11f); arcToRelative(6f, 6f, 0f, false, true, 12f, 0f); verticalLineTo(16f); lineTo(20f, 18f)
        horizontalLineTo(4f); close()
        moveTo(10f, 21f); horizontalLineTo(14f)
    }

    val Minus = icon("Minus") { moveTo(5f, 12f); horizontalLineTo(19f) }

    val Plus = icon("Plus") { moveTo(5f, 12f); horizontalLineTo(19f); moveTo(12f, 5f); verticalLineTo(19f) }

    val Pin = icon("Pin") {
        moveTo(12f, 2.5f); arcToRelative(7f, 7f, 0f, false, false, -7f, 7f); curveTo(5f, 14.5f, 12f, 21.5f, 12f, 21.5f)
        reflectiveCurveTo(19f, 14.5f, 19f, 9.5f); arcToRelative(7f, 7f, 0f, false, false, -7f, -7f); close()
        moveTo(12f, 7f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, 5f); arcToRelative(2.5f, 2.5f, 0f, true, true, 0f, -5f); close()
    }

    val Delete = icon("Delete") {
        moveTo(4f, 7f); horizontalLineTo(20f); moveTo(9f, 7f); verticalLineTo(4.5f); horizontalLineTo(15f); verticalLineTo(7f)
        moveTo(6f, 7f); lineTo(7f, 20f); horizontalLineTo(17f); lineTo(18f, 7f)
    }
}
