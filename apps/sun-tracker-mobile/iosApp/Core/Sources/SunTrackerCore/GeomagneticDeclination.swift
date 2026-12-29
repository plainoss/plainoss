import Foundation

/// Pure-Swift magnetic declination using World Magnetic Model 2025 (WMM2025, 2025.0–2030.0).
public enum GeomagneticDeclination {
    private static let maxDegree = 12
    private static let epoch = 2025.0
    private static let minYear = 2025.0
    private static let maxYear = 2030.0
    private static let wgs84AKm = 6378.137
    private static let wgs84F = 1.0 / 298.257223563
    private static let wgs84E2 = wgs84F * (2.0 - wgs84F)
    private static let referenceRadiusKm = 6371.2

    public static func declinationDegrees(
        latitude: Double,
        longitude: Double,
        epochMillis: Int64,
        altitudeKm: Double = 0.0
    ) -> Double {
        declinationDegrees(
            latitude: latitude,
            longitude: longitude,
            decimalYear: clampDouble(decimalYear(epochMillis: epochMillis), minYear, maxYear),
            altitudeKm: altitudeKm
        )
    }

    public static func declinationDegrees(
        latitude: Double,
        longitude: Double,
        decimalYear: Double,
        altitudeKm: Double = 0.0
    ) -> Double {
        let dt = decimalYear - epoch
        let latRad = clampDouble(latitude, -89.999999, 89.999999) * sunRad
        let lonRad = longitude * sunRad
        let sinLat = sin(latRad)
        let cosLat = cos(latRad)

        let rc = wgs84AKm / sqrt(1.0 - wgs84E2 * sinLat * sinLat)
        let xp = (rc + altitudeKm) * cosLat
        let zp = (rc * (1.0 - wgs84E2) + altitudeKm) * sinLat
        let r = hypot(xp, zp)
        let sinPhi = zp / r
        let cosPhi = xp / r
        let phiGc = atan2(zp, xp)

        var p = Array(repeating: Array(repeating: 0.0, count: maxDegree + 1), count: maxDegree + 1)
        var dp = Array(repeating: Array(repeating: 0.0, count: maxDegree + 1), count: maxDegree + 1)
        p[0][0] = 1.0

        for n in 1...maxDegree {
            for m in 0...n {
                if n == m {
                    if n == 1 {
                        p[n][n] = cosPhi * p[n - 1][n - 1]
                        dp[n][n] = cosPhi * dp[n - 1][n - 1] - sinPhi * p[n - 1][n - 1]
                    } else {
                        let k = sqrt(Double(2 * n - 1) / Double(2 * n))
                        p[n][n] = k * cosPhi * p[n - 1][n - 1]
                        dp[n][n] = k * (cosPhi * dp[n - 1][n - 1] - sinPhi * p[n - 1][n - 1])
                    }
                } else if n == 1 && m == 0 {
                    p[1][0] = sinPhi * p[0][0]
                    dp[1][0] = sinPhi * dp[0][0] + cosPhi * p[0][0]
                } else {
                    let denom = Double(n * n - m * m)
                    let k1 = Double(2 * n - 1) / sqrt(denom)
                    let k2 = (n - 2 >= m) ? sqrt(Double((n - 1) * (n - 1) - m * m) / denom) : 0.0
                    let p2 = (n - 2 >= m) ? p[n - 2][m] : 0.0
                    let dp2 = (n - 2 >= m) ? dp[n - 2][m] : 0.0
                    p[n][m] = k1 * sinPhi * p[n - 1][m] - k2 * p2
                    dp[n][m] = k1 * (sinPhi * dp[n - 1][m] + cosPhi * p[n - 1][m]) - k2 * dp2
                }
            }
        }

        let cosM = (0...maxDegree).map { cos(Double($0) * lonRad) }
        let sinM = (0...maxDegree).map { sin(Double($0) * lonRad) }

        var bxGc = 0.0
        var byGc = 0.0
        var bzGc = 0.0
        let ratio = referenceRadiusKm / r
        var rPow = ratio * ratio

        for n in 1...maxDegree {
            rPow *= ratio
            var sumX = 0.0
            var sumY = 0.0
            var sumZ = 0.0
            for m in 0...n {
                let idx = n * (n + 1) / 2 + m
                let gnm = G[idx] + dt * DG[idx]
                let hnm = H[idx] + dt * DH[idx]
                let ghCos = gnm * cosM[m] + hnm * sinM[m]
                let ghSin = gnm * sinM[m] - hnm * cosM[m]
                sumX -= ghCos * dp[n][m]
                sumY += Double(m) * ghSin * p[n][m]
                sumZ -= Double(n + 1) * ghCos * p[n][m]
            }
            bxGc += rPow * sumX
            byGc += rPow * sumY
            bzGc += rPow * sumZ
        }

        if abs(cosPhi) > 1e-10 {
            byGc /= cosPhi
        }

        let psi = phiGc - latRad
        let bx = bxGc * cos(psi) - bzGc * sin(psi)
        let by = byGc
        return atan2(by, bx) * sunDeg
    }

    private static func decimalYear(epochMillis: Int64) -> Double {
        let dt = SunCalendar.localDateTime(epochMillis: epochMillis, zoneId: "UTC")
        let daysInYear = CalendarDate.isLeapYear(dt.date.year) ? 366.0 : 365.0
        let dayFraction = Double(dt.date.dayOfYear - 1)
            + (Double(dt.hour) + (Double(dt.minute) + Double(dt.second) / 60.0) / 60.0) / 24.0
        return Double(dt.date.year) + dayFraction / daysInYear
    }

    private static let G: [Double] = [
        0.0, -29351.8, -1410.8, -2556.6, 2951.1, 1649.3,
        1361.0, -2404.1, 1243.8, 453.6, 895.0, 799.5,
        55.7, -281.1, 12.1, -233.2, 368.9, 187.2,
        -138.7, -142.0, 20.9, 64.4, 63.8, 76.9,
        -115.7, -40.9, 14.9, -60.7, 79.5, -77.0,
        -8.8, 59.3, 15.8, 2.5, -11.1, 14.2,
        23.2, 10.8, -17.5, 2.0, -21.7, 16.9,
        15.0, -16.8, 0.9, 4.6, 7.8, 3.0,
        -0.2, -2.5, -13.1, 2.4, 8.6, -8.7,
        -12.9, -1.3, -6.4, 0.2, 2.0, -1.0,
        -0.6, -0.9, 1.5, 0.9, -2.7, -3.9,
        2.9, -1.5, -2.5, 2.4, -0.6, -0.1,
        -0.6, -0.1, 1.1, -1.0, -0.2, 2.6,
        -2.0, -0.2, 0.3, 1.2, -1.3, 0.6,
        0.6, 0.5, -0.1, -0.4, -0.2, -1.3,
        -0.7,
    ]

    private static let H: [Double] = [
        0.0, 0.0, 4545.4, 0.0, -3133.6, -815.1,
        0.0, -56.6, 237.5, -549.5, 0.0, 278.6,
        -133.9, 212.0, -375.6, 0.0, 45.4, 220.2,
        -122.9, 43.0, 106.1, 0.0, -18.4, 16.8,
        48.8, -59.8, 10.9, 72.7, 0.0, -48.9,
        -14.4, -1.0, 23.4, -7.4, -25.1, -2.3,
        0.0, 7.1, -12.6, 11.4, -9.7, 12.7,
        0.7, -5.2, 3.9, 0.0, -24.8, 12.2,
        8.3, -3.3, -5.2, 7.2, -0.6, 0.8,
        10.0, 0.0, 3.3, 0.0, 2.4, 5.3,
        -9.1, 0.4, -4.2, -3.8, 0.9, -9.1,
        0.0, 0.0, 2.9, -0.6, 0.2, 0.5,
        -0.3, -1.2, -1.7, -2.9, -1.8, -2.3,
        0.0, -1.3, 0.7, 1.0, -1.4, -0.0,
        0.6, -0.1, 0.8, 0.1, -1.0, 0.1,
        0.2,
    ]

    private static let DG: [Double] = [
        0.0, 12.0, 9.7, -11.6, -5.2, -8.0,
        -1.3, -4.2, 0.4, -15.6, -1.6, -2.4,
        -6.0, 5.6, -7.0, 0.6, 1.4, 0.0,
        0.6, 2.2, 0.9, -0.2, -0.4, 0.9,
        1.2, -0.9, 0.3, 0.9, -0.0, -0.1,
        -0.1, 0.5, -0.1, -0.8, -0.8, 0.8,
        -0.1, 0.2, 0.0, 0.5, -0.1, 0.3,
        0.2, -0.0, 0.2, -0.0, -0.1, 0.1,
        0.3, -0.3, 0.0, 0.3, -0.1, 0.1,
        -0.1, 0.1, 0.0, 0.1, 0.1, -0.0,
        -0.3, 0.0, -0.1, -0.1, -0.0, -0.0,
        0.0, -0.0, 0.0, 0.0, 0.0, -0.1,
        0.0, -0.0, -0.1, -0.1, -0.1, -0.1,
        0.0, 0.0, -0.0, -0.0, -0.0, -0.0,
        0.1, -0.0, 0.0, 0.0, -0.1, -0.0,
        -0.1,
    ]

    private static let DH: [Double] = [
        0.0, 0.0, -21.5, 0.0, -27.7, -12.1,
        0.0, 4.0, -0.3, -4.1, 0.0, -1.1,
        4.1, 1.6, -4.4, 0.0, -0.5, 2.2,
        0.4, 1.7, 1.9, 0.0, 0.3, -1.6,
        -0.4, 0.9, 0.7, 0.9, 0.0, 0.6,
        0.5, -0.8, 0.0, -1.0, 0.6, -0.2,
        0.0, -0.2, 0.5, -0.4, 0.4, -0.5,
        -0.6, 0.3, 0.2, 0.0, -0.3, 0.3,
        -0.3, 0.3, 0.2, -0.1, -0.2, 0.4,
        0.1, 0.0, 0.0, -0.0, -0.2, 0.1,
        -0.1, 0.1, 0.0, -0.1, 0.2, -0.0,
        0.0, -0.0, 0.1, -0.0, 0.1, -0.0,
        -0.0, 0.1, -0.0, 0.0, 0.0, 0.0,
        0.0, -0.0, 0.0, -0.1, 0.1, -0.0,
        -0.0, -0.0, 0.0, -0.0, -0.0, 0.0,
        -0.1,
    ]
}
