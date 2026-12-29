package app.plainoss.suntracker.geo

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Offline time-zone lookup from the compact quadtree map built by `tools/build_tz_map.py`
 * from timezone-boundary-builder (data © OpenStreetMap contributors, ODbL). About 1 km
 * resolution at borders; coastal water resolves to the coastal zone and open ocean to the
 * nautical `Etc/GMT±n` zone for the longitude.
 */
class TimeZoneMap(private val data: ByteArray) {
    /** timezone-boundary-builder release the data was built from, e.g. "2026f". */
    val release: String
    val zoneIds: List<String>
    private val tileDegrees: Int
    private val depth: Int
    private val columns: Int
    private val rows: Int
    private val tileOffsets: IntArray
    private val streamStart: Int

    init {
        var pos = 0
        fun u8() = data[pos++].toInt() and 0xFF
        fun u16() = (u8() shl 8) or u8()
        fun u32() = (u16() shl 16) or u16()
        fun ascii(length: Int) = data.decodeToString(pos, pos + length).also { pos += length }

        require(data.size > 4 && data.decodeToString(0, 4) == "TZQ1") { "Not a time-zone map" }
        pos = 4
        release = ascii(u8())
        zoneIds = List(u16()) { ascii(u8()) }
        tileDegrees = u8()
        depth = u8()
        columns = u16()
        rows = u16()
        require(columns * tileDegrees == 360 && rows * tileDegrees == 180) { "Unexpected tile grid" }
        tileOffsets = IntArray(columns * rows) { u32() }
        streamStart = pos
    }

    /** The zone at [point]: a mapped zone when it is on or near land, otherwise the ocean zone. */
    fun zoneAt(point: GeoPoint): String = landZoneAt(point) ?: oceanZone(point.longitude)

    /** The mapped zone at [point], or null in open ocean. */
    fun landZoneAt(point: GeoPoint): String? {
        val size = 1 shl depth
        val lon = point.longitude.coerceIn(-180.0, 180.0 - 1e-9)
        val lat = point.latitude.coerceIn(-90.0 + 1e-9, 90.0)
        val col = floor((lon + 180.0) / tileDegrees).toInt().coerceIn(0, columns - 1)
        val row = floor((90.0 - lat) / tileDegrees).toInt().coerceIn(0, rows - 1)
        val west = -180.0 + col * tileDegrees
        val north = 90.0 - row * tileDegrees
        var x = ((lon - west) / tileDegrees * size).toInt().coerceIn(0, size - 1)
        var y = ((north - lat) / tileDegrees * size).toInt().coerceIn(0, size - 1)

        var pos = streamStart + tileOffsets[row * columns + col]
        var half = size / 2
        while (true) {
            val (value, next) = readVarint(pos)
            if (value != 0) return if (value == 1) null else zoneIds[value - 2]
            // Split: children in NW, NE, SW, SE order; skip the ones before our quadrant.
            pos = next
            val quadrant = (if (y >= half) 2 else 0) + (if (x >= half) 1 else 0)
            repeat(quadrant) { pos = skipSubtree(pos) }
            if (x >= half) x -= half
            if (y >= half) y -= half
            half /= 2
        }
    }

    private fun skipSubtree(start: Int): Int {
        var pos = start
        var pending = 1
        while (pending > 0) {
            val (value, next) = readVarint(pos)
            pos = next
            pending += if (value == 0) 3 else -1
        }
        return pos
    }

    private fun readVarint(start: Int): Pair<Int, Int> {
        var pos = start
        var shift = 0
        var result = 0
        while (true) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return result to pos
            shift += 7
        }
    }

    companion object {
        /**
         * Nautical time zone for open ocean. IANA's Etc zones have inverted signs:
         * 30° W is UTC−2, which is "Etc/GMT+2".
         */
        fun oceanZone(longitude: Double): String {
            val offset = (longitude / 15.0).roundToInt().coerceIn(-12, 12)
            return when {
                offset == 0 -> "Etc/GMT"
                offset > 0 -> "Etc/GMT-$offset"
                else -> "Etc/GMT+${-offset}"
            }
        }
    }
}
