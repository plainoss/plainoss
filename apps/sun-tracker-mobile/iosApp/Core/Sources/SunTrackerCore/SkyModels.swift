import Foundation

public typealias Argb = UInt32

public struct Vec3: Sendable, Equatable {
    public let x: Double
    public let y: Double
    public let z: Double

    public init(_ x: Double, _ y: Double, _ z: Double) {
        self.x = x
        self.y = y
        self.z = z
    }

    public static func - (lhs: Vec3, rhs: Vec3) -> Vec3 {
        Vec3(lhs.x - rhs.x, lhs.y - rhs.y, lhs.z - rhs.z)
    }

    public static prefix func - (v: Vec3) -> Vec3 {
        Vec3(-v.x, -v.y, -v.z)
    }

    public func dot(_ o: Vec3) -> Double {
        x * o.x + y * o.y + z * o.z
    }

    public static func fromHorizontal(azimuth: Double, altitude: Double) -> Vec3 {
        let alt = altitude * sunRad
        let az = azimuth * sunRad
        return Vec3(cos(alt) * sin(az), cos(alt) * cos(az), sin(alt))
    }
}

public struct CameraPose: Sendable, Equatable {
    public let right: Vec3
    public let up: Vec3
    public let forward: Vec3

    public init(right: Vec3, up: Vec3, forward: Vec3) {
        self.right = right
        self.up = up
        self.forward = forward
    }

    public static func fromHeadingPitch(heading: Double, pitch: Double, roll: Double = 0.0) -> CameraPose {
        let forward = Vec3.fromHorizontal(azimuth: heading, altitude: pitch)
        let flatRight = Vec3(cos(heading * sunRad), -sin(heading * sunRad), 0.0)
        let upNoRoll = Vec3.fromHorizontal(azimuth: heading, altitude: pitch + 90.0)
        let r = roll * sunRad
        let right = Vec3(
            flatRight.x * cos(r) + upNoRoll.x * sin(r),
            flatRight.y * cos(r) + upNoRoll.y * sin(r),
            flatRight.z * cos(r) + upNoRoll.z * sin(r)
        )
        let up = Vec3(
            upNoRoll.x * cos(r) - flatRight.x * sin(r),
            upNoRoll.y * cos(r) - flatRight.y * sin(r),
            upNoRoll.z * cos(r) - flatRight.z * sin(r)
        )
        return CameraPose(right: right, up: up, forward: forward)
    }
}

public struct ScreenPoint: Sendable, Equatable {
    public let x: Double
    public let y: Double
    public let inFront: Bool

    public init(x: Double, y: Double, inFront: Bool) {
        self.x = x
        self.y = y
        self.inFront = inFront
    }
}

public struct SkyProjection: Sendable {
    public let width: Double
    public let height: Double
    private let focal: Double

    public init(width: Double, height: Double, verticalFovDegrees: Double) {
        self.width = width
        self.height = height
        self.focal = (height / 2.0) / tan(verticalFovDegrees / 2.0 * sunRad)
    }

    public func project(pose: CameraPose, azimuth: Double, altitude: Double) -> ScreenPoint {
        let d = Vec3.fromHorizontal(azimuth: azimuth, altitude: altitude)
        let z = d.dot(pose.forward)
        let x = d.dot(pose.right)
        let y = d.dot(pose.up)
        let safeZ = z > 1e-6 ? z : 1e-6
        return ScreenPoint(
            x: width / 2.0 + focal * x / safeZ,
            y: height / 2.0 - focal * y / safeZ,
            inFront: z > 0
        )
    }

    public func directionAngle(pose: CameraPose, azimuth: Double, altitude: Double) -> Double {
        let d = Vec3.fromHorizontal(azimuth: azimuth, altitude: altitude)
        let x = d.dot(pose.right)
        let y = d.dot(pose.up)
        return norm360(atan2(x, y) * sunDeg)
    }
}

public struct SkyColors: Sendable, Equatable {
    public let zenith: Argb
    public let horizon: Argb
    public let glow: Argb
    public let starAlpha: Double
    public let isDark: Bool

    public init(zenith: Argb, horizon: Argb, glow: Argb, starAlpha: Double, isDark: Bool) {
        self.zenith = zenith
        self.horizon = horizon
        self.glow = glow
        self.starAlpha = starAlpha
        self.isDark = isDark
    }
}

public enum SkyPalette {
    private struct Key: Sendable {
        let altitude: Double
        let zenith: Argb
        let horizon: Argb
        let glow: Argb
        let stars: Double
    }

    private static let keys: [Key] = [
        Key(altitude: -90.0, zenith: 0xFF05070F, horizon: 0xFF0B1022, glow: 0xFF1A2040, stars: 1.0),
        Key(altitude: -18.0, zenith: 0xFF070A18, horizon: 0xFF121A38, glow: 0xFF232B55, stars: 1.0),
        Key(altitude: -12.0, zenith: 0xFF0B1230, horizon: 0xFF26305E, glow: 0xFF4A4C86, stars: 0.7),
        Key(altitude: -6.0, zenith: 0xFF142352, horizon: 0xFF4F5A9A, glow: 0xFFB07A9C, stars: 0.25),
        Key(altitude: -4.0, zenith: 0xFF1C3168, horizon: 0xFF7A78B0, glow: 0xFFE59A7E, stars: 0.08),
        Key(altitude: 0.0, zenith: 0xFF2D4C8C, horizon: 0xFFE9A27A, glow: 0xFFFFB26B, stars: 0.0),
        Key(altitude: 6.0, zenith: 0xFF3B6DB4, horizon: 0xFFF4C690, glow: 0xFFFFD08A, stars: 0.0),
        Key(altitude: 15.0, zenith: 0xFF3F7CC8, horizon: 0xFFB7D3EE, glow: 0xFFFFF0C8, stars: 0.0),
        Key(altitude: 90.0, zenith: 0xFF2F6FC4, horizon: 0xFFA9CDEF, glow: 0xFFFFFFF0, stars: 0.0),
    ]

    public static func forAltitude(_ altitude: Double) -> SkyColors {
        let a = clampDouble(altitude, -90.0, 90.0)
        let upper = max(keys.firstIndex(where: { $0.altitude >= a }) ?? 1, 1)
        let k0 = keys[upper - 1]
        let k1 = keys[upper]
        let f = clampDouble((a - k0.altitude) / (k1.altitude - k0.altitude), 0.0, 1.0)
        return SkyColors(
            zenith: lerp(from: k0.zenith, to: k1.zenith, fraction: f),
            horizon: lerp(from: k0.horizon, to: k1.horizon, fraction: f),
            glow: lerp(from: k0.glow, to: k1.glow, fraction: f),
            starAlpha: k0.stars + (k1.stars - k0.stars) * f,
            isDark: a < 2.0
        )
    }

    public static func lerp(from: Argb, to: Argb, fraction: Double) -> Argb {
        func channel(_ shift: UInt32) -> UInt32 {
            let a = Double((from >> shift) & 0xFF)
            let b = Double((to >> shift) & 0xFF)
            let c = UInt32(max(0, min(255, Int((a + (b - a) * fraction).rounded()))))
            return (c & 0xFF) << shift
        }
        return channel(24) | channel(16) | channel(8) | channel(0)
    }
}

public struct TrackSample: Sendable, Equatable {
    public let epochMillis: Int64
    public let azimuth: Double
    public let altitude: Double

    public init(epochMillis: Int64, azimuth: Double, altitude: Double) {
        self.epochMillis = epochMillis
        self.azimuth = azimuth
        self.altitude = altitude
    }
}

public struct SunTrack: Sendable, Equatable {
    public static let stepMinutes = 10
    public let samples: [TrackSample]
    public let maxAltitude: Double

    public init(samples: [TrackSample]) {
        self.samples = samples
        self.maxAltitude = samples.map(\.altitude).max() ?? 0.0
    }

    public static func forDay(_ day: SunDay, latitude: Double, longitude: Double) -> SunTrack {
        let step = Int64(stepMinutes) * 60_000
        var times: [Int64] = []
        var t = day.dayStartMillis
        while t < day.dayEndMillis {
            times.append(t)
            t += step
        }
        times.append(day.dayEndMillis)
        let samples = times.map { ts -> TrackSample in
            let p = SolarCalculator.position(epochMillis: ts, latitude: latitude, longitude: longitude)
            return TrackSample(epochMillis: ts, azimuth: p.azimuth, altitude: p.altitude)
        }
        return SunTrack(samples: samples)
    }
}

public struct SkyFrame: Sendable, Equatable {
    public static let nominalField = 240.0
    public static let maxField = 330.0
    public static let fieldMargin = 8.0
    public static let minAltitudeScale = 40.0
    public static let altitudeHeadroom = 1.35

    public let width: Double
    public let top: Double
    public let horizon: Double
    public let centreAzimuth: Double
    public let fieldDegrees: Double
    public let altitudeScale: Double

    public init(width: Double, top: Double, horizon: Double, centreAzimuth: Double, fieldDegrees: Double, altitudeScale: Double) {
        self.width = width
        self.top = top
        self.horizon = horizon
        self.centreAzimuth = centreAzimuth
        self.fieldDegrees = fieldDegrees
        self.altitudeScale = altitudeScale
    }

    public func x(azimuth: Double) -> Double {
        width / 2.0 + SkyGeometry.relativeAzimuth(azimuth, centre: centreAzimuth) / fieldDegrees * width
    }

    public func y(altitude: Double) -> Double {
        horizon - altitude / altitudeScale * (horizon - top)
    }

    public func isInField(azimuth: Double) -> Bool {
        abs(SkyGeometry.relativeAzimuth(azimuth, centre: centreAzimuth)) <= fieldDegrees / 2.0
    }

    public static func forTrack(_ track: SunTrack, latitude: Double, width: Double, top: Double, horizon: Double) -> SkyFrame {
        let centre = SkyGeometry.equatorFacingAzimuth(latitude: latitude)
        let widest = track.samples.filter { $0.altitude >= 0.0 }
            .map { abs(SkyGeometry.relativeAzimuth($0.azimuth, centre: centre)) }
            .max()
        let field = widest.map { clampDouble(2.0 * ($0 + fieldMargin), nominalField, maxField) } ?? nominalField
        return SkyFrame(width: width, top: top, horizon: horizon, centreAzimuth: centre, fieldDegrees: field, altitudeScale: altitudeScale(maxAltitude: track.maxAltitude))
    }

    public static func altitudeScale(maxAltitude: Double) -> Double {
        clampDouble(maxAltitude * altitudeHeadroom, minAltitudeScale, 90.0)
    }
}

public struct ArcPoint: Sendable, Equatable {
    public let epochMillis: Int64
    public let x: Double
    public let y: Double

    public init(epochMillis: Int64, x: Double, y: Double) {
        self.epochMillis = epochMillis
        self.x = x
        self.y = y
    }
}

public struct ArcSegment: Sendable, Equatable {
    public let points: [ArcPoint]
    public let aboveHorizon: Bool

    public init(points: [ArcPoint], aboveHorizon: Bool) {
        self.points = points
        self.aboveHorizon = aboveHorizon
    }
}

public enum SkyGeometry {
    public static func equatorFacingAzimuth(latitude: Double) -> Double {
        latitude >= 0.0 ? 180.0 : 0.0
    }

    public static func relativeAzimuth(_ azimuth: Double, centre: Double) -> Double {
        wrap180(azimuth - centre)
    }

    public static func arcSegments(track: SunTrack, frame: SkyFrame) -> [ArcSegment] {
        var result: [ArcSegment] = []
        var current: [ArcPoint] = []
        var above: Bool?

        func project(_ s: TrackSample) -> ArcPoint {
            ArcPoint(epochMillis: s.epochMillis, x: frame.x(azimuth: s.azimuth), y: frame.y(altitude: s.altitude))
        }
        func flush(_ nextAbove: Bool?) {
            if current.count >= 2 {
                result.append(ArcSegment(points: current, aboveHorizon: above ?? false))
            }
            current = []
            above = nextAbove
        }

        for (i, s) in track.samples.enumerated() {
            let isAbove = s.altitude >= 0.0
            if i > 0 {
                let prev = track.samples[i - 1]
                let wraps = abs(relativeAzimuth(s.azimuth, centre: frame.centreAzimuth) - relativeAzimuth(prev.azimuth, centre: frame.centreAzimuth)) > 180.0
                if wraps {
                    flush(isAbove)
                } else if isAbove != above {
                    let f = prev.altitude / (prev.altitude - s.altitude)
                    let crossing = TrackSample(
                        epochMillis: prev.epochMillis + Int64((Double(s.epochMillis - prev.epochMillis) * f).rounded()),
                        azimuth: prev.azimuth + relativeAzimuth(s.azimuth, centre: prev.azimuth) * f,
                        altitude: 0.0
                    )
                    current.append(project(crossing))
                    flush(isAbove)
                    current.append(project(crossing))
                }
            } else {
                above = isAbove
            }
            current.append(project(s))
        }
        flush(nil)
        return result
    }

    public static func nearestArcTime(
        segments: [ArcSegment],
        x: Double,
        y: Double,
        maxDistance: Double,
        visibleBottom: Double
    ) -> Int64? {
        var best: Int64?
        var bestDistance = maxDistance
        for segment in segments {
            guard segment.points.count >= 2 else { continue }
            for i in 0..<(segment.points.count - 1) {
                let a = segment.points[i]
                let b = segment.points[i + 1]
                if a.y > visibleBottom && b.y > visibleBottom { continue }
                let dx = b.x - a.x
                let dy = b.y - a.y
                let lenSq = dx * dx + dy * dy
                let f = lenSq == 0.0 ? 0.0 : clampDouble(((x - a.x) * dx + (y - a.y) * dy) / lenSq, 0.0, 1.0)
                let dist = hypot(a.x + dx * f - x, a.y + dy * f - y)
                if dist <= bestDistance {
                    bestDistance = dist
                    best = a.epochMillis + Int64((Double(b.epochMillis - a.epochMillis) * f).rounded())
                }
            }
        }
        return best
    }
}

public struct HorizonEvent: Sendable, Equatable {
    public let epochMillis: Int64
    public let isSunrise: Bool

    public init(epochMillis: Int64, isSunrise: Bool) {
        self.epochMillis = epochMillis
        self.isSunrise = isSunrise
    }
}

public extension SunDay {
    func horizonEvents() -> [HorizonEvent] {
        var list: [HorizonEvent] = []
        if let sr = sunrise { list.append(HorizonEvent(epochMillis: sr, isSunrise: true)) }
        if let ss = sunset { list.append(HorizonEvent(epochMillis: ss, isSunrise: false)) }
        return list.sorted { $0.epochMillis < $1.epochMillis }
    }
}

public struct SkyDay: Sendable, Equatable {
    public let previous: SunDay
    public let today: SunDay
    public let next: SunDay
    public let track: SunTrack
    public let spans: [PhaseSpan]
    public let horizonEvents: [HorizonEvent]

    public var dayLengthChangeMillis: Int64 {
        today.dayLengthMillis - previous.dayLengthMillis
    }

    public static func compute(place: Place, date: CalendarDate) -> SkyDay {
        let lat = place.point.latitude
        let lon = place.point.longitude
        let today = SunCalendar.sunDay(date: date, latitude: lat, longitude: lon, zoneId: place.zoneId)
        let prev = SunCalendar.sunDay(date: date.addingDays(-1), latitude: lat, longitude: lon, zoneId: place.zoneId)
        let next = SunCalendar.sunDay(date: date.addingDays(1), latitude: lat, longitude: lon, zoneId: place.zoneId)
        return SkyDay(
            previous: prev,
            today: today,
            next: next,
            track: SunTrack.forDay(today, latitude: lat, longitude: lon),
            spans: PhaseTimeline.spans(day: today, latitude: lat, longitude: lon),
            horizonEvents: today.horizonEvents() + next.horizonEvents()
        )
    }

    public static func firstHorizonEvent(from: CalendarDate, place: Place, maxDays: Int = 200) -> HorizonEvent? {
        for offset in 0..<maxDays {
            let day = SunCalendar.sunDay(
                date: from.addingDays(offset),
                latitude: place.point.latitude,
                longitude: place.point.longitude,
                zoneId: place.zoneId
            )
            if let first = day.horizonEvents().first {
                return first
            }
        }
        return nil
    }

    public static func nextHorizonEvent(events: [HorizonEvent], fromMillis: Int64) -> HorizonEvent? {
        events.filter { $0.epochMillis > fromMillis }.min { $0.epochMillis < $1.epochMillis }
    }

    public static func phaseWindows(spans: [PhaseSpan], phase: SunPhase, zoneId: String) -> String? {
        let matching = spans.filter { $0.phase == phase }
        guard !matching.isEmpty else { return nil }
        return matching.map {
            "\(SunCalendar.formatTime(epochMillis: $0.startMillis, zoneId: zoneId))–\(SunCalendar.formatTime(epochMillis: $0.endMillis, zoneId: zoneId))"
        }.joined(separator: " · ")
    }
}

public struct Star: Sendable, Equatable {
    public let x: Double
    public let y: Double
    public let radiusPt: Double
    public let phase: Double
    public let speed: Int
}

public enum SkyStars {
    public static let field: [Star] = {
        var state: UInt64 = 7
        func nextUnit() -> Double {
            // Deterministic splitmix64 PRNG so constellation is identical on every launch & snapshot.
            state &+= 0x9E3779B97F4A7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
            z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
            z = z ^ (z >> 31)
            return Double(z >> 11) * (1.0 / Double(1 << 53))
        }
        return (0..<120).map { _ in
            Star(
                x: nextUnit(),
                y: pow(nextUnit(), 1.6),
                radiusPt: 0.5 + nextUnit() * 0.9,
                phase: nextUnit() * 2.0 * Double.pi,
                speed: 1 + Int(nextUnit() * 3.0) % 3
            )
        }
    }()
}

public struct HillLayer: Sendable, Equatable {
    public let baseFraction: Double
    public let amplitudePt: Double
    public let darkness: Double
    public let seed: Int
}

public struct WindowLight: Sendable, Equatable {
    public let layer: Int
    public let x: Double
    public let depthPt: Double
}

public enum SkyLandscape {
    public static let layers: [HillLayer] = [
        HillLayer(baseFraction: 0.08, amplitudePt: 14, darkness: 0.50, seed: 1),
        HillLayer(baseFraction: 0.45, amplitudePt: 20, darkness: 0.68, seed: 2),
        HillLayer(baseFraction: 0.85, amplitudePt: 26, darkness: 0.84, seed: 3),
    ]

    public static let windows: [WindowLight] = [
        WindowLight(layer: 1, x: 0.17, depthPt: 9),
        WindowLight(layer: 1, x: 0.21, depthPt: 15),
        WindowLight(layer: 1, x: 0.86, depthPt: 11),
        WindowLight(layer: 2, x: 0.08, depthPt: 16),
        WindowLight(layer: 2, x: 0.60, depthPt: 12),
        WindowLight(layer: 2, x: 0.64, depthPt: 19),
        WindowLight(layer: 2, x: 0.69, depthPt: 13),
    ]

    public static func ridge(x: Double, seed: Int) -> Double {
        let twoPi = 2.0 * Double.pi
        let s = Double(seed)
        return 0.5
            + 0.30 * sin(twoPi * (1.3 * x + 0.13 * s))
            + 0.15 * sin(twoPi * (3.1 * x + 0.37 * s))
            + 0.05 * sin(twoPi * (7.3 * x + 0.71 * s))
    }
}
