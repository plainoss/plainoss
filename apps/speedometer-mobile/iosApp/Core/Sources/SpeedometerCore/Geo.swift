import Foundation

public struct LatLon: Sendable, Equatable {
    public let lat: Double
    public let lon: Double

    public init(lat: Double, lon: Double) {
        self.lat = lat
        self.lon = lon
    }
}

public enum Geo {
    public static let earthRadiusM = 6_371_008.8
    private static let rad = Double.pi / 180.0
    private static let deg = 180.0 / Double.pi

    public static func distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double) -> Double {
        let dLat = (lat2 - lat1) * rad
        let dLon = (lon2 - lon1) * rad
        let a = sin(dLat / 2) * sin(dLat / 2)
            + cos(lat1 * rad) * cos(lat2 * rad) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earthRadiusM * asin(sqrt(min(max(a, 0.0), 1.0)))
    }

    public static func bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double) -> Double {
        let phi1 = lat1 * rad
        let phi2 = lat2 * rad
        let dLon = (lon2 - lon1) * rad
        let y = sin(dLon) * cos(phi2)
        let x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return normalizeDeg(atan2(y, x) * deg)
    }

    public static func destination(lat: Double, lon: Double, bearingDeg: Double, meters: Double) -> LatLon {
        let delta = meters / earthRadiusM
        let theta = bearingDeg * rad
        let phi1 = lat * rad
        let lambda1 = lon * rad
        let phi2 = asin(sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta))
        let lambda2 = lambda1 + atan2(
            sin(theta) * sin(delta) * cos(phi1),
            cos(delta) - sin(phi1) * sin(phi2)
        )
        let rawLon = lambda2 * deg
        let normLon = (rawLon + 540.0).truncatingRemainder(dividingBy: 360.0) - 180.0
        return LatLon(lat: phi2 * deg, lon: normLon)
    }

    public static func normalizeDeg(_ deg: Double) -> Double {
        let r = deg - 360.0 * floor(deg / 360.0)
        return r >= 360.0 ? 0.0 : r
    }

    public static func compassIndex(_ deg: Double, points: Int = 8) -> Int {
        precondition(points == 4 || points == 8 || points == 16, "Unsupported compass: \(points)")
        let step = 360.0 / Double(points)
        return Int(floor(normalizeDeg(deg) / step + 0.5)) % points
    }
}
