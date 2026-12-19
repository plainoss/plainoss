import Foundation
import Testing
@testable import SpeedometerCore

private func loadVectorJSON(_ filename: String) throws -> [String: Any] {
    let thisFile = URL(fileURLWithPath: #filePath)
    // apps/speedometer-mobile/iosApp/Core/Tests/SpeedometerCoreTests/GoldenVectorsTests.swift
    // -> repo root is 6 levels up
    let repoRoot = thisFile
        .deletingLastPathComponent() // SpeedometerCoreTests
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // Core
        .deletingLastPathComponent() // iosApp
        .deletingLastPathComponent() // speedometer-mobile
        .deletingLastPathComponent() // apps
        .deletingLastPathComponent() // repo root
    let url = repoRoot.appendingPathComponent("specs/speedometer/vectors/\(filename)")
    let data = try Data(contentsOf: url)
    return try JSONSerialization.jsonObject(with: data) as! [String: Any]
}

private func doubleOrNil(_ dict: [String: Any], _ key: String) -> Double? {
    if dict[key] is NSNull { return nil }
    return (dict[key] as? NSNumber)?.doubleValue
}

private func intOrNil(_ dict: [String: Any], _ key: String) -> Int? {
    if dict[key] is NSNull { return nil }
    return (dict[key] as? NSNumber)?.intValue
}

private func int64OrNil(_ dict: [String: Any], _ key: String) -> Int64? {
    if dict[key] is NSNull { return nil }
    return (dict[key] as? NSNumber)?.int64Value
}

private func stringOrNil(_ dict: [String: Any], _ key: String) -> String? {
    if dict[key] is NSNull { return nil }
    return dict[key] as? String
}

private func speedUnit(_ raw: String) -> SpeedUnit {
    SpeedUnit(rawValue: raw)!
}

@Suite("Speedometer Golden Vectors")
struct GoldenVectorsTests {
    @Test("Units and Geo vectors match spec")
    func unitsAndGeo() throws {
        let doc = try loadVectorJSON("units_and_geo.json")

        for item in doc["speedDisplay"] as! [[String: Any]] {
            let unit = speedUnit(item["unit"] as! String)
            let mps = (item["mps"] as! NSNumber).doubleValue
            #expect(unit.display(mps) == (item["display"] as! NSNumber).intValue)
            #expect(abs(unit.fromMps(mps) - (item["fromMps"] as! NSNumber).doubleValue) < 1e-6)
        }

        for item in doc["countryDefaults"] as! [[String: Any]] {
            let code = stringOrNil(item, "code")
            let expected = speedUnit(item["expected"] as! String)
            #expect(defaultSpeedUnit(countryCode: code) == expected)
        }

        for item in doc["distances"] as! [[String: Any]] {
            let unit = DistanceUnit(rawValue: item["unit"] as! String)!
            let res = Units.distance((item["meters"] as! NSNumber).doubleValue, unit: unit)
            #expect(res.decimals == (item["decimals"] as! NSNumber).intValue)
            #expect(abs(res.value - (item["value"] as! NSNumber).doubleValue) < 1e-6)
            #expect(res.text == (item["text"] as! String))
        }

        for item in doc["altitudes"] as! [[String: Any]] {
            let unit = LengthUnit(rawValue: item["unit"] as! String)!
            #expect(Units.altitude((item["meters"] as! NSNumber).doubleValue, unit: unit) == (item["expected"] as! NSNumber).intValue)
        }

        for item in doc["limits"] as! [[String: Any]] {
            let unit = speedUnit(item["unit"] as! String)
            let op = item["op"] as! String
            let actual: Double
            if op == "snap" {
                actual = Units.snapLimit((item["value"] as! NSNumber).doubleValue, unit: unit)
            } else {
                actual = Units.stepLimit(doubleOrNil(item, "currentMps"), unit: unit, steps: (item["steps"] as! NSNumber).intValue)
            }
            #expect(abs(actual - (item["expectedMps"] as! NSNumber).doubleValue) < 1e-6)
        }

        for item in doc["hms"] as! [[String: Any]] {
            let actual = Units.hms((item["millis"] as! NSNumber).int64Value)
            #expect(actual.hours == (item["hours"] as! NSNumber).int64Value)
            #expect(actual.minutes == (item["minutes"] as! NSNumber).intValue)
            #expect(actual.seconds == (item["seconds"] as! NSNumber).intValue)
        }

        for item in doc["fixed"] as! [[String: Any]] {
            let actual = Units.fixed((item["value"] as! NSNumber).doubleValue, decimals: (item["decimals"] as! NSNumber).intValue)
            #expect(actual == (item["expected"] as! String))
        }

        let geo = doc["geo"] as! [String: Any]
        for item in geo["normalize"] as! [[String: Any]] {
            let actual = Geo.normalizeDeg((item["deg"] as! NSNumber).doubleValue)
            #expect(abs(actual - (item["expected"] as! NSNumber).doubleValue) < 1e-9)
        }
        for item in geo["compass"] as! [[String: Any]] {
            let actual = Geo.compassIndex((item["deg"] as! NSNumber).doubleValue, points: (item["points"] as! NSNumber).intValue)
            #expect(actual == (item["expected"] as! NSNumber).intValue)
        }
        for item in geo["distanceBearing"] as! [[String: Any]] {
            let lat1 = (item["lat1"] as! NSNumber).doubleValue
            let lon1 = (item["lon1"] as! NSNumber).doubleValue
            let lat2 = (item["lat2"] as! NSNumber).doubleValue
            let lon2 = (item["lon2"] as! NSNumber).doubleValue
            #expect(abs(Geo.distanceM(lat1: lat1, lon1: lon1, lat2: lat2, lon2: lon2) - (item["distanceM"] as! NSNumber).doubleValue) < 1e-3)
            #expect(abs(Geo.bearingDeg(lat1: lat1, lon1: lon1, lat2: lat2, lon2: lon2) - (item["bearingDeg"] as! NSNumber).doubleValue) < 1e-6)
        }
        for item in geo["destination"] as! [[String: Any]] {
            let actual = Geo.destination(
                lat: (item["lat"] as! NSNumber).doubleValue,
                lon: (item["lon"] as! NSNumber).doubleValue,
                bearingDeg: (item["bearingDeg"] as! NSNumber).doubleValue,
                meters: (item["meters"] as! NSNumber).doubleValue
            )
            #expect(abs(actual.lat - (item["expectedLat"] as! NSNumber).doubleValue) < 1e-6)
            #expect(abs(actual.lon - (item["expectedLon"] as! NSNumber).doubleValue) < 1e-6)
        }
    }

    @Test("Engine vectors match spec")
    func engine() throws {
        let doc = try loadVectorJSON("engine.json")

        for item in doc["fixQuality"] as! [[String: Any]] {
            let actual = FixQuality.of(
                hAccM: doubleOrNil(item, "hAccM"),
                satsUsed: intOrNil(item, "satsUsed"),
                stale: item["stale"] as! Bool
            )
            #expect(actual == FixQuality(rawValue: item["expected"] as! String)!)
        }

        for item in doc["speedMeasurements"] as! [[String: Any]] {
            let sObj = item["sample"] as! [String: Any]
            let sample = LocationSample(
                elapsedMs: (sObj["elapsedMs"] as! NSNumber).int64Value,
                lat: (sObj["lat"] as! NSNumber).doubleValue,
                lon: (sObj["lon"] as! NSNumber).doubleValue,
                hAccM: (sObj["hAccM"] as! NSNumber).doubleValue,
                speedMps: doubleOrNil(sObj, "speedMps"),
                speedAccMps: doubleOrNil(sObj, "speedAccMps")
            )
            let prev: LocationSample?
            if let pObj = item["previous"] as? [String: Any] {
                prev = LocationSample(
                    elapsedMs: (pObj["elapsedMs"] as! NSNumber).int64Value,
                    lat: (pObj["lat"] as! NSNumber).doubleValue,
                    lon: (pObj["lon"] as! NSNumber).doubleValue,
                    hAccM: (pObj["hAccM"] as! NSNumber).doubleValue
                )
            } else {
                prev = nil
            }
            let actual = SpeedMeasurement.from(sample: sample, previous: prev)
            if let exp = item["expected"] as? [String: Any] {
                let unwrapped = try #require(actual)
                #expect(abs(unwrapped.mps - (exp["mps"] as! NSNumber).doubleValue) < 1e-6)
                #expect(abs(unwrapped.sigmaMps - (exp["sigmaMps"] as! NSNumber).doubleValue) < 1e-6)
                #expect(unwrapped.doppler == (exp["doppler"] as! Bool))
            } else {
                #expect(actual == nil)
            }
        }

        var filter = SpeedFilter()
        for item in doc["speedFilterSequence"] as! [[String: Any]] {
            filter = filter.update(
                elapsedMs: (item["elapsedMs"] as! NSNumber).int64Value,
                measurement: SpeedMeasurement(
                    mps: (item["mps"] as! NSNumber).doubleValue,
                    sigmaMps: (item["sigmaMps"] as! NSNumber).doubleValue,
                    doppler: true
                )
            )
            #expect(abs(filter.speedMps - (item["speedMps"] as! NSNumber).doubleValue) < 1e-6)
            #expect(abs(filter.variance - (item["variance"] as! NSNumber).doubleValue) < 1e-6)
            #expect(filter.updatedAtMs == int64OrNil(item, "updatedAtMs"))
            #expect(filter.rejectStreak == (item["rejectStreak"] as! NSNumber).intValue)
        }

        for item in doc["speedClamp"] as! [[String: Any]] {
            let actual = SpeedFilter.clamp(
                filtered: (item["filtered"] as! NSNumber).doubleValue,
                dopplerAccMps: doubleOrNil(item, "dopplerAccMps")
            )
            #expect(abs(actual - (item["expected"] as! NSNumber).doubleValue) < 1e-6)
        }

        var motion = MotionDetector()
        for item in doc["motionSequence"] as! [[String: Any]] {
            motion = motion.update(
                elapsedMs: (item["elapsedMs"] as! NSNumber).int64Value,
                speedMps: (item["speedMps"] as! NSNumber).doubleValue
            )
            #expect(motion.moving == (item["moving"] as! Bool))
            #expect(motion.fastStreak == (item["fastStreak"] as! NSNumber).intValue)
            #expect(motion.slowSinceMs == int64OrNil(item, "slowSinceMs"))
        }

        let alertDoc = doc["speedAlertSequence"] as! [String: Any]
        let limitMps = (alertDoc["limitMps"] as! NSNumber).doubleValue
        let unit = speedUnit(alertDoc["unit"] as! String)
        let vibrate = alertDoc["vibrate"] as! Bool
        let chime = alertDoc["chime"] as! Bool
        var alert = SpeedAlert()
        for item in alertDoc["steps"] as! [[String: Any]] {
            alert = alert.update(
                nowMs: (item["nowMs"] as! NSNumber).int64Value,
                speedMps: (item["speedMps"] as! NSNumber).doubleValue,
                limitMps: limitMps,
                unit: unit,
                vibrate: vibrate,
                chime: chime
            )
            #expect(alert.over == (item["over"] as! Bool))
            #expect(alert.overBy == (item["overBy"] as! NSNumber).intValue)
            #expect(alert.crossings == (item["crossings"] as! NSNumber).intValue)
            #expect(alert.vibrations == (item["vibrations"] as! NSNumber).intValue)
            #expect(alert.chimes == (item["chimes"] as! NSNumber).intValue)
            #expect(alert.lastChimeMs == int64OrNil(item, "lastChimeMs"))
        }
    }

    @Test("Gauge scales, ambient colors, and codecs match spec")
    func gaugeAndTrips() throws {
        let doc = try loadVectorJSON("gauge_and_trips.json")

        for item in doc["gaugeScales"] as! [[String: Any]] {
            let exp = item["expected"] as! [String: Any]
            let actual = GaugeScale.forSpeeds(
                unit: speedUnit(item["unit"] as! String),
                recentMaxMps: (item["recentMaxMps"] as! NSNumber).doubleValue,
                limitMps: doubleOrNil(item, "limitMps")
            )
            #expect(actual.fullScale == (exp["fullScale"] as! NSNumber).intValue)
            #expect(actual.minorStep == (exp["minorStep"] as! NSNumber).intValue)
            #expect(actual.majorStep == (exp["majorStep"] as! NSNumber).intValue)
            #expect(actual.labelStep == (exp["labelStep"] as! NSNumber).intValue)
        }

        for item in doc["ambientColors"] as! [[String: Any]] {
            let scale = GaugeScale.of(unit: .kmh, fullScale: (item["fullScaleKmh"] as! NSNumber).intValue)
            let actual = AmbientPalette.color(
                speedMps: doubleOrNil(item, "speedMps"),
                limitMps: doubleOrNil(item, "limitMps"),
                scale: scale
            )
            let expected = (item["expectedArgb"] as! NSNumber).uint32Value
            #expect(actual == expected)
        }

        let tripDoc = doc["tripCodec"] as! [String: Any]
        let tripEncoded = tripDoc["encoded"] as! String
        let trip = try #require(TripCodec.decode(tripEncoded))
        #expect(TripCodec.encode(trip) == tripEncoded)
        for bad in tripDoc["invalidInputs"] as! [String] {
            #expect(TripCodec.decode(bad) == nil)
        }

        let ckptDoc = doc["checkpointCodec"] as! [String: Any]
        let ckptEncoded = ckptDoc["encoded"] as! String
        let ckpt = try #require(TripCheckpointCodec.decode(ckptEncoded))
        #expect(TripCheckpointCodec.encode(ckpt) == ckptEncoded)
        #expect(TripCheckpoint.resumeWindowMs == (ckptDoc["resumeWindowMs"] as! NSNumber).int64Value)
    }

    @Test("End-to-end drive scenario and trip recovery")
    func driveScenarioAndRecovery() throws {
        var state = SpeedState.initial(
            settings: SpeedSettings(unit: .kmh, limitMps: 50.0 / 3.6, alertVibrate: true, alertChime: true, autoTrip: true, autoPause: true),
            odometerM: 1_000.0
        )
        // Drive 10 fixes at 16 m/s (~58 km/h)
        for i in 0..<10 {
            let t = Int64(i * 1_000)
            let sample = LocationSample(
                elapsedMs: t,
                lat: 52.52 + Double(i) * 0.00014,
                lon: 13.405,
                hAccM: 5.0,
                speedMps: 16.0,
                speedAccMps: 0.5,
                bearingDeg: 0.0,
                bearingAccDeg: 5.0,
                altMslM: 42.0,
                vAccM: 4.0
            )
            state = SpeedActions.onSample(state, sample: sample)
        }
        #expect(state.moving)
        #expect(state.trip.status == .recording)
        #expect(state.alert.over)
        #expect(state.alert.crossings == 1)
        #expect(state.alert.vibrations == 1)
        #expect(state.alert.chimes == 1)
        #expect(state.odometerM > 1_100.0)

        let ckpt = try #require(SpeedActions.checkpoint(state, nowMs: 10_000, nowEpochMs: 1_764_590_410_000))
        let plan = TripRecovery.plan(
            state: SpeedState.initial(),
            active: ckpt,
            finished: nil,
            nowMs: 50_000,
            nowEpochMs: 1_764_590_450_000,
            saveHistory: true
        )
        #expect(plan.state.trip.status == .paused)
        #expect(plan.toHistory.isEmpty)

        let end = SpeedActions.endTrip(state, nowMs: 10_000, nowEpochMs: 1_764_590_410_000)
        #expect(end.summary != nil)
        #expect(end.state.trip.status == .idle)
        #expect(!end.state.autoStartArmed)
    }
}
