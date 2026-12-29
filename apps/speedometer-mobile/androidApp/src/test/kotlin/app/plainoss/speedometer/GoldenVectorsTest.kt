package app.plainoss.speedometer

import app.plainoss.speedometer.core.DistanceUnit
import app.plainoss.speedometer.core.FixQuality
import app.plainoss.speedometer.core.Geo
import app.plainoss.speedometer.core.LengthUnit
import app.plainoss.speedometer.core.LocationSample
import app.plainoss.speedometer.core.MotionDetector
import app.plainoss.speedometer.core.SpeedAlert
import app.plainoss.speedometer.core.SpeedFilter
import app.plainoss.speedometer.core.SpeedMeasurement
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.core.defaultSpeedUnit
import app.plainoss.speedometer.gauge.AmbientPalette
import app.plainoss.speedometer.gauge.GaugeScale
import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripCheckpointCodec
import app.plainoss.speedometer.trip.TripCodec
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.json.JSONArray
import org.json.JSONObject

class GoldenVectorsTest {
    private fun loadVector(name: String): JSONObject {
        val candidates = listOf(
            File("../../../specs/speedometer/vectors/$name"),
            File("../../specs/speedometer/vectors/$name"),
            File("../specs/speedometer/vectors/$name"),
            File("specs/speedometer/vectors/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate specs/speedometer/vectors/$name from ${File(".").absolutePath}")
        return JSONObject(file.readText())
    }

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (isNull(key) || !has(key)) null else getDouble(key)

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (isNull(key) || !has(key)) null else getInt(key)

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (isNull(key) || !has(key)) null else getLong(key)

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key) || !has(key)) null else getString(key)

    @Test
    fun unitsAndGeoVectors() {
        val doc = loadVector("units_and_geo.json")

        val speeds = doc.getJSONArray("speedDisplay")
        for (i in 0 until speeds.length()) {
            val v = speeds.getJSONObject(i)
            val unit = SpeedUnit.valueOf(v.getString("unit"))
            val mps = v.getDouble("mps")
            assertEquals(v.getInt("display"), unit.display(mps), "speedDisplay[$i]")
            assertEquals(v.getDouble("fromMps"), unit.fromMps(mps), 1e-6, "fromMps[$i]")
        }

        val defaults = doc.getJSONArray("countryDefaults")
        for (i in 0 until defaults.length()) {
            val v = defaults.getJSONObject(i)
            assertEquals(SpeedUnit.valueOf(v.getString("expected")), defaultSpeedUnit(v.optNullableString("code")))
        }

        val distances = doc.getJSONArray("distances")
        for (i in 0 until distances.length()) {
            val v = distances.getJSONObject(i)
            val res = Units.distance(v.getDouble("meters"), DistanceUnit.valueOf(v.getString("unit")))
            assertEquals(v.getInt("decimals"), res.decimals, "distance decimals[$i]")
            assertEquals(v.getDouble("value"), res.value, 1e-6, "distance value[$i]")
            assertEquals(v.getString("text"), res.text, "distance text[$i]")
        }

        val alts = doc.getJSONArray("altitudes")
        for (i in 0 until alts.length()) {
            val v = alts.getJSONObject(i)
            assertEquals(v.getInt("expected"), Units.altitude(v.getDouble("meters"), LengthUnit.valueOf(v.getString("unit"))))
        }

        val limits = doc.getJSONArray("limits")
        for (i in 0 until limits.length()) {
            val v = limits.getJSONObject(i)
            val unit = SpeedUnit.valueOf(v.getString("unit"))
            val actual = when (v.getString("op")) {
                "snap" -> Units.snapLimit(v.getDouble("value"), unit)
                "step" -> Units.stepLimit(v.optNullableDouble("currentMps"), unit, v.getInt("steps"))
                else -> error("Unknown op")
            }
            assertEquals(v.getDouble("expectedMps"), actual, 1e-6, "limit[$i]")
        }

        val hmsList = doc.getJSONArray("hms")
        for (i in 0 until hmsList.length()) {
            val v = hmsList.getJSONObject(i)
            val actual = Units.hms(v.getLong("millis"))
            assertEquals(v.getLong("hours"), actual.hours)
            assertEquals(v.getInt("minutes"), actual.minutes)
            assertEquals(v.getInt("seconds"), actual.seconds)
        }

        val fixedList = doc.getJSONArray("fixed")
        for (i in 0 until fixedList.length()) {
            val v = fixedList.getJSONObject(i)
            assertEquals(v.getString("expected"), Units.fixed(v.getDouble("value"), v.getInt("decimals")), "fixed[$i]")
        }

        val geo = doc.getJSONObject("geo")
        val normList = geo.getJSONArray("normalize")
        for (i in 0 until normList.length()) {
            val v = normList.getJSONObject(i)
            assertEquals(v.getDouble("expected"), Geo.normalizeDeg(v.getDouble("deg")), 1e-9, "normalize[$i]")
        }

        val compassList = geo.getJSONArray("compass")
        for (i in 0 until compassList.length()) {
            val v = compassList.getJSONObject(i)
            assertEquals(v.getInt("expected"), Geo.compassIndex(v.getDouble("deg"), v.getInt("points")), "compass[$i]")
        }

        val dbList = geo.getJSONArray("distanceBearing")
        for (i in 0 until dbList.length()) {
            val v = dbList.getJSONObject(i)
            assertEquals(
                v.getDouble("distanceM"),
                Geo.distanceM(v.getDouble("lat1"), v.getDouble("lon1"), v.getDouble("lat2"), v.getDouble("lon2")),
                1e-3,
                "distanceM[$i]",
            )
            assertEquals(
                v.getDouble("bearingDeg"),
                Geo.bearingDeg(v.getDouble("lat1"), v.getDouble("lon1"), v.getDouble("lat2"), v.getDouble("lon2")),
                1e-6,
                "bearingDeg[$i]",
            )
        }

        val destList = geo.getJSONArray("destination")
        for (i in 0 until destList.length()) {
            val v = destList.getJSONObject(i)
            val actual = Geo.destination(v.getDouble("lat"), v.getDouble("lon"), v.getDouble("bearingDeg"), v.getDouble("meters"))
            assertEquals(v.getDouble("expectedLat"), actual.lat, 1e-6, "dest lat[$i]")
            assertEquals(v.getDouble("expectedLon"), actual.lon, 1e-6, "dest lon[$i]")
        }
    }

    @Test
    fun engineVectors() {
        val doc = loadVector("engine.json")

        val fqList = doc.getJSONArray("fixQuality")
        for (i in 0 until fqList.length()) {
            val v = fqList.getJSONObject(i)
            assertEquals(
                FixQuality.valueOf(v.getString("expected")),
                FixQuality.of(v.optNullableDouble("hAccM"), v.optNullableInt("satsUsed"), v.getBoolean("stale")),
                "fixQuality[$i]",
            )
        }

        val measList = doc.getJSONArray("speedMeasurements")
        for (i in 0 until measList.length()) {
            val v = measList.getJSONObject(i)
            val sObj = v.getJSONObject("sample")
            val sample = LocationSample(
                elapsedMs = sObj.getLong("elapsedMs"),
                lat = sObj.getDouble("lat"),
                lon = sObj.getDouble("lon"),
                hAccM = sObj.getDouble("hAccM"),
                speedMps = sObj.optNullableDouble("speedMps"),
                speedAccMps = sObj.optNullableDouble("speedAccMps"),
            )
            val prev = if (v.isNull("previous")) null else {
                val pObj = v.getJSONObject("previous")
                LocationSample(
                    elapsedMs = pObj.getLong("elapsedMs"),
                    lat = pObj.getDouble("lat"),
                    lon = pObj.getDouble("lon"),
                    hAccM = pObj.getDouble("hAccM"),
                )
            }
            val actual = SpeedMeasurement.from(sample, prev)
            if (v.isNull("expected")) {
                assertNull(actual, "meas[$i] expected null")
            } else {
                val exp = v.getJSONObject("expected")
                assertNotNull(actual, "meas[$i] expected non-null")
                assertEquals(exp.getDouble("mps"), actual.mps, 1e-6, "meas.mps[$i]")
                assertEquals(exp.getDouble("sigmaMps"), actual.sigmaMps, 1e-6, "meas.sigma[$i]")
                assertEquals(exp.getBoolean("doppler"), actual.doppler, "meas.doppler[$i]")
            }
        }

        val filterSeq = doc.getJSONArray("speedFilterSequence")
        var filter = SpeedFilter()
        for (i in 0 until filterSeq.length()) {
            val v = filterSeq.getJSONObject(i)
            filter = filter.update(v.getLong("elapsedMs"), SpeedMeasurement(v.getDouble("mps"), v.getDouble("sigmaMps"), doppler = true))
            assertEquals(v.getDouble("speedMps"), filter.speedMps, 1e-6, "filter.speed[$i]")
            assertEquals(v.getDouble("variance"), filter.variance, 1e-6, "filter.var[$i]")
            assertEquals(v.optNullableLong("updatedAtMs"), filter.updatedAtMs, "filter.at[$i]")
            assertEquals(v.getInt("rejectStreak"), filter.rejectStreak, "filter.rej[$i]")
        }

        val clampList = doc.getJSONArray("speedClamp")
        for (i in 0 until clampList.length()) {
            val v = clampList.getJSONObject(i)
            assertEquals(v.getDouble("expected"), SpeedFilter.clamp(v.getDouble("filtered"), v.optNullableDouble("dopplerAccMps")), 1e-6)
        }

        val motionSeq = doc.getJSONArray("motionSequence")
        var motion = MotionDetector()
        for (i in 0 until motionSeq.length()) {
            val v = motionSeq.getJSONObject(i)
            motion = motion.update(v.getLong("elapsedMs"), v.getDouble("speedMps"))
            assertEquals(v.getBoolean("moving"), motion.moving, "motion.moving[$i]")
            assertEquals(v.getInt("fastStreak"), motion.fastStreak, "motion.streak[$i]")
            assertEquals(v.optNullableLong("slowSinceMs"), motion.slowSinceMs, "motion.slowSince[$i]")
        }

        val alertDoc = doc.getJSONObject("speedAlertSequence")
        val limitMps = alertDoc.getDouble("limitMps")
        val unit = SpeedUnit.valueOf(alertDoc.getString("unit"))
        val vibrate = alertDoc.getBoolean("vibrate")
        val chime = alertDoc.getBoolean("chime")
        val steps = alertDoc.getJSONArray("steps")
        var alert = SpeedAlert()
        for (i in 0 until steps.length()) {
            val v = steps.getJSONObject(i)
            alert = alert.update(v.getLong("nowMs"), v.getDouble("speedMps"), limitMps, unit, vibrate, chime)
            assertEquals(v.getBoolean("over"), alert.over, "alert.over[$i]")
            assertEquals(v.getInt("overBy"), alert.overBy, "alert.overBy[$i]")
            assertEquals(v.getInt("crossings"), alert.crossings, "alert.crossings[$i]")
            assertEquals(v.getInt("vibrations"), alert.vibrations, "alert.vibrations[$i]")
            assertEquals(v.getInt("chimes"), alert.chimes, "alert.chimes[$i]")
            assertEquals(v.optNullableLong("lastChimeMs"), alert.lastChimeMs, "alert.lastChimeMs[$i]")
        }
    }

    @Test
    fun gaugeAndTripVectors() {
        val doc = loadVector("gauge_and_trips.json")

        val scales = doc.getJSONArray("gaugeScales")
        for (i in 0 until scales.length()) {
            val v = scales.getJSONObject(i)
            val exp = v.getJSONObject("expected")
            val actual = GaugeScale.forSpeeds(
                SpeedUnit.valueOf(v.getString("unit")),
                v.getDouble("recentMaxMps"),
                v.optNullableDouble("limitMps"),
            )
            assertEquals(exp.getInt("fullScale"), actual.fullScale, "scale.full[$i]")
            assertEquals(exp.getInt("minorStep"), actual.minorStep, "scale.minor[$i]")
            assertEquals(exp.getInt("majorStep"), actual.majorStep, "scale.major[$i]")
            assertEquals(exp.getInt("labelStep"), actual.labelStep, "scale.label[$i]")
        }

        val amb = doc.getJSONArray("ambientColors")
        for (i in 0 until amb.length()) {
            val v = amb.getJSONObject(i)
            val scale = GaugeScale.of(SpeedUnit.KMH, v.getInt("fullScaleKmh"))
            val actual = AmbientPalette.color(v.optNullableDouble("speedMps"), v.optNullableDouble("limitMps"), scale)
            val expected = v.getLong("expectedArgb").toInt()
            assertEquals(expected, actual, "ambient[$i] expected=${Integer.toHexString(expected)} actual=${Integer.toHexString(actual)}")
        }

        val tripCodec = doc.getJSONObject("tripCodec")
        val tripEncoded = tripCodec.getString("encoded")
        val decodedTrip = assertNotNull(TripCodec.decode(tripEncoded))
        assertEquals(tripEncoded, TripCodec.encode(decodedTrip))
        val invalids = tripCodec.getJSONArray("invalidInputs")
        for (i in 0 until invalids.length()) {
            assertNull(TripCodec.decode(invalids.getString(i)), "invalid trip[$i]")
        }

        val ckptCodec = doc.getJSONObject("checkpointCodec")
        val ckptEncoded = ckptCodec.getString("encoded")
        val decodedCkpt = assertNotNull(TripCheckpointCodec.decode(ckptEncoded))
        assertEquals(ckptEncoded, TripCheckpointCodec.encode(decodedCkpt))
        assertEquals(ckptCodec.getLong("resumeWindowMs"), TripCheckpoint.RESUME_WINDOW_MS)
    }
}
