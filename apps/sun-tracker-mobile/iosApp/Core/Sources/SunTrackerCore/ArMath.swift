import Foundation

public struct Direction: Sendable, Equatable {
    public let azimuth: Double
    public let altitude: Double

    public init(azimuth: Double, altitude: Double) {
        self.azimuth = azimuth
        self.altitude = altitude
    }
}

public struct PathMark: Sendable, Equatable {
    public let epochMillis: Int64
    public let direction: Direction
    public let label: String
}

public struct SunPath: Sendable, Equatable {
    public let azimuths: [Double]
    public let altitudes: [Double]
    public let hours: [PathMark]
    public let sunrise: PathMark?
    public let sunset: PathMark?

    public var count: Int { azimuths.count }

    public static func of(
        day: SunDay,
        latitude: Double,
        longitude: Double,
        zoneId: String,
        stepMinutes: Int = 5
    ) -> SunPath {
        let step = Int64(stepMinutes) * 60_000
        var times: [Int64] = []
        var t = day.dayStartMillis
        while t < day.dayEndMillis {
            times.append(t)
            t += step
        }
        times.append(day.dayEndMillis)
        let positions = times.map { SolarCalculator.position(epochMillis: $0, latitude: latitude, longitude: longitude) }

        func mark(_ ts: Int64) -> PathMark {
            let p = SolarCalculator.position(epochMillis: ts, latitude: latitude, longitude: longitude)
            return PathMark(
                epochMillis: ts,
                direction: Direction(azimuth: p.azimuth, altitude: p.altitude),
                label: SunCalendar.formatTime(epochMillis: ts, zoneId: zoneId)
            )
        }

        var hours: [PathMark] = []
        var h = day.dayStartMillis
        while h < day.dayEndMillis {
            hours.append(mark(h))
            h += 3_600_000
        }

        return SunPath(
            azimuths: positions.map(\.azimuth),
            altitudes: positions.map(\.altitude),
            hours: hours,
            sunrise: day.sunrise.map(mark),
            sunset: day.sunset.map(mark)
        )
    }
}

public struct CameraOptics: Sendable, Equatable {
    public let focalLengthMm: Double
    public let sensorWidthMm: Double
    public let sensorHeightMm: Double
    public let sensorOrientation: Int

    public init(focalLengthMm: Double, sensorWidthMm: Double, sensorHeightMm: Double, sensorOrientation: Int) {
        self.focalLengthMm = focalLengthMm
        self.sensorWidthMm = sensorWidthMm
        self.sensorHeightMm = sensorHeightMm
        self.sensorOrientation = sensorOrientation
    }
}

public struct CameraFrame: Sendable, Equatable {
    public let optics: CameraOptics?
    public let streamAspect: Double

    public init(optics: CameraOptics?, streamAspect: Double) {
        self.optics = optics
        self.streamAspect = streamAspect
    }
}

public enum CameraFov {
    public static let fallbackPortraitDegrees = 60.0

    public static func verticalDegrees(
        optics: CameraOptics,
        streamAspect: Double,
        displayRotationDegrees: Int,
        viewWidth: Double,
        viewHeight: Double
    ) -> Double {
        let sensorAspect = optics.sensorWidthMm / optics.sensorHeightMm
        let streamW: Double
        let streamH: Double
        if sensorAspect > streamAspect {
            streamW = optics.sensorHeightMm * streamAspect
            streamH = optics.sensorHeightMm
        } else {
            streamW = optics.sensorWidthMm
            streamH = optics.sensorWidthMm / streamAspect
        }
        let relativeRotation = ((optics.sensorOrientation - displayRotationDegrees) % 360 + 360) % 360
        let sideways = relativeRotation == 90 || relativeRotation == 270
        let shownW = sideways ? streamH : streamW
        let shownH = sideways ? streamW : streamH
        let viewAspect = viewWidth / viewHeight
        let visibleH = (shownW / shownH >= viewAspect) ? shownH : (shownW / viewAspect)
        return 2.0 * atan(visibleH / (2.0 * optics.focalLengthMm)) * sunDeg
    }

    public static func fallbackDegrees(viewWidth: Double, viewHeight: Double) -> Double {
        if viewHeight >= viewWidth { return fallbackPortraitDegrees }
        return 2.0 * atan(tan(fallbackPortraitDegrees / 2.0 * sunRad) * viewHeight / viewWidth) * sunDeg
    }
}

public struct HorizonLine: Sendable, Equatable {
    public let pointU: Double
    public let pointV: Double
    public let skyU: Double
    public let skyV: Double
}

public enum Horizon {
    public static func focalPx(height: Double, verticalFovDegrees: Double) -> Double {
        (height / 2.0) / tan(verticalFovDegrees / 2.0 * sunRad)
    }

    public static func line(pose: CameraPose, focalPx: Double) -> HorizonLine? {
        let nu = pose.right.z
        let nv = -pose.up.z
        let length = hypot(nu, nv)
        if length < 1e-6 { return nil }
        let offset = -focalPx * pose.forward.z / length
        return HorizonLine(
            pointU: nu / length * offset,
            pointV: nv / length * offset,
            skyU: nu / length,
            skyV: nv / length
        )
    }
}

public enum PoseMath {
    public static func cameraPose(rotation r: [Double], displayRotation: Int, declinationDegrees: Double) -> CameraPose {
        precondition(r.count == 9, "Rotation matrix must have 9 entries")
        let x = Vec3(r[0], r[3], r[6])
        let y = Vec3(r[1], r[4], r[7])
        let z = Vec3(r[2], r[5], r[8])
        let right: Vec3
        let up: Vec3
        switch displayRotation & 3 {
        case 0: (right, up) = (x, y)
        case 1: (right, up) = (-y, x)
        case 2: (right, up) = (-x, -y)
        default: (right, up) = (y, -x)
        }
        return CameraPose(
            right: toTrueNorth(right, declinationDegrees: declinationDegrees),
            up: toTrueNorth(up, declinationDegrees: declinationDegrees),
            forward: toTrueNorth(-z, declinationDegrees: declinationDegrees)
        )
    }

    /// Converts Core Motion's attitude rotationMatrix (X=North, Y=West, Z=Up -> device)
    /// into row-major ENU rotation matrix expected by `PoseMath.cameraPose`.
    public static func enuRotationFromCoreMotion(
        m11: Double, m12: Double, m13: Double,
        m21: Double, m22: Double, m23: Double,
        m31: Double, m32: Double, m33: Double
    ) -> [Double] {
        [
            -m12, -m22, -m32,
            m11, m21, m31,
            m13, m23, m33,
        ]
    }

    public static func toTrueNorth(_ v: Vec3, declinationDegrees: Double) -> Vec3 {
        let d = declinationDegrees * sunRad
        return Vec3(
            v.x * cos(d) + v.y * sin(d),
            -v.x * sin(d) + v.y * cos(d),
            v.z
        )
    }

    public static func pitch(_ pose: CameraPose) -> Double {
        asin(clampDouble(pose.forward.z, -1.0, 1.0)) * sunDeg
    }

    public static func heading(_ pose: CameraPose) -> Double {
        let f = pose.forward
        let source = hypot(f.x, f.y) > 0.2 ? f : pose.up
        return norm360(atan2(source.x, source.y) * sunDeg)
    }
}

public final class PoseSmoother {
    private let minFraction: Double
    private let fastAngleDegrees: Double
    private var current: Quaternion?

    public init(minFraction: Double = 0.12, fastAngleDegrees: Double = 15.0) {
        self.minFraction = minFraction
        self.fastAngleDegrees = fastAngleDegrees
    }

    public func update(_ matrix: [Double]) -> [Double] {
        let target = Quaternion.fromMatrix(matrix)
        let next: Quaternion
        if let previous = current {
            let angle = previous.angleTo(target)
            let fraction = clampDouble(minFraction + (1.0 - minFraction) * angle / fastAngleDegrees, minFraction, 1.0)
            next = previous.slerp(to: target, t: fraction)
        } else {
            next = target
        }
        current = next
        return next.toMatrix()
    }

    public func reset() {
        current = nil
    }

    private struct Quaternion {
        let w: Double
        let x: Double
        let y: Double
        let z: Double

        func dot(_ o: Quaternion) -> Double { w * o.w + x * o.x + y * o.y + z * o.z }

        func angleTo(_ o: Quaternion) -> Double {
            2.0 * acos(min(abs(dot(o)), 1.0)) * sunDeg
        }

        func slerp(to: Quaternion, t: Double) -> Quaternion {
            var d = dot(to)
            let end: Quaternion
            if d < 0 {
                end = Quaternion(w: -to.w, x: -to.x, y: -to.y, z: -to.z)
                d = -d
            } else {
                end = to
            }
            if d > 0.9995 {
                return Quaternion(
                    w: w + (end.w - w) * t,
                    x: x + (end.x - x) * t,
                    y: y + (end.y - y) * t,
                    z: z + (end.z - z) * t
                ).normalized()
            }
            let theta = acos(d)
            let sinTheta = sin(theta)
            let a = sin((1.0 - t) * theta) / sinTheta
            let b = sin(t * theta) / sinTheta
            return Quaternion(
                w: a * w + b * end.w,
                x: a * x + b * end.x,
                y: a * y + b * end.y,
                z: a * z + b * end.z
            )
        }

        func normalized() -> Quaternion {
            let n = sqrt(dot(self))
            return Quaternion(w: w / n, x: x / n, y: y / n, z: z / n)
        }

        func toMatrix() -> [Double] {
            [
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y),
            ]
        }

        static func fromMatrix(_ m: [Double]) -> Quaternion {
            let trace = m[0] + m[4] + m[8]
            let q: Quaternion
            if trace > 0 {
                let s = sqrt(trace + 1.0) * 2.0
                q = Quaternion(w: 0.25 * s, x: (m[7] - m[5]) / s, y: (m[2] - m[6]) / s, z: (m[3] - m[1]) / s)
            } else if m[0] > m[4] && m[0] > m[8] {
                let s = sqrt(1.0 + m[0] - m[4] - m[8]) * 2.0
                q = Quaternion(w: (m[7] - m[5]) / s, x: 0.25 * s, y: (m[1] + m[3]) / s, z: (m[2] + m[6]) / s)
            } else if m[4] > m[8] {
                let s = sqrt(1.0 + m[4] - m[0] - m[8]) * 2.0
                q = Quaternion(w: (m[2] - m[6]) / s, x: (m[1] + m[3]) / s, y: 0.25 * s, z: (m[5] + m[7]) / s)
            } else {
                let s = sqrt(1.0 + m[8] - m[0] - m[4]) * 2.0
                q = Quaternion(w: (m[3] - m[1]) / s, x: (m[2] + m[6]) / s, y: (m[5] + m[7]) / s, z: 0.25 * s)
            }
            return q.normalized()
        }
    }
}

public enum Turn: String, CaseIterable, Sendable, Hashable {
    case up = "Up"
    case right = "Right"
    case down = "Down"
    case left = "Left"
}

public struct GuidancePhrase: Sendable, Equatable {
    public let key: String
    public let args: [Int]
}

public struct EdgeArrow: Sendable, Equatable {
    public let x: Double
    public let y: Double
    public let angleDegrees: Double
    public let turn: Turn
}

public enum SunGuidance {
    private static let phraseKeys: [[String]] = [
        ["ar_sun_ahead_level", "ar_sun_ahead_up", "ar_sun_ahead_down"],
        ["ar_sun_behind_level", "ar_sun_behind_up", "ar_sun_behind_down"],
        ["ar_sun_right_level", "ar_sun_right_up", "ar_sun_right_down"],
        ["ar_sun_left_level", "ar_sun_left_up", "ar_sun_left_down"],
    ]

    public static func edgeArrow(width: Double, height: Double, margin: Double, angleDegrees: Double) -> EdgeArrow {
        let dx = sin(angleDegrees * sunRad)
        let dy = -cos(angleDegrees * sunRad)
        let halfW = max(width / 2.0 - margin, 0.0)
        let halfH = max(height / 2.0 - margin, 0.0)
        let tx = abs(dx) < 1e-9 ? Double.greatestFiniteMagnitude : halfW / abs(dx)
        let ty = abs(dy) < 1e-9 ? Double.greatestFiniteMagnitude : halfH / abs(dy)
        let t = min(tx, ty)
        return EdgeArrow(
            x: width / 2.0 + dx * t,
            y: height / 2.0 + dy * t,
            angleDegrees: norm360(angleDegrees),
            turn: turnFor(angleDegrees)
        )
    }

    public static func turnFor(_ angleDegrees: Double) -> Turn {
        let a = norm360(angleDegrees)
        if a >= 45.0 && a <= 135.0 { return .right }
        if a > 135.0 && a <= 225.0 { return .down }
        if a > 225.0 && a <= 315.0 { return .left }
        return .up
    }

    public static func describe(pose: CameraPose, sunAzimuth: Double, sunAltitude: Double) -> GuidancePhrase {
        let side = Int(wrap180(sunAzimuth - PoseMath.heading(pose)).rounded())
        let rise = Int((sunAltitude - PoseMath.pitch(pose)).rounded())
        let horizontal: Int
        if abs(side) <= 2 { horizontal = 0 }
        else if abs(side) >= 178 { horizontal = 1 }
        else if side > 0 { horizontal = 2 }
        else { horizontal = 3 }

        let vertical: Int
        if abs(rise) <= 2 { vertical = 0 }
        else if rise > 0 { vertical = 1 }
        else { vertical = 2 }

        var args: [Int] = []
        if horizontal >= 2 { args.append(abs(side)) }
        if vertical >= 1 { args.append(abs(rise)) }
        return GuidancePhrase(key: phraseKeys[horizontal][vertical], args: args)
    }
}

public enum HeadingAlignment {
    public static let minSunAltitude = 1.0

    public static func offsetFor(currentHeading: Double, sunAzimuth: Double, currentOffset: Double) -> Double {
        wrap180(currentOffset + wrap180(sunAzimuth - currentHeading))
    }
}
