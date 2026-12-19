package app.plainoss.arruler.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.plainoss.arruler.ar.ArKitSession
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.ViewportRect
import app.plainoss.arruler.core.formatDistance
import app.plainoss.arruler.core.measuredSegments
import app.plainoss.arruler.core.projectMeasurement
import app.plainoss.arruler.resources.*
import app.plainoss.arruler.ui.drawMeasurement
import app.plainoss.arruler.ui.labelRes
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSBundle
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleLanguageDirectionRightToLeft
import platform.Foundation.characterDirectionForLanguage
import platform.Foundation.currentLocale
import platform.Foundation.languageCode

/**
 * The saved photo: the rendered camera view with exactly the same geometry as the live overlay
 * and a result footer, as JPEG. Matches the Android photo, at most 1600 pixels on its long side.
 */
internal suspend fun measurementPhoto(
    capture: ArKitSession.Capture,
    record: MeasurementRecord,
    density: Density,
): ByteArray {
    val frame = capture.frame
    require(frame.width > 0 && frame.height > 0) { "The camera view has no size" }
    val segmentTexts = measuredSegments(record.mode, record.points).associate { segment ->
        segment.startIndex to getString(Res.string.measure_segment_label,
            "${segment.startIndex + 1}", "${segment.endIndex + 1}", formatDistance(segment.length, record.unit))
    }
    val summary = when {
        record.mode == MeasurementMode.DISTANCE && record.points.size > 2 -> (record.points.size / 2).let {
            getPluralString(Res.plurals.measure_distance_count, it, it.toString())
        }
        record.mode == MeasurementMode.PATH -> getString(Res.string.measure_photo_path_total, record.formatted)
        else -> getString(Res.string.measure_photo_summary, getString(record.mode.labelRes), record.formatted)
    }
    val camera = Image.makeFromEncoded(capture.jpeg)
    val scale = minOf(1f, 1600f / maxOf(frame.width, frame.height))
    val width = (frame.width * scale).roundToInt().coerceAtLeast(1)
    val height = (frame.height * scale).roundToInt().coerceAtLeast(1)
    val bitmap = ImageBitmap(width, height)
    val canvas = Canvas(bitmap)
    canvas.drawImageRect(
        camera.toComposeImageBitmap(),
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(camera.width, camera.height),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(width, height),
        paint = Paint(),
    )
    val projection = projectMeasurement(record.mode, frame.clipPoints, frame.width, frame.height,
        areaClosed = frame.areaClosed)
    val area = ViewportRect(0.0, 0.0, frame.width.toDouble(), frame.height.toDouble())
    val photoDensity = Density(density.density * scale, density.fontScale)
    val language = (NSBundle.mainBundle.preferredLocalizations.firstOrNull() as? String)
        ?: NSLocale.currentLocale.languageCode
    val layoutDirection = if (NSLocale.characterDirectionForLanguage(language) == NSLocaleLanguageDirectionRightToLeft) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }
    val fonts = createFontFamilyResolver()
    val labels = TextMeasurer(fonts, photoDensity, layoutDirection)
    // The footer is sized in photo pixels, as on Android.
    val footerText = TextMeasurer(fonts, Density(1f), layoutDirection)
    CanvasDrawScope().draw(photoDensity, layoutDirection, canvas, Size(width.toFloat(), height.toFloat())) {
        drawMeasurement(frame, record.mode, projection, projection, area, segmentTexts,
            frame.areaClosed, false, labels, FontWeight.Normal)
        val textSize = (width * .045f).coerceIn(18f, 48f)
        val footer = textSize * 2.5f
        drawRect(Color(10, 20, 15, 200), Offset(0f, height - footer), Size(width.toFloat(), footer))
        val text = footerText.measure(
            summary,
            TextStyle(color = Color.White, fontSize = textSize.sp),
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
    return checkNotNull(Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, 88)) {
        "Could not encode photo"
    }.bytes
}

/** Decodes a saved photo, scaled down when it is more than twice [maxSize] on its long side. */
internal fun decodePhoto(jpeg: ByteArray, maxSize: Int): ImageBitmap {
    val image = Image.makeFromEncoded(jpeg)
    val longSide = maxOf(image.width, image.height)
    if (maxSize <= 0 || longSide <= maxSize * 2) return image.toComposeImageBitmap()
    val scale = maxSize * 2f / longSide
    val bitmap = ImageBitmap((image.width * scale).roundToInt().coerceAtLeast(1), (image.height * scale).roundToInt().coerceAtLeast(1))
    Canvas(bitmap).drawImageRect(
        image.toComposeImageBitmap(),
        srcSize = IntSize(image.width, image.height),
        dstSize = IntSize(bitmap.width, bitmap.height),
        paint = Paint(),
    )
    return bitmap
}
