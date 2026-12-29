import Foundation

/// Shadow cast by a vertical pole on level ground.
public struct Shadow: Sendable, Equatable {
    public static let minAltitude: Double = 0.5

    public let length: Double
    public let azimuth: Double
    public let sunAltitude: Double

    public init(length: Double, azimuth: Double, sunAltitude: Double) {
        self.length = length
        self.azimuth = azimuth
        self.sunAltitude = sunAltitude
    }

    public static func of(poleHeight: Double, sun: SunPosition) -> Shadow? {
        precondition(poleHeight >= 0.0, "Pole height must not be negative")
        if sun.altitude < minAltitude { return nil }
        return Shadow(
            length: poleHeight / tan(sun.altitude * sunRad),
            azimuth: norm360(sun.azimuth + 180.0),
            sunAltitude: sun.altitude
        )
    }
}

public struct TimedShadow: Sendable, Equatable {
    public let epochMillis: Int64
    public let shadow: Shadow

    public init(epochMillis: Int64, shadow: Shadow) {
        self.epochMillis = epochMillis
        self.shadow = shadow
    }
}

public enum ShadowSweep {
    public static func sample(
        day: SunDay,
        latitude: Double,
        longitude: Double,
        poleHeight: Double,
        stepMinutes: Int = 60,
        maxLength: Double? = nil
    ) -> [TimedShadow] {
        let cap = maxLength ?? (poleHeight * 12.0)
        let step = Int64(stepMinutes) * 60_000
        var out: [TimedShadow] = []
        var t = day.dayStartMillis
        while t <= day.dayEndMillis {
            let sun = SolarCalculator.position(epochMillis: t, latitude: latitude, longitude: longitude)
            if let sh = Shadow.of(poleHeight: poleHeight, sun: sun), sh.length <= cap {
                out.append(TimedShadow(epochMillis: t, shadow: sh))
            }
            t += step
        }
        return out
    }
}
