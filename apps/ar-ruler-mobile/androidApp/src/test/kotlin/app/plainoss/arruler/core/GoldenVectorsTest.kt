package app.plainoss.arruler.core

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GoldenVectorsTest {
    private fun loadVectors(name: String): JSONObject {
        val candidates = listOf(
            File("../../../specs/ar-ruler/vectors/$name"),
            File("../../specs/ar-ruler/vectors/$name"),
            File("../specs/ar-ruler/vectors/$name"),
            File("specs/ar-ruler/vectors/$name"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not find vectors file $name from ${File(".").absolutePath}")
        return JSONObject(file.readText())
    }

    private fun JSONArray.toPoint3D(): Point3D = Point3D(getDouble(0), getDouble(1), getDouble(2))
    private fun JSONArray.toClipPoint(): ClipPoint = ClipPoint(getDouble(0), getDouble(1), getDouble(2), getDouble(3))
    private fun JSONArray.toPoints(): List<Point3D> = (0 until length()).map { getJSONArray(it).toPoint3D() }
    private fun JSONArray.toFloatArray(): FloatArray = FloatArray(length()) { getDouble(it).toFloat() }

    private fun assertPointEquals(expected: Point3D, actual: Point3D, eps: Double) {
        assertEquals(expected.x, actual.x, eps)
        assertEquals(expected.y, actual.y, eps)
        assertEquals(expected.z, actual.z, eps)
    }

    @Test
    fun geometryAndUnitsVectorsMatch() {
        val root = loadVectors("geometry_and_units.json")
        val eps = root.getDouble("eps")

        val distances = root.getJSONArray("distance3D")
        for (i in 0 until distances.length()) {
            val c = distances.getJSONObject(i)
            assertEquals(c.getDouble("expected"), distance3D(c.getJSONArray("a").toPoint3D(), c.getJSONArray("b").toPoint3D()), eps)
        }

        val paths = root.getJSONArray("pathLength3D")
        for (i in 0 until paths.length()) {
            val c = paths.getJSONObject(i)
            assertEquals(c.getDouble("expected"), pathLength3D(c.getJSONArray("points").toPoints()), eps)
        }

        val perims = root.getJSONArray("perimeter3D")
        for (i in 0 until perims.length()) {
            val c = perims.getJSONObject(i)
            assertEquals(c.getDouble("expected"), perimeter3D(c.getJSONArray("points").toPoints()), eps)
        }

        val areas = root.getJSONArray("polygonArea3D")
        for (i in 0 until areas.length()) {
            val c = areas.getJSONObject(i)
            assertEquals(c.getDouble("expected"), polygonArea3D(c.getJSONArray("points").toPoints()), eps)
        }

        val angles = root.getJSONArray("angleBetween3D")
        for (i in 0 until angles.length()) {
            val c = angles.getJSONObject(i)
            val unit = AngleUnit.valueOf(c.getString("unit"))
            assertEquals(
                c.getDouble("expected"),
                angleBetween3D(c.getJSONArray("a").toPoint3D(), c.getJSONArray("b").toPoint3D(), c.getJSONArray("c").toPoint3D(), unit),
                eps,
            )
        }

        val norms = root.getJSONArray("vectorNormalize3D")
        for (i in 0 until norms.length()) {
            val c = norms.getJSONObject(i)
            assertPointEquals(c.getJSONArray("expected").toPoint3D(), vectorNormalize3D(c.getJSONArray("v").toPoint3D()), eps)
        }

        val mids = root.getJSONArray("midpoint3D")
        for (i in 0 until mids.length()) {
            val c = mids.getJSONObject(i)
            assertPointEquals(c.getJSONArray("expected").toPoint3D(), midpoint3D(c.getJSONArray("a").toPoint3D(), c.getJSONArray("b").toPoint3D()), eps)
        }

        val centroids = root.getJSONArray("centroid3D")
        for (i in 0 until centroids.length()) {
            val c = centroids.getJSONObject(i)
            assertPointEquals(c.getJSONArray("expected").toPoint3D(), centroid3D(c.getJSONArray("points").toPoints()), eps)
        }

        val boxes = root.getJSONArray("boundingBox3D")
        for (i in 0 until boxes.length()) {
            val c = boxes.getJSONObject(i)
            val exp = c.getJSONObject("expected")
            val actual = boundingBox3D(c.getJSONArray("points").toPoints())
            assertPointEquals(exp.getJSONArray("min").toPoint3D(), actual.min, eps)
            assertPointEquals(exp.getJSONArray("max").toPoint3D(), actual.max, eps)
            assertPointEquals(exp.getJSONArray("dimensions").toPoint3D(), actual.dimensions, eps)
        }

        val snaps = root.getJSONArray("snapToGrid")
        for (i in 0 until snaps.length()) {
            val c = snaps.getJSONObject(i)
            assertPointEquals(c.getJSONArray("expected").toPoint3D(), snapToGrid(c.getJSONArray("point").toPoint3D(), c.getDouble("spacing")), eps)
        }

        val convs = root.getJSONArray("unitConversions")
        for (i in 0 until convs.length()) {
            val c = convs.getJSONObject(i)
            val actual = when (c.getString("kind")) {
                "distance" -> convertDistance(c.getDouble("value"), DistanceUnit.valueOf(c.getString("from")), DistanceUnit.valueOf(c.getString("to")))
                "area" -> convertArea(c.getDouble("value"), DistanceUnit.valueOf(c.getString("from")), DistanceUnit.valueOf(c.getString("to")))
                "angle" -> convertAngle(c.getDouble("value"), AngleUnit.valueOf(c.getString("from")), AngleUnit.valueOf(c.getString("to")))
                else -> error("Unknown conversion kind")
            }
            assertEquals(c.getDouble("expected"), actual, eps)
        }

        val fmts = root.getJSONArray("formatting")
        for (i in 0 until fmts.length()) {
            val c = fmts.getJSONObject(i)
            val actual = when (c.getString("kind")) {
                "distance" -> formatDistance(c.getDouble("value"), DistanceUnit.valueOf(c.getString("unit")), c.getInt("decimals"))
                "area" -> formatArea(c.getDouble("value"), DistanceUnit.valueOf(c.getString("unit")), c.getInt("decimals"))
                "angle" -> formatAngle(c.getDouble("value"), AngleUnit.valueOf(c.getString("unit")), c.getInt("decimals"))
                else -> error("Unknown format kind")
            }
            assertEquals(c.getString("expected"), actual)
        }
    }

    @Test
    fun measurementAndProjectionVectorsMatch() {
        val root = loadVectors("measurement_and_projection.json")
        val eps = root.getDouble("eps")

        val snaps = root.getJSONArray("snapshots")
        for (i in 0 until snaps.length()) {
            val c = snaps.getJSONObject(i)
            val name = c.getString("name")
            val s = MeasurementSnapshot(
                mode = MeasurementMode.valueOf(c.getString("mode")),
                points = c.getJSONArray("points").toPoints(),
                areaClosed = c.getBoolean("areaClosed"),
            )
            assertEquals("$name isReady", c.getBoolean("isReady"), s.isReady)
            assertEquals("$name isComplete", c.getBoolean("isComplete"), s.isComplete)
            assertEquals("$name canCloseArea", c.getBoolean("canCloseArea"), s.canCloseArea)
            assertEquals("$name canSave", c.getBoolean("canSave"), s.canSave)
            assertEquals("$name value", c.getDouble("value"), s.value, eps)
            assertEquals("$name segmentCount", c.getInt("segmentCount"), s.segments.size)
            assertEquals("$name formattedMeters", c.getString("formattedMeters"), s.formatted(DistanceUnit.METERS, AngleUnit.DEGREES))
        }

        val clips = root.getJSONArray("clipSpacePoint")
        for (i in 0 until clips.length()) {
            val c = clips.getJSONObject(i)
            val actual = clipSpacePoint(c.getJSONArray("point").toPoint3D(), c.getJSONArray("matrix").toFloatArray())
            assertNotNull(actual)
            val exp = c.getJSONArray("expected")
            assertEquals(exp.getDouble(0), actual!!.x, eps)
            assertEquals(exp.getDouble(1), actual.y, eps)
            assertEquals(exp.getDouble(2), actual.z, eps)
            assertEquals(exp.getDouble(3), actual.w, eps)
        }

        val projs = root.getJSONArray("projectToViewport")
        for (i in 0 until projs.length()) {
            val c = projs.getJSONObject(i)
            val actual = projectToViewport(c.getJSONArray("clip").toClipPoint(), c.getInt("width"), c.getInt("height"))
            if (c.isNull("expected")) {
                assertNull(actual)
            } else {
                assertNotNull(actual)
                val exp = c.getJSONArray("expected")
                assertEquals(exp.getDouble(0), actual!!.x, eps)
                assertEquals(exp.getDouble(1), actual.y, eps)
            }
        }

        val segs = root.getJSONArray("clipSegmentToViewport")
        for (i in 0 until segs.length()) {
            val c = segs.getJSONObject(i)
            val name = c.getString("name")
            val actual = clipSegmentToViewport(c.getJSONArray("a").toClipPoint(), c.getJSONArray("b").toClipPoint(), c.getInt("width"), c.getInt("height"))
            if (c.isNull("expectedStart")) {
                assertNull(name, actual)
            } else {
                assertNotNull(name, actual)
                val es = c.getJSONArray("expectedStart")
                val ee = c.getJSONArray("expectedEnd")
                assertEquals("$name start.x", es.getDouble(0), actual!!.start.x, eps)
                assertEquals("$name start.y", es.getDouble(1), actual.start.y, eps)
                assertEquals("$name end.x", ee.getDouble(0), actual.end.x, eps)
                assertEquals("$name end.y", ee.getDouble(1), actual.end.y, eps)
            }
        }

        val pms = root.getJSONArray("projectMeasurement")
        for (i in 0 until pms.length()) {
            val c = pms.getJSONObject(i)
            val name = c.getString("name")
            val ptsArr = c.getJSONArray("points")
            val pts = (0 until ptsArr.length()).map { if (ptsArr.isNull(it)) null else ptsArr.getJSONArray(it).toClipPoint() }
            val actual = projectMeasurement(
                mode = MeasurementMode.valueOf(c.getString("mode")),
                points = pts,
                width = c.getInt("width"),
                height = c.getInt("height"),
                minimumLengthPixels = c.getDouble("minimumLengthPixels"),
                areaClosed = c.getBoolean("areaClosed"),
            )
            assertEquals("$name segmentCount", c.getInt("expectedSegmentCount"), actual.segments.size)
            assertEquals("$name isOutsideView", c.getBoolean("expectedIsOutsideView"), actual.isOutsideView)
            assertEquals("$name isEdgeOn", c.getBoolean("expectedIsEdgeOn"), actual.isEdgeOn)
            assertEquals("$name fillCount", c.getInt("expectedFillCount"), actual.fillPolygon.size)
        }
    }
}
