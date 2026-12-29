import Foundation
import Testing
@testable import ArRulerCore

@Suite("AR Ruler Golden Vectors")
struct GoldenVectorsTests {
    private func loadJSON(_ name: String) throws -> [String: Any] {
        let thisFile = URL(fileURLWithPath: #filePath)
        // .../apps/ar-ruler-mobile/iosApp/Core/Tests/ArRulerCoreTests/GoldenVectorsTests.swift
        let repoRoot = thisFile
            .deletingLastPathComponent() // ArRulerCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // Core
            .deletingLastPathComponent() // iosApp
            .deletingLastPathComponent() // ar-ruler-mobile
            .deletingLastPathComponent() // apps
            .deletingLastPathComponent() // plainoss
        let url = repoRoot.appendingPathComponent("specs/ar-ruler/vectors/\(name)")
        let data = try Data(contentsOf: url)
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    private func pt(_ arr: [Double]) -> Point3D {
        Point3D(x: arr[0], y: arr[1], z: arr[2])
    }

    private func clip(_ arr: [Double]) -> ClipPoint {
        ClipPoint(x: arr[0], y: arr[1], z: arr[2], w: arr[3])
    }

    private func assertNear(_ actual: Double, _ expected: Double, eps: Double, _ context: String = "") {
        #expect(abs(actual - expected) <= eps, "\(context): expected \(expected), got \(actual)")
    }

    private func assertPointNear(_ actual: Point3D, _ expected: Point3D, eps: Double, _ context: String = "") {
        assertNear(actual.x, expected.x, eps: eps, "\(context).x")
        assertNear(actual.y, expected.y, eps: eps, "\(context).y")
        assertNear(actual.z, expected.z, eps: eps, "\(context).z")
    }

    @Test("Geometry and units match golden vectors")
    func geometryAndUnits() throws {
        let root = try loadJSON("geometry_and_units.json")
        let eps = root["eps"] as! Double

        for c in root["distance3D"] as! [[String: Any]] {
            let a = pt(c["a"] as! [Double])
            let b = pt(c["b"] as! [Double])
            assertNear(distance3D(a, b), c["expected"] as! Double, eps: eps, "distance3D")
        }

        for c in root["pathLength3D"] as! [[String: Any]] {
            let pts = (c["points"] as! [[Double]]).map(pt)
            assertNear(pathLength3D(pts), c["expected"] as! Double, eps: eps, "pathLength3D")
        }

        for c in root["perimeter3D"] as! [[String: Any]] {
            let pts = (c["points"] as! [[Double]]).map(pt)
            assertNear(perimeter3D(pts), c["expected"] as! Double, eps: eps, "perimeter3D")
        }

        for c in root["polygonArea3D"] as! [[String: Any]] {
            let pts = (c["points"] as! [[Double]]).map(pt)
            assertNear(polygonArea3D(pts), c["expected"] as! Double, eps: eps, "polygonArea3D")
        }

        for c in root["angleBetween3D"] as! [[String: Any]] {
            let unit = AngleUnit(rawValue: c["unit"] as! String)!
            let actual = angleBetween3D(pt(c["a"] as! [Double]), pt(c["b"] as! [Double]), pt(c["c"] as! [Double]), unit: unit)
            assertNear(actual, c["expected"] as! Double, eps: eps, "angleBetween3D")
        }

        for c in root["vectorNormalize3D"] as! [[String: Any]] {
            assertPointNear(vectorNormalize3D(pt(c["v"] as! [Double])), pt(c["expected"] as! [Double]), eps: eps, "vectorNormalize3D")
        }

        for c in root["midpoint3D"] as! [[String: Any]] {
            assertPointNear(midpoint3D(pt(c["a"] as! [Double]), pt(c["b"] as! [Double])), pt(c["expected"] as! [Double]), eps: eps, "midpoint3D")
        }

        for c in root["centroid3D"] as! [[String: Any]] {
            let pts = (c["points"] as! [[Double]]).map(pt)
            assertPointNear(centroid3D(pts), pt(c["expected"] as! [Double]), eps: eps, "centroid3D")
        }

        for c in root["boundingBox3D"] as! [[String: Any]] {
            let pts = (c["points"] as! [[Double]]).map(pt)
            let exp = c["expected"] as! [String: [Double]]
            let actual = boundingBox3D(pts)
            assertPointNear(actual.min, pt(exp["min"]!), eps: eps, "bbox.min")
            assertPointNear(actual.max, pt(exp["max"]!), eps: eps, "bbox.max")
            assertPointNear(actual.dimensions, pt(exp["dimensions"]!), eps: eps, "bbox.dimensions")
        }

        for c in root["snapToGrid"] as! [[String: Any]] {
            let actual = snapToGrid(pt(c["point"] as! [Double]), spacingMeters: c["spacing"] as! Double)
            assertPointNear(actual, pt(c["expected"] as! [Double]), eps: eps, "snapToGrid")
        }

        for c in root["unitConversions"] as! [[String: Any]] {
            let kind = c["kind"] as! String
            let val = c["value"] as! Double
            let actual: Double
            switch kind {
            case "distance":
                actual = convertDistance(val, from: DistanceUnit(rawValue: c["from"] as! String)!, to: DistanceUnit(rawValue: c["to"] as! String)!)
            case "area":
                actual = convertArea(val, from: DistanceUnit(rawValue: c["from"] as! String)!, to: DistanceUnit(rawValue: c["to"] as! String)!)
            case "angle":
                actual = convertAngle(val, from: AngleUnit(rawValue: c["from"] as! String)!, to: AngleUnit(rawValue: c["to"] as! String)!)
            default:
                Issue.record("Unknown conversion kind \(kind)")
                continue
            }
            assertNear(actual, c["expected"] as! Double, eps: eps, kind)
        }

        for c in root["formatting"] as! [[String: Any]] {
            let kind = c["kind"] as! String
            let val = c["value"] as! Double
            let decimals = c["decimals"] as! Int
            let actual: String
            switch kind {
            case "distance":
                actual = formatDistance(val, unit: DistanceUnit(rawValue: c["unit"] as! String)!, decimals: decimals)
            case "area":
                actual = formatArea(val, unit: DistanceUnit(rawValue: c["unit"] as! String)!, decimals: decimals)
            case "angle":
                actual = formatAngle(val, unit: AngleUnit(rawValue: c["unit"] as! String)!, decimals: decimals)
            default:
                Issue.record("Unknown format kind \(kind)")
                continue
            }
            #expect(actual == (c["expected"] as! String))
        }
    }

    @Test("Measurement snapshots and projection match golden vectors")
    func measurementAndProjection() throws {
        let root = try loadJSON("measurement_and_projection.json")
        let eps = root["eps"] as! Double

        for c in root["snapshots"] as! [[String: Any]] {
            let name = c["name"] as! String
            let s = MeasurementSnapshot(
                mode: MeasurementMode(rawValue: c["mode"] as! String)!,
                points: (c["points"] as! [[Double]]).map(pt),
                areaClosed: c["areaClosed"] as! Bool
            )
            #expect(s.isReady == (c["isReady"] as! Bool), "\(name) isReady")
            #expect(s.isComplete == (c["isComplete"] as! Bool), "\(name) isComplete")
            #expect(s.canCloseArea == (c["canCloseArea"] as! Bool), "\(name) canCloseArea")
            #expect(s.canSave == (c["canSave"] as! Bool), "\(name) canSave")
            assertNear(s.value, c["value"] as! Double, eps: eps, "\(name) value")
            #expect(s.segments.count == (c["segmentCount"] as! Int), "\(name) segmentCount")
            #expect(s.formatted(unit: .meters, angleUnit: .degrees) == (c["formattedMeters"] as! String), "\(name) formatted")
        }

        for c in root["clipSpacePoint"] as! [[String: Any]] {
            let m = (c["matrix"] as! [Double]).map { Float($0) }
            let actual = try #require(clipSpacePoint(pt(c["point"] as! [Double]), matrix: m))
            let exp = c["expected"] as! [Double]
            assertNear(actual.x, exp[0], eps: eps, "clip.x")
            assertNear(actual.y, exp[1], eps: eps, "clip.y")
            assertNear(actual.z, exp[2], eps: eps, "clip.z")
            assertNear(actual.w, exp[3], eps: eps, "clip.w")
        }

        for c in root["projectToViewport"] as! [[String: Any]] {
            let actual = projectToViewport(clip(c["clip"] as! [Double]), width: c["width"] as! Int, height: c["height"] as! Int)
            if let exp = c["expected"] as? [Double] {
                let p = try #require(actual)
                assertNear(p.x, exp[0], eps: eps, "vp.x")
                assertNear(p.y, exp[1], eps: eps, "vp.y")
            } else {
                #expect(actual == nil)
            }
        }

        for c in root["clipSegmentToViewport"] as! [[String: Any]] {
            let name = c["name"] as! String
            let actual = clipSegmentToViewport(clip(c["a"] as! [Double]), clip(c["b"] as! [Double]), width: c["width"] as! Int, height: c["height"] as! Int)
            if let es = c["expectedStart"] as? [Double], let ee = c["expectedEnd"] as? [Double] {
                let seg = try #require(actual)
                assertNear(seg.start.x, es[0], eps: eps, "\(name).start.x")
                assertNear(seg.start.y, es[1], eps: eps, "\(name).start.y")
                assertNear(seg.end.x, ee[0], eps: eps, "\(name).end.x")
                assertNear(seg.end.y, ee[1], eps: eps, "\(name).end.y")
            } else {
                #expect(actual == nil, "\(name) expected nil")
            }
        }

        for c in root["projectMeasurement"] as! [[String: Any]] {
            let name = c["name"] as! String
            let pts: [ClipPoint?] = (c["points"] as! [Any]).map { item in
                guard let arr = item as? [Double] else { return nil }
                return clip(arr)
            }
            let actual = projectMeasurement(
                mode: MeasurementMode(rawValue: c["mode"] as! String)!,
                points: pts,
                width: c["width"] as! Int,
                height: c["height"] as! Int,
                minimumLengthPixels: c["minimumLengthPixels"] as! Double,
                areaClosed: c["areaClosed"] as! Bool
            )
            #expect(actual.segments.count == (c["expectedSegmentCount"] as! Int), "\(name) segments")
            #expect(actual.isOutsideView == (c["expectedIsOutsideView"] as! Bool), "\(name) isOutsideView")
            #expect(actual.isEdgeOn == (c["expectedIsEdgeOn"] as! Bool), "\(name) isEdgeOn")
            #expect(actual.fillPolygon.count == (c["expectedFillCount"] as! Int), "\(name) fill")
        }
    }

    @Test("State machine edge cases: undo, non-finite rejection, presets")
    func stateEdgeCases() {
        var s = MeasurementSnapshot(mode: .area)
        s = s.addPoint(Point3D(x: .nan, y: 0, z: 0))
        #expect(s.points.isEmpty)

        s = MeasurementPresets.room.snapshot()
        #expect(s.areaClosed)
        #expect(s.canSave)
        #expect(!s.canCloseArea)
        assertNear(s.value, 12.0, eps: 1e-6)
        assertNear(s.perimeter, 14.0, eps: 1e-6)

        // First undo reopens closed polygon
        let reopened = s.undo()
        #expect(!reopened.areaClosed)
        #expect(reopened.points.count == 4)

        // Second undo drops last corner
        let dropped = reopened.undo()
        #expect(dropped.points.count == 3)

        // Move point preserves order and closure (trapezoid: bases 6 and 4, height 3 => area 15)
        let moved = s.movePoint(at: 1, to: Point3D(x: 6, y: 0, z: 0))
        #expect(moved.areaClosed)
        assertNear(moved.value, 15.0, eps: 1e-6)

        // Invalid index is ignored
        #expect(s.movePoint(at: 99, to: Point3D(x: 1, y: 1, z: 1)) == s)
    }
}
