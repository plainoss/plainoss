import Foundation

public let sunRad = Double.pi / 180.0
public let sunDeg = 180.0 / Double.pi

public func norm360(_ x: Double) -> Double {
    let r = x.truncatingRemainder(dividingBy: 360.0)
    return r < 0 ? r + 360.0 : r
}

public func wrap180(_ degrees: Double) -> Double {
    let r = (degrees + 180.0).truncatingRemainder(dividingBy: 360.0)
    return (r < 0 ? r + 360.0 : r) - 180.0
}

public func clampDouble(_ value: Double, _ lo: Double, _ hi: Double) -> Double {
    min(max(value, lo), hi)
}

/// Sun position as seen by an observer on the ground.
public struct SunPosition: Sendable, Equatable {
    public let azimuth: Double
    public let altitude: Double
    public let geometricAltitude: Double
    public let declination: Double
    public let equationOfTimeMinutes: Double

    public init(
        azimuth: Double,
        altitude: Double,
        geometricAltitude: Double,
        declination: Double,
        equationOfTimeMinutes: Double
    ) {
        self.azimuth = azimuth
        self.altitude = altitude
        self.geometricAltitude = geometricAltitude
        self.declination = declination
        self.equationOfTimeMinutes = equationOfTimeMinutes
    }

    public var isUp: Bool {
        geometricAltitude > SunEvent.sunrise.altitude
    }
}

/// NOAA solar position algorithm (Meeus-based).
public enum SolarCalculator {
    public static func position(epochMillis: Int64, latitude: Double, longitude: Double) -> SunPosition {
        let julianDay = Double(epochMillis) / 86_400_000.0 + 2_440_587.5
        let t = (julianDay - 2_451_545.0) / 36_525.0
        let meanLongitude = norm360(280.46646 + t * (36_000.76983 + 0.0003032 * t))
        let meanAnomaly = 357.52911 + t * (35_999.05029 - 0.0001537 * t)
        let eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        let center = sin(meanAnomaly * sunRad) * (1.914602 - t * (0.004817 + 0.000014 * t))
            + sin(2.0 * meanAnomaly * sunRad) * (0.019993 - 0.000101 * t)
            + sin(3.0 * meanAnomaly * sunRad) * 0.000289
        let omega = 125.04 - 1_934.136 * t
        let apparentLongitude = meanLongitude + center - 0.00569 - 0.00478 * sin(omega * sunRad)
        let meanObliquity = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        let obliquity = meanObliquity + 0.00256 * cos(omega * sunRad)
        let declination = asin(sin(obliquity * sunRad) * sin(apparentLongitude * sunRad)) * sunDeg
        let tanHalf = tan(obliquity / 2.0 * sunRad)
        let y = tanHalf * tanHalf
        let equationOfTime = 4.0 * sunDeg * (
            y * sin(2.0 * meanLongitude * sunRad)
                - 2.0 * eccentricity * sin(meanAnomaly * sunRad)
                + 4.0 * eccentricity * y * sin(meanAnomaly * sunRad) * cos(2.0 * meanLongitude * sunRad)
                - 0.5 * y * y * sin(4.0 * meanLongitude * sunRad)
                - 1.25 * eccentricity * eccentricity * sin(2.0 * meanAnomaly * sunRad)
        )
        let rem = ((epochMillis % 86_400_000) + 86_400_000) % 86_400_000
        let utcMinutes = Double(rem) / 60_000.0
        let trueSolarTime = norm360((utcMinutes + equationOfTime + 4.0 * longitude) / 4.0) * 4.0
        let hourAngle = trueSolarTime / 4.0 - 180.0
        let cosZenith = clampDouble(
            sin(latitude * sunRad) * sin(declination * sunRad)
                + cos(latitude * sunRad) * cos(declination * sunRad) * cos(hourAngle * sunRad),
            -1.0,
            1.0
        )
        let zenith = acos(cosZenith) * sunDeg
        let azimuth = atan2(
            sin(hourAngle * sunRad),
            cos(hourAngle * sunRad) * sin(latitude * sunRad) - tan(declination * sunRad) * cos(latitude * sunRad)
        ) * sunDeg + 180.0
        let geometricAltitude = 90.0 - zenith
        return SunPosition(
            azimuth: norm360(azimuth),
            altitude: geometricAltitude + refractionDegrees(geometricAltitude),
            geometricAltitude: geometricAltitude,
            declination: declination,
            equationOfTimeMinutes: equationOfTime
        )
    }

    public static func refractionDegrees(_ altitude: Double) -> Double {
        let arcSeconds: Double
        if altitude > 85.0 {
            arcSeconds = 0.0
        } else if altitude > 5.0 {
            let te = tan(altitude * sunRad)
            let te3 = te * te * te
            let te5 = te3 * te * te
            arcSeconds = 58.1 / te - 0.07 / te3 + 0.000086 / te5
        } else if altitude > -0.575 {
            arcSeconds = 1_735.0 + altitude * (-518.2 + altitude * (103.4 + altitude * (-12.79 + altitude * 0.711)))
        } else {
            arcSeconds = -20.774 / tan(altitude * sunRad)
        }
        return abs(arcSeconds) > 3_600.0 ? 0.0 : arcSeconds / 3_600.0
    }
}
