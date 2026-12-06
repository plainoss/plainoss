package app.plainoss.babymonitor.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer

/** QR decoding of camera luminance (the Y plane) with ZXing; no Play Services. Not thread-safe. */
class QrDecoder {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    /** Decodes a QR code from a luminance plane with [rowStride] bytes per row; null when there is none. */
    fun decode(luma: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
        val data = if (rowStride == width) luma else ByteArray(width * height).also { packed ->
            for (row in 0 until height) System.arraycopy(luma, row * rowStride, packed, row * width, width)
        }
        val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))?.text
        } catch (_: NotFoundException) {
            // Light text on a dark screen (a phone showing the code in night mode): try the inverted image.
            try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert())))?.text
            } catch (_: ReaderException) {
                null
            }
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}

/** Reports each distinct code once, and the same code again only after [repeatMs]. */
class QrDebouncer(private val repeatMs: Long = 2_000) {
    private var last: String? = null
    private var lastAt = Long.MIN_VALUE / 2

    fun accept(text: String, now: Long): Boolean {
        if (text == last && now - lastAt < repeatMs) return false
        last = text
        lastAt = now
        return true
    }
}
