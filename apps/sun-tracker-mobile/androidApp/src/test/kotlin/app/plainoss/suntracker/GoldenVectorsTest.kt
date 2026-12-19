package app.plainoss.suntracker

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.plainoss.suntracker.core.*
import app.plainoss.suntracker.data.PlaceCodec
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.GeomagneticDeclination
import app.plainoss.suntracker.geo.TimeZoneMap
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.SkyPalette
import app.plainoss.suntracker.sky.SkyProjection
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunActions
import app.plainoss.suntracker.state.SunState
import app.plainoss.suntracker.ui.ar.CameraFov
import app.plainoss.suntracker.ui.ar.CameraOptics
import app.plainoss.suntracker.ui.ar.HeadingAlignment
import app.plainoss.suntracker.ui.ar.Horizon
import app.plainoss.suntracker.ui.ar.SunGuidance
import app.plainoss.suntracker.ui.map.MapGeometry
import app.plainoss.suntracker.ui.map.PoleHeight
import kotlinx.datetime.LocalDate
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Verifies Android's pure-Kotlin core against the canonical `specs/sun-tracker/` vectors and tzmap asset. */
class GoldenVectorsTest {
    private fun specDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null && !File(dir, "specs/sun-tracker/SPEC.md").exists()) {
            dir = dir.parentFile
        }
        val spec = File(requireNotNull(dir) { "Could not locate specs/sun-tracker" }, "specs/sun-tracker")
        check(spec.isDirectory) { "Could not locate specs/sun-tracker from ${System.getProperty("user.dir")}" }
        return spec
    }

    @Suppress("UNCHECKED_CAST")
    private fun readJson(name: String): Map<String, Any?> {
        val text = File(specDir(), "vectors/$name").readText()
        return MiniJson(text).parseValue() as Map<String, Any?>
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun astronomyMatchesGoldenVectors() {
        val json = readJson("astronomy.json")

        val positions = json["positions"] as List<Map<String, Any?>>
        for (row in positions) {
            val ms = (row["epochMillis"] as Number).toLong()
            val lat = (row["latitude"] as Number).toDouble()
            val lon = (row["longitude"] as Number).toDouble()
            val pos = SolarCalculator.position(ms, lat, lon)
            assertEquals((row["azimuth"] as Number).toDouble(), pos.azimuth, 1e-6)
            assertEquals((row["altitude"] as Number).toDouble(), pos.altitude, 1e-6)
            assertEquals((row["geometricAltitude"] as Number).toDouble(), pos.geometricAltitude, 1e-6)
            assertEquals((row["declination"] as Number).toDouble(), pos.declination, 1e-6)
            assertEquals((row["equationOfTimeMinutes"] as Number).toDouble(), pos.equationOfTimeMinutes, 1e-6)
            assertEquals(row["isUp"] as Boolean, pos.isUp)
            assertEquals(row["phase"] as String, SunPhase.of(pos.geometricAltitude).name)

            val expectedShadow = row["shadow2m"] as Map<String, Any?>?
            val shadow = Shadow.of(2.0, pos)
            if (expectedShadow == null) {
                assertNull(shadow)
            } else {
                assertNotNull(shadow)
                assertEquals((expectedShadow["length"] as Number).toDouble(), shadow.length, 1e-6)
                assertEquals((expectedShadow["azimuth"] as Number).toDouble(), shadow.azimuth, 1e-6)
            }
        }

        val days = json["days"] as List<Map<String, Any?>>
        for (row in days) {
            val date = LocalDate.parse(row["date"] as String)
            val lat = (row["latitude"] as Number).toDouble()
            val lon = (row["longitude"] as Number).toDouble()
            val zone = row["zoneId"] as String
            val (start, end) = SunCalendar.dayBounds(date, zone)
            assertEquals((row["dayStartMillis"] as Number).toLong(), start)
            assertEquals((row["dayEndMillis"] as Number).toLong(), end)
            val day = SunEvents.forDay(start, end, lat, lon)
            assertEquals((row["solarNoonMillis"] as Number).toLong(), day.solarNoonMillis)
            assertEquals((row["noonAltitude"] as Number).toDouble(), day.noonAltitude, 1e-6)
            assertEquals((row["solarMidnightAltitude"] as Number).toDouble(), day.solarMidnightAltitude, 1e-6)
            assertEquals((row["dayLengthMillis"] as Number).toLong(), day.dayLengthMillis)
            assertEquals(row["polar"] as String, day.polar.name)

            val expectedEvents = row["events"] as Map<String, Any?>
            assertEquals(expectedEvents.size, day.events.size)
            for ((k, v) in expectedEvents) {
                val ev = SunEvent.valueOf(k)
                assertEquals((v as Number).toLong(), day[ev])
            }
            val spans = PhaseTimeline.spans(day, lat, lon)
            val expectedSpans = row["phaseSpans"] as List<Map<String, Any?>>
            assertEquals(expectedSpans.size, spans.size)
            for (i in spans.indices) {
                assertEquals(expectedSpans[i]["phase"] as String, spans[i].phase.name)
                assertEquals((expectedSpans[i]["startMillis"] as Number).toLong(), spans[i].startMillis)
                assertEquals((expectedSpans[i]["endMillis"] as Number).toLong(), spans[i].endMillis)
            }
            assertEquals((row["sweepCount"] as Number).toInt(), ShadowSweep.sample(day, lat, lon, 2.0).size)
        }

        val seasons = json["seasons"] as Map<String, Map<String, Any?>>
        for ((yearStr, expected) in seasons) {
            val actual = Seasons.forYear(yearStr.toInt())
            for ((k, v) in expected) {
                assertEquals((v as Number).toLong(), actual.getValue(Season.valueOf(k)))
            }
        }

        Format.labels = FormatLabels()
        val fmt = json["format"] as Map<String, Any?>
        for (c in fmt["compass"] as List<Map<String, Any?>>) {
            assertEquals(c["out"] as String, Format.compass((c["az"] as Number).toDouble()))
        }
        for (c in fmt["duration"] as List<Map<String, Any?>>) {
            assertEquals(c["out"] as String, Format.duration((c["ms"] as Number).toLong()))
        }
        for (c in fmt["signedDelta"] as List<Map<String, Any?>>) {
            assertEquals(c["out"] as String, Format.signedDelta((c["ms"] as Number).toLong()))
        }
        for (c in fmt["length"] as List<Map<String, Any?>>) {
            assertEquals(c["out"] as String, Format.length((c["m"] as Number).toDouble(), LengthUnit.valueOf(c["unit"] as String)))
        }
        assertEquals(fmt["coordinates"] as String, Format.coordinates(48.1374, -0.0005))
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun geoArMapAndStateMatchGoldenVectors() {
        val json = readJson("geo_and_ar.json")
        val tzMap = TimeZoneMap(File(specDir(), "assets/tzmap.bin").readBytes())
        assertEquals(json["tzMapRelease"] as String, tzMap.release)
        assertEquals((json["tzMapZoneCount"] as Number).toInt(), tzMap.zoneIds.size)

        for (row in json["tzLookups"] as List<Map<String, Any?>>) {
            val pt = GeoPoint((row["lat"] as Number).toDouble(), (row["lon"] as Number).toDouble())
            assertEquals(row["land"] as String?, tzMap.landZoneAt(pt))
            assertEquals(row["zone"] as String, tzMap.zoneAt(pt))
        }

        for (row in json["declination"] as List<Map<String, Any?>>) {
            val dec = GeomagneticDeclination.declinationDegrees(
                (row["lat"] as Number).toDouble(),
                (row["lon"] as Number).toDouble(),
                (row["decimalYear"] as Number).toDouble(),
            )
            assertEquals((row["declination"] as Number).toDouble(), dec, 1e-6)
        }

        val geoMath = json["geoMath"] as Map<String, Any?>
        val p1 = GeoPoint(48.1374, 11.5755)
        val p2 = GeoPoint(51.4769, -0.0005)
        assertEquals((geoMath["distanceMeters"] as Number).toDouble(), p1.distanceTo(p2), 1e-4)
        val dest = p1.destination(135.0, 5000.0)
        assertEquals((geoMath["destinationLat"] as Number).toDouble(), dest.latitude, 1e-6)
        assertEquals((geoMath["destinationLon"] as Number).toDouble(), dest.longitude, 1e-6)

        for (row in json["skyPalette"] as List<Map<String, Any?>>) {
            val c = SkyPalette.forAltitude((row["altitude"] as Number).toDouble())
            assertEquals((row["zenith"] as Number).toLong(), c.zenith)
            assertEquals((row["horizon"] as Number).toLong(), c.horizon)
            assertEquals((row["glow"] as Number).toLong(), c.glow)
            assertEquals((row["starAlpha"] as Number).toDouble(), c.starAlpha, 1e-6)
            assertEquals(row["isDark"] as Boolean, c.isDark)
        }

        val arMap = json["arAndMap"] as Map<String, Any?>
        val pose = CameraPose.fromHeadingPitch(heading = 180.0, pitch = 20.0, roll = 10.0)
        val proj = SkyProjection(width = 400.0, height = 800.0, verticalFovDegrees = 60.0)
        val sp = proj.project(pose, 195.0, 30.0)
        val expProj = arMap["projected"] as Map<String, Any?>
        assertEquals((expProj["x"] as Number).toDouble(), sp.x, 1e-6)
        assertEquals((expProj["y"] as Number).toDouble(), sp.y, 1e-6)
        assertEquals(expProj["inFront"] as Boolean, sp.inFront)

        val dirAngle = proj.directionAngle(pose, 250.0, 15.0)
        assertEquals((arMap["directionAngle"] as Number).toDouble(), dirAngle, 1e-6)

        val hLine = Horizon.line(pose, Horizon.focalPx(800.0, 60.0))!!
        val expH = arMap["horizon"] as Map<String, Any?>
        assertEquals((expH["pointU"] as Number).toDouble(), hLine.pointU, 1e-6)
        assertEquals((expH["pointV"] as Number).toDouble(), hLine.pointV, 1e-6)
        assertEquals((expH["skyU"] as Number).toDouble(), hLine.skyU, 1e-6)
        assertEquals((expH["skyV"] as Number).toDouble(), hLine.skyV, 1e-6)

        val arrow = SunGuidance.edgeArrow(400.0, 800.0, 40.0, dirAngle)
        val expA = arMap["edgeArrow"] as Map<String, Any?>
        assertEquals((expA["x"] as Number).toDouble(), arrow.x, 1e-6)
        assertEquals((expA["y"] as Number).toDouble(), arrow.y, 1e-6)
        assertEquals((expA["angle"] as Number).toDouble(), arrow.angleDegrees, 1e-6)
        assertEquals(expA["turn"] as String, arrow.turn.name)

        val optics = CameraOptics(focalLengthMm = 4.25, sensorWidthMm = 5.6, sensorHeightMm = 4.2, sensorOrientation = 90)
        assertEquals((arMap["cameraFovPortrait"] as Number).toDouble(), CameraFov.verticalDegrees(optics, 4.0 / 3.0, 0, 390.0, 844.0), 1e-6)
        assertEquals((arMap["cameraFovLandscape"] as Number).toDouble(), CameraFov.verticalDegrees(optics, 4.0 / 3.0, 90, 844.0, 390.0), 1e-6)
        assertEquals((arMap["headingOffset"] as Number).toDouble(), HeadingAlignment.offsetFor(175.0, 190.0, -5.0), 1e-6)
        assertEquals((arMap["zoomForLength"] as Number).toDouble(), MapGeometry.zoomForLength(15.0, 110.0, 48.1374), 1e-6)

        val clip = MapGeometry.clip(Offset(-50f, 50f), Offset(150f, 150f), Rect(0f, 0f, 100f, 100f))!!
        val expClip = arMap["clip"] as Map<String, Any?>
        assertEquals((expClip["ax"] as Number).toDouble(), clip.first.x.toDouble(), 1e-4)
        assertEquals((expClip["ay"] as Number).toDouble(), clip.first.y.toDouble(), 1e-4)
        assertEquals((expClip["bx"] as Number).toDouble(), clip.second.x.toDouble(), 1e-4)
        assertEquals((expClip["by"] as Number).toDouble(), clip.second.y.toDouble(), 1e-4)

        val side = MapGeometry.sideElevation(30.0, 112f, 80f)!!
        val expSide = arMap["sideElevation"] as Map<String, Any?>
        assertEquals((expSide["groundY"] as Number).toDouble(), side.groundY.toDouble(), 1e-4)
        assertEquals((expSide["poleTopY"] as Number).toDouble(), side.poleTop.y.toDouble(), 1e-4)
        assertEquals((expSide["shadowTipX"] as Number).toDouble(), side.shadowTipX.toDouble(), 1e-4)
        assertEquals(expSide["clipped"] as Boolean, side.clipped)

        val pole = arMap["poleSlider"] as Map<String, Any?>
        assertEquals((pole["toSlider10m"] as Number).toDouble(), PoleHeight.toSlider(10.0).toDouble(), 1e-5)
        assertEquals((pole["fromSlider05Meters"] as Number).toDouble(), PoleHeight.fromSlider(0.5f, LengthUnit.Meters), 1e-6)
        assertEquals((pole["fromSlider05Feet"] as Number).toDouble(), PoleHeight.fromSlider(0.5f, LengthUnit.Feet), 1e-6)

        val sc = json["stateAndCodec"] as Map<String, Any?>
        val munich = Place("Munich\tCenter", "Bavaria\nGermany", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
        val encoded = PlaceCodec.encode(munich)
        assertEquals(sc["encodedPlace"] as String, encoded)
        val decoded = PlaceCodec.decode(encoded)!!
        assertEquals(sc["decodedName"] as String, decoded.name)
        assertEquals(sc["decodedDetail"] as String, decoded.detail)
        assertEquals(sc["decodedKey"] as String, decoded.key)

        val nyc = Place("New York", "NY, USA", GeoPoint(40.7128, -74.0060), "America/New_York")
        val initial = SunState(munich, PlaceSource.Saved, 1_782_036_000_000L, followNow = false, poleHeightMeters = 2.0, unit = LengthUnit.Meters)
        assertEquals((sc["selectPlacePreservedLocalEpochMillis"] as Number).toLong(), SunActions.selectPlace(initial, nyc, PlaceSource.Search, 1_782_040_000_000L).epochMillis)
        assertEquals((sc["selectDatePreservedLocalEpochMillis"] as Number).toLong(), SunActions.selectDate(initial, LocalDate(2026, 12, 21)).epochMillis)
    }

    private class MiniJson(private val s: String) {
        private var i = 0
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun parseValue(): Any? {
            skipWs()
            return when (s[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            i++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (s[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                val k = parseString()
                skipWs()
                check(s[i++] == ':')
                map[k] = parseValue()
                skipWs()
                when (s[i++]) {
                    '}' -> return map
                    ',' -> continue
                    else -> error("Expected , or } at $i")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            i++
            val list = ArrayList<Any?>()
            skipWs()
            if (s[i] == ']') { i++; return list }
            while (true) {
                list += parseValue()
                skipWs()
                when (s[i++]) {
                    ']' -> return list
                    ',' -> continue
                    else -> error("Expected , or ] at $i")
                }
            }
        }

        private fun parseString(): String {
            check(s[i++] == '"')
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(c)
                }
            }
        }

        private fun parseNumber(): Number {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            val token = s.substring(start, i)
            return if ('.' in token || 'e' in token || 'E' in token) token.toDouble() else token.toLong()
        }
    }
}
