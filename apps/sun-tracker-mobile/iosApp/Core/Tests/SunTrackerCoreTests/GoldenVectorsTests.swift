import Foundation
import XCTest
@testable import SunTrackerCore

final class GoldenVectorsTests: XCTestCase {
    private func specDir() -> URL {
        var url = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        while url.path != "/" {
            let candidate = url.appendingPathComponent("specs/sun-tracker/SPEC.md")
            if FileManager.default.fileExists(atPath: candidate.path) {
                return url.appendingPathComponent("specs/sun-tracker")
            }
            url.deleteLastPathComponent()
        }
        fatalError("Could not locate specs/sun-tracker from \(#filePath)")
    }

    private func readJSON(_ name: String) throws -> [String: Any] {
        let url = specDir().appendingPathComponent("vectors/\(name)")
        let data = try Data(contentsOf: url)
        let obj = try JSONSerialization.jsonObject(with: data)
        return try XCTUnwrap(obj as? [String: Any])
    }

    func testAstronomyMatchesGoldenVectors() throws {
        let json = try readJSON("astronomy.json")

        let positions = try XCTUnwrap(json["positions"] as? [[String: Any]])
        for row in positions {
            let ms = (row["epochMillis"] as! NSNumber).int64Value
            let lat = (row["latitude"] as! NSNumber).doubleValue
            let lon = (row["longitude"] as! NSNumber).doubleValue
            let pos = SolarCalculator.position(epochMillis: ms, latitude: lat, longitude: lon)
            XCTAssertEqual(pos.azimuth, (row["azimuth"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(pos.altitude, (row["altitude"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(pos.geometricAltitude, (row["geometricAltitude"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(pos.declination, (row["declination"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(pos.equationOfTimeMinutes, (row["equationOfTimeMinutes"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(pos.isUp, row["isUp"] as! Bool)
            XCTAssertEqual(SunPhase.of(altitude: pos.geometricAltitude).rawValue, row["phase"] as! String)

            let shadow = Shadow.of(poleHeight: 2.0, sun: pos)
            if let expShadow = row["shadow2m"] as? [String: Any] {
                let s = try XCTUnwrap(shadow)
                XCTAssertEqual(s.length, (expShadow["length"] as! NSNumber).doubleValue, accuracy: 1e-6)
                XCTAssertEqual(s.azimuth, (expShadow["azimuth"] as! NSNumber).doubleValue, accuracy: 1e-6)
            } else {
                XCTAssertNil(shadow)
            }
        }

        let days = try XCTUnwrap(json["days"] as? [[String: Any]])
        for row in days {
            let dateStr = row["date"] as! String
            let date = try XCTUnwrap(CalendarDate.parse(dateStr))
            let lat = (row["latitude"] as! NSNumber).doubleValue
            let lon = (row["longitude"] as! NSNumber).doubleValue
            let zone = row["zoneId"] as! String

            let bounds = SunCalendar.dayBounds(date: date, zoneId: zone)
            XCTAssertEqual(bounds.start, (row["dayStartMillis"] as! NSNumber).int64Value, "dayStart for \(dateStr) \(zone)")
            XCTAssertEqual(bounds.end, (row["dayEndMillis"] as! NSNumber).int64Value, "dayEnd for \(dateStr) \(zone)")

            let day = SunEvents.forDay(dayStartMillis: bounds.start, dayEndMillis: bounds.end, latitude: lat, longitude: lon)
            XCTAssertEqual(day.solarNoonMillis, (row["solarNoonMillis"] as! NSNumber).int64Value)
            XCTAssertEqual(day.noonAltitude, (row["noonAltitude"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(day.solarMidnightAltitude, (row["solarMidnightAltitude"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(day.dayLengthMillis, (row["dayLengthMillis"] as! NSNumber).int64Value)
            XCTAssertEqual(day.polar.rawValue, row["polar"] as! String)

            let expEvents = try XCTUnwrap(row["events"] as? [String: Any])
            XCTAssertEqual(day.events.count, expEvents.count)
            for (k, v) in expEvents {
                let ev = try XCTUnwrap(SunEvent(rawValue: k))
                XCTAssertEqual(day[ev], (v as! NSNumber).int64Value, "event \(k) on \(dateStr)")
            }

            let spans = PhaseTimeline.spans(day: day, latitude: lat, longitude: lon)
            let expSpans = try XCTUnwrap(row["phaseSpans"] as? [[String: Any]])
            XCTAssertEqual(spans.count, expSpans.count)
            for i in spans.indices {
                XCTAssertEqual(spans[i].phase.rawValue, expSpans[i]["phase"] as! String)
                XCTAssertEqual(spans[i].startMillis, (expSpans[i]["startMillis"] as! NSNumber).int64Value)
                XCTAssertEqual(spans[i].endMillis, (expSpans[i]["endMillis"] as! NSNumber).int64Value)
            }
            XCTAssertEqual(ShadowSweep.sample(day: day, latitude: lat, longitude: lon, poleHeight: 2.0).count, (row["sweepCount"] as! NSNumber).intValue)
        }

        let seasons = try XCTUnwrap(json["seasons"] as? [String: [String: Any]])
        for (yearStr, expected) in seasons {
            let actual = Seasons.forYear(Int(yearStr)!)
            for (k, v) in expected {
                let s = try XCTUnwrap(Season(rawValue: k))
                XCTAssertEqual(actual[s], (v as! NSNumber).int64Value)
            }
        }

        let fmt = try XCTUnwrap(json["format"] as? [String: Any])
        for c in try XCTUnwrap(fmt["compass"] as? [[String: Any]]) {
            XCTAssertEqual(SunFormat.compass((c["az"] as! NSNumber).doubleValue), c["out"] as! String)
        }
        for c in try XCTUnwrap(fmt["duration"] as? [[String: Any]]) {
            XCTAssertEqual(SunFormat.duration((c["ms"] as! NSNumber).int64Value), c["out"] as! String)
        }
        for c in try XCTUnwrap(fmt["signedDelta"] as? [[String: Any]]) {
            XCTAssertEqual(SunFormat.signedDelta((c["ms"] as! NSNumber).int64Value), c["out"] as! String)
        }
        for c in try XCTUnwrap(fmt["length"] as? [[String: Any]]) {
            let unit = try XCTUnwrap(LengthUnit(rawValue: c["unit"] as! String))
            XCTAssertEqual(SunFormat.length((c["m"] as! NSNumber).doubleValue, unit: unit), c["out"] as! String)
        }
        XCTAssertEqual(SunFormat.coordinates(latitude: 48.1374, longitude: -0.0005), fmt["coordinates"] as! String)
    }

    func testGeoArMapAndStateMatchGoldenVectors() throws {
        let json = try readJSON("geo_and_ar.json")
        let tzData = try Data(contentsOf: specDir().appendingPathComponent("assets/tzmap.bin"))
        let tzMap = try TimeZoneMap(data: tzData)
        XCTAssertEqual(tzMap.release, json["tzMapRelease"] as! String)
        XCTAssertEqual(tzMap.zoneIds.count, (json["tzMapZoneCount"] as! NSNumber).intValue)

        for row in try XCTUnwrap(json["tzLookups"] as? [[String: Any]]) {
            let pt = GeoPoint(latitude: (row["lat"] as! NSNumber).doubleValue, longitude: (row["lon"] as! NSNumber).doubleValue)
            XCTAssertEqual(tzMap.landZoneAt(pt), row["land"] as? String)
            XCTAssertEqual(tzMap.zoneAt(pt), row["zone"] as! String)
        }

        for row in try XCTUnwrap(json["declination"] as? [[String: Any]]) {
            let dec = GeomagneticDeclination.declinationDegrees(
                latitude: (row["lat"] as! NSNumber).doubleValue,
                longitude: (row["lon"] as! NSNumber).doubleValue,
                decimalYear: (row["decimalYear"] as! NSNumber).doubleValue
            )
            XCTAssertEqual(dec, (row["declination"] as! NSNumber).doubleValue, accuracy: 1e-6)
        }

        let geoMath = try XCTUnwrap(json["geoMath"] as? [String: Any])
        let p1 = GeoPoint(latitude: 48.1374, longitude: 11.5755)
        let p2 = GeoPoint(latitude: 51.4769, longitude: -0.0005)
        XCTAssertEqual(p1.distanceTo(p2), (geoMath["distanceMeters"] as! NSNumber).doubleValue, accuracy: 1e-4)
        let dest = p1.destination(bearing: 135.0, meters: 5000.0)
        XCTAssertEqual(dest.latitude, (geoMath["destinationLat"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(dest.longitude, (geoMath["destinationLon"] as! NSNumber).doubleValue, accuracy: 1e-6)

        for row in try XCTUnwrap(json["skyPalette"] as? [[String: Any]]) {
            let c = SkyPalette.forAltitude((row["altitude"] as! NSNumber).doubleValue)
            XCTAssertEqual(UInt64(c.zenith), (row["zenith"] as! NSNumber).uint64Value)
            XCTAssertEqual(UInt64(c.horizon), (row["horizon"] as! NSNumber).uint64Value)
            XCTAssertEqual(UInt64(c.glow), (row["glow"] as! NSNumber).uint64Value)
            XCTAssertEqual(c.starAlpha, (row["starAlpha"] as! NSNumber).doubleValue, accuracy: 1e-6)
            XCTAssertEqual(c.isDark, row["isDark"] as! Bool)
        }

        let arMap = try XCTUnwrap(json["arAndMap"] as? [String: Any])
        let pose = CameraPose.fromHeadingPitch(heading: 180.0, pitch: 20.0, roll: 10.0)
        let proj = SkyProjection(width: 400.0, height: 800.0, verticalFovDegrees: 60.0)
        let sp = proj.project(pose: pose, azimuth: 195.0, altitude: 30.0)
        let expProj = try XCTUnwrap(arMap["projected"] as? [String: Any])
        XCTAssertEqual(sp.x, (expProj["x"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(sp.y, (expProj["y"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(sp.inFront, expProj["inFront"] as! Bool)

        let dirAngle = proj.directionAngle(pose: pose, azimuth: 250.0, altitude: 15.0)
        XCTAssertEqual(dirAngle, (arMap["directionAngle"] as! NSNumber).doubleValue, accuracy: 1e-6)

        let hLine = try XCTUnwrap(Horizon.line(pose: pose, focalPx: Horizon.focalPx(height: 800.0, verticalFovDegrees: 60.0)))
        let expH = try XCTUnwrap(arMap["horizon"] as? [String: Any])
        XCTAssertEqual(hLine.pointU, (expH["pointU"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(hLine.pointV, (expH["pointV"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(hLine.skyU, (expH["skyU"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(hLine.skyV, (expH["skyV"] as! NSNumber).doubleValue, accuracy: 1e-6)

        let arrow = SunGuidance.edgeArrow(width: 400.0, height: 800.0, margin: 40.0, angleDegrees: dirAngle)
        let expA = try XCTUnwrap(arMap["edgeArrow"] as? [String: Any])
        XCTAssertEqual(arrow.x, (expA["x"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(arrow.y, (expA["y"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(arrow.angleDegrees, (expA["angle"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(arrow.turn.rawValue, expA["turn"] as! String)

        let optics = CameraOptics(focalLengthMm: 4.25, sensorWidthMm: 5.6, sensorHeightMm: 4.2, sensorOrientation: 90)
        XCTAssertEqual(
            CameraFov.verticalDegrees(optics: optics, streamAspect: 4.0 / 3.0, displayRotationDegrees: 0, viewWidth: 390.0, viewHeight: 844.0),
            (arMap["cameraFovPortrait"] as! NSNumber).doubleValue,
            accuracy: 1e-6
        )
        XCTAssertEqual(
            CameraFov.verticalDegrees(optics: optics, streamAspect: 4.0 / 3.0, displayRotationDegrees: 90, viewWidth: 844.0, viewHeight: 390.0),
            (arMap["cameraFovLandscape"] as! NSNumber).doubleValue,
            accuracy: 1e-6
        )
        XCTAssertEqual(
            HeadingAlignment.offsetFor(currentHeading: 175.0, sunAzimuth: 190.0, currentOffset: -5.0),
            (arMap["headingOffset"] as! NSNumber).doubleValue,
            accuracy: 1e-6
        )
        XCTAssertEqual(
            MapGeometry.zoomForLength(meters: 15.0, targetPt: 110.0, latitude: 48.1374),
            (arMap["zoomForLength"] as! NSNumber).doubleValue,
            accuracy: 1e-6
        )

        let clip = try XCTUnwrap(MapGeometry.clip(Point2D(x: -50, y: 50), Point2D(x: 150, y: 150), rect: Rect2D(left: 0, top: 0, right: 100, bottom: 100)))
        let expClip = try XCTUnwrap(arMap["clip"] as? [String: Any])
        XCTAssertEqual(clip.0.x, (expClip["ax"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(clip.0.y, (expClip["ay"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(clip.1.x, (expClip["bx"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(clip.1.y, (expClip["by"] as! NSNumber).doubleValue, accuracy: 1e-4)

        let side = try XCTUnwrap(MapGeometry.sideElevation(altitude: 30.0, width: 112.0, height: 80.0))
        let expSide = try XCTUnwrap(arMap["sideElevation"] as? [String: Any])
        XCTAssertEqual(side.groundY, (expSide["groundY"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(side.poleTop.y, (expSide["poleTopY"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(side.shadowTipX, (expSide["shadowTipX"] as! NSNumber).doubleValue, accuracy: 1e-4)
        XCTAssertEqual(side.clipped, expSide["clipped"] as! Bool)

        let pole = try XCTUnwrap(arMap["poleSlider"] as? [String: Any])
        XCTAssertEqual(PoleHeight.toSlider(10.0), (pole["toSlider10m"] as! NSNumber).doubleValue, accuracy: 1e-5)
        XCTAssertEqual(PoleHeight.fromSlider(0.5, unit: .meters), (pole["fromSlider05Meters"] as! NSNumber).doubleValue, accuracy: 1e-6)
        XCTAssertEqual(PoleHeight.fromSlider(0.5, unit: .feet), (pole["fromSlider05Feet"] as! NSNumber).doubleValue, accuracy: 1e-6)

        let sc = try XCTUnwrap(json["stateAndCodec"] as? [String: Any])
        let munich = Place(name: "Munich\tCenter", detail: "Bavaria\nGermany", point: GeoPoint(latitude: 48.1374, longitude: 11.5755), zoneId: "Europe/Berlin")
        let encoded = PlaceCodec.encode(munich)
        XCTAssertEqual(encoded, sc["encodedPlace"] as! String)
        let decoded = try XCTUnwrap(PlaceCodec.decode(encoded))
        XCTAssertEqual(decoded.name, sc["decodedName"] as! String)
        XCTAssertEqual(decoded.detail, sc["decodedDetail"] as! String)
        XCTAssertEqual(decoded.key, sc["decodedKey"] as! String)

        let nyc = Place(name: "New York", detail: "NY, USA", point: GeoPoint(latitude: 40.7128, longitude: -74.0060), zoneId: "America/New_York")
        let initial = SunState(place: munich, placeSource: .saved, epochMillis: 1_782_036_000_000, followNow: false, poleHeightMeters: 2.0, unit: .meters)
        XCTAssertEqual(
            SunActions.selectPlace(initial, place: nyc, source: .search, nowMillis: 1_782_040_000_000).epochMillis,
            (sc["selectPlacePreservedLocalEpochMillis"] as! NSNumber).int64Value
        )
        XCTAssertEqual(
            SunActions.selectDate(initial, date: CalendarDate(year: 2026, month: 12, day: 21)).epochMillis,
            (sc["selectDatePreservedLocalEpochMillis"] as! NSNumber).int64Value
        )
    }

    func testCoreMotionRotationAndPoseSmoother() {
        let identityEnu = PoseMath.enuRotationFromCoreMotion(
            m11: 0, m12: -1, m13: 0,
            m21: 1, m22: 0, m23: 0,
            m31: 0, m32: 0, m33: 1
        )
        let pose = PoseMath.cameraPose(rotation: identityEnu, displayRotation: 0, declinationDegrees: 0)
        XCTAssertEqual(pose.right, Vec3(1, 0, 0))
        XCTAssertEqual(pose.up, Vec3(0, 1, 0))
        XCTAssertEqual(pose.forward, Vec3(0, 0, -1))

        let smoother = PoseSmoother()
        let first = smoother.update(identityEnu)
        for i in 0..<9 { XCTAssertEqual(first[i], identityEnu[i], accuracy: 1e-6) }
        smoother.reset()
        XCTAssertEqual(PoseMath.heading(CameraPose.fromHeadingPitch(heading: 90, pitch: 0)), 90.0, accuracy: 1e-6)
        XCTAssertEqual(PoseMath.pitch(CameraPose.fromHeadingPitch(heading: 90, pitch: 25)), 25.0, accuracy: 1e-6)
    }

    func testYearBandsAndEventRowsAndPolarEdgeCases() {
        let tromso = Place(name: "Tromsø", detail: "Norway", point: GeoPoint(latitude: 69.6492, longitude: 18.9553), zoneId: "Europe/Oslo")
        let winter = DayModel(place: tromso, date: CalendarDate(year: 2026, month: 12, day: 21))
        XCTAssertEqual(winter.day.polar, .polarNight)
        XCTAssertEqual(winter.rows.count, 13)
        XCTAssertEqual(winter.rows.filter { $0.detail == .missing }.count, 1)

        let summer = SkyDay.compute(place: tromso, date: CalendarDate(year: 2026, month: 6, day: 21))
        XCTAssertEqual(summer.today.polar, .midnightSun)
        let nextEvent = SkyDay.firstHorizonEvent(from: CalendarDate(year: 2026, month: 6, day: 23), place: tromso)
        XCTAssertNotNil(nextEvent)

        let yearGraph = YearBands.compute(year: 2026, latitude: 48.1374, longitude: 11.5755, zoneId: "Europe/Berlin")
        XCTAssertEqual(yearGraph.days.count, 365)
        XCTAssertLessThan(yearGraph.shortest.dayLengthMillis, yearGraph.longest.dayLengthMillis)
    }
}
