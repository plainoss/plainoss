@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.plainoss.babymonitor.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.posix.memcpy

/** Helpers for Swift: moving PCM and scores between Swift buffers and Kotlin arrays without per-element calls. */
object IosBridge {
    /** 16-bit little-endian mono PCM bytes → ShortArray. */
    fun shortsFrom(data: NSData): ShortArray {
        val count = (data.length.toInt()) / 2
        val out = ShortArray(count)
        if (count > 0) out.usePinned { memcpy(it.addressOf(0), data.bytes, (count * 2).toULong()) }
        return out
    }

    /** Copies up to [count] samples of [pcm] starting at [offset] directly into [dest]. */
    fun writeShorts(pcm: ShortArray, offset: Int, count: Int, dest: CPointer<ShortVar>) {
        val start = offset.coerceIn(0, pcm.size)
        val n = count.coerceIn(0, pcm.size - start)
        if (n > 0) pcm.usePinned { memcpy(dest, it.addressOf(start), (n * 2).toULong()) }
    }

    /** Native-endian 32-bit floats → FloatArray (the sound classifier's scores). */
    fun floatsFrom(data: NSData): FloatArray {
        val count = (data.length.toInt()) / 4
        val out = FloatArray(count)
        if (count > 0) out.usePinned { memcpy(it.addressOf(0), data.bytes, (count * 4).toULong()) }
        return out
    }

    fun deliver(callback: (ShortArray, Int) -> Unit, data: NSData) {
        val shorts = shortsFrom(data)
        callback(shorts, shorts.size)
    }
}
