package app.plainoss.babymonitor.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QrDecoderTest {
    private val text = "https://babymonitor.plainoss.app/p#bm1:AAAAAAAAAAAAAAAAAAAAAA.BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"

    /** A camera-like luminance plane: the code in the middle of a grey frame, rows padded to [stride]. */
    private fun frame(width: Int, height: Int, stride: Int, invert: Boolean = false): ByteArray {
        val size = 300
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val luma = ByteArray(stride * height) { 0x80.toByte() }
        val ox = (width - size) / 2
        val oy = (height - size) / 2
        for (y in 0 until size) for (x in 0 until size) {
            val dark = matrix[x, y] != invert
            luma[(oy + y) * stride + ox + x] = if (dark) 20 else 235.toByte()
        }
        return luma
    }

    @Test
    fun decodesAPackedFrame() {
        assertEquals(text, QrDecoder().decode(frame(640, 480, 640), 640, 480))
    }

    @Test
    fun decodesPaddedRows() {
        assertEquals(text, QrDecoder().decode(frame(640, 480, 704), 640, 480, rowStride = 704))
    }

    @Test
    fun decodesLightOnDark() {
        assertEquals(text, QrDecoder().decode(frame(640, 480, 640, invert = true), 640, 480))
    }

    @Test
    fun nothingInAnEmptyFrame() {
        assertNull(QrDecoder().decode(ByteArray(640 * 480) { 0x40 }, 640, 480))
    }

    @Test
    fun debouncesRepeats() {
        val d = QrDebouncer(repeatMs = 2_000)
        assertTrue(d.accept("a", 0))
        assertFalse(d.accept("a", 1_000))
        assertTrue(d.accept("b", 1_100))
        assertTrue(d.accept("a", 1_200))
        assertFalse(d.accept("a", 3_100))
        assertTrue(d.accept("a", 3_300))
    }
}
