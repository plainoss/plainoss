package app.plainoss.arruler.platform

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.R
import app.plainoss.arruler.ar.ArController
import app.plainoss.arruler.core.*
import app.plainoss.arruler.ui.drawMeasurement
import app.plainoss.arruler.ui.labelRes
import kotlin.math.roundToInt

/** Convert GL's bottom-up RGBA buffer, then draw exactly the same geometry as the live overlay. */
internal suspend fun measurementPhoto(
    context: Context,
    capture: ArController.Capture,
    record: MeasurementRecord,
    density: Density,
): Bitmap {
    val frame = capture.frame
    // Strings are resolved before the bitmap exists, so a failed lookup leaks nothing.
    val segmentTexts = measuredSegments(record.mode, record.points).associate { segment ->
        segment.startIndex to context.getString(
            R.string.measure_segment_label,
            "${segment.startIndex + 1}",
            "${segment.endIndex + 1}",
            formatDistance(segment.length, record.unit),
        )
    }
    val summary = when {
        record.mode == MeasurementMode.DISTANCE && record.points.size > 2 -> (record.points.size / 2).let {
            context.resources.getQuantityString(R.plurals.measure_distance_count, it, it.toString())
        }
        record.mode == MeasurementMode.PATH -> context.getString(R.string.measure_photo_path_total, record.formatted)
        else -> context.getString(
            R.string.measure_photo_summary,
            context.getString(record.mode.labelRes),
            record.formatted,
        )
    }
    val scale = minOf(1f, 1600f / maxOf(frame.width, frame.height))
    val width = (frame.width * scale).roundToInt().coerceAtLeast(1)
    val height = (frame.height * scale).roundToInt().coerceAtLeast(1)
    val bitmap = createBitmap(width, height)
    try {
        val row = IntArray(width)
        for (y in 0 until height) {
            val sourceY = frame.height - 1 - (y / scale).toInt().coerceAtMost(frame.height - 1)
            for (x in 0 until width) {
                val offset = (sourceY * frame.width + (x / scale).toInt().coerceAtMost(frame.width - 1)) * 4
                val bytes = capture.rgba
                row[x] = Color.rgb(bytes[offset].toInt() and 255,
                    bytes[offset + 1].toInt() and 255, bytes[offset + 2].toInt() and 255)
            }
            bitmap.setPixels(row, 0, width, 0, y, width, 1)
        }
        val projection = projectMeasurement(record.mode, frame.clipPoints, frame.width, frame.height,
            areaClosed = frame.areaClosed)
        val area = ViewportRect(0.0, 0.0, frame.width.toDouble(), frame.height.toDouble())
        val layoutDirection = if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
        val photoDensity = Density(density.density * scale, density.fontScale)
        val fonts = createFontFamilyResolver(context)
        val labels = TextMeasurer(fonts, photoDensity, layoutDirection)
        // The footer is sized in photo pixels, matching iOS.
        val footerText = TextMeasurer(fonts, Density(1f), layoutDirection)
        CanvasDrawScope().draw(
            photoDensity,
            layoutDirection,
            ComposeCanvas(Canvas(bitmap)),
            Size(width.toFloat(), height.toFloat()),
        ) {
            drawMeasurement(
                frame, record.mode, projection, projection, area, segmentTexts,
                frame.areaClosed, false, labels, FontWeight.Normal,
            )
            val textSize = (width * .045f).coerceIn(18f, 48f)
            val footer = textSize * 2.5f
            drawRect(
                ComposeColor(10, 20, 15, 200),
                Offset(0f, height - footer),
                Size(width.toFloat(), footer),
            )
            val text = footerText.measure(
                summary,
                TextStyle(color = ComposeColor.White, fontSize = textSize.sp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                constraints = Constraints(maxWidth = (width - textSize).roundToInt().coerceAtLeast(1)),
            )
            val textX = if (layoutDirection == LayoutDirection.Rtl) {
                width - textSize * .5f - text.size.width
            } else {
                textSize * .5f
            }
            drawText(text, topLeft = Offset(textX, height - textSize * .8f - text.firstBaseline))
        }
        return bitmap
    } catch (error: Throwable) {
        bitmap.recycle()
        throw error
    }
}
