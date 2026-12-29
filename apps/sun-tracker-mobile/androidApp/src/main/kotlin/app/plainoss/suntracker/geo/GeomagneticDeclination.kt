package app.plainoss.suntracker.geo

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.Instant

/**
 * Pure-Kotlin magnetic declination using the World Magnetic Model 2025 (WMM2025, 2025.0–2030.0).
 * Used on platforms without a built-in geomagnetic field API when sensor fusion falls back to
 * magnetic north. Declination is east-positive in degrees (−180..180).
 */
object GeomagneticDeclination {
    private const val MAX_DEGREE = 12
    private const val EPOCH = 2025.0
    private const val MIN_YEAR = 2025.0
    private const val MAX_YEAR = 2030.0
    private const val WGS84_A_KM = 6378.137
    private const val WGS84_F = 1.0 / 298.257223563
    private const val WGS84_E2 = WGS84_F * (2.0 - WGS84_F)
    private const val REFERENCE_RADIUS_KM = 6371.2
    private const val RAD = PI / 180.0
    private const val DEG = 180.0 / PI

    /** Magnetic declination (east positive, degrees) at [latitude], [longitude] for [epochMillis]. */
    fun declinationDegrees(
        latitude: Double,
        longitude: Double,
        epochMillis: Long,
        altitudeKm: Double = 0.0,
    ): Double = declinationDegrees(
        latitude = latitude,
        longitude = longitude,
        decimalYear = decimalYear(epochMillis).coerceIn(MIN_YEAR, MAX_YEAR),
        altitudeKm = altitudeKm,
    )

    /** Magnetic declination (east positive, degrees) at [latitude], [longitude] for [decimalYear]. */
    fun declinationDegrees(
        latitude: Double,
        longitude: Double,
        decimalYear: Double,
        altitudeKm: Double = 0.0,
    ): Double {
        val dt = decimalYear - EPOCH
        val latRad = latitude.coerceIn(-89.999999, 89.999999) * RAD
        val lonRad = longitude * RAD
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)

        val rc = WGS84_A_KM / sqrt(1.0 - WGS84_E2 * sinLat * sinLat)
        val xp = (rc + altitudeKm) * cosLat
        val zp = (rc * (1.0 - WGS84_E2) + altitudeKm) * sinLat
        val r = hypot(xp, zp)
        val sinPhi = zp / r
        val cosPhi = xp / r
        val phiGc = atan2(zp, xp)

        // Schmidt quasi-normalized associated Legendre functions P(n, m) and dP/d(phiGc).
        val p = Array(MAX_DEGREE + 1) { DoubleArray(MAX_DEGREE + 1) }
        val dp = Array(MAX_DEGREE + 1) { DoubleArray(MAX_DEGREE + 1) }
        p[0][0] = 1.0
        for (n in 1..MAX_DEGREE) {
            for (m in 0..n) {
                when {
                    n == m -> {
                        if (n == 1) {
                            p[n][n] = cosPhi * p[n - 1][n - 1]
                            dp[n][n] = cosPhi * dp[n - 1][n - 1] - sinPhi * p[n - 1][n - 1]
                        } else {
                            val k = sqrt((2 * n - 1) / (2.0 * n))
                            p[n][n] = k * cosPhi * p[n - 1][n - 1]
                            dp[n][n] = k * (cosPhi * dp[n - 1][n - 1] - sinPhi * p[n - 1][n - 1])
                        }
                    }
                    n == 1 && m == 0 -> {
                        p[1][0] = sinPhi * p[0][0]
                        dp[1][0] = sinPhi * dp[0][0] + cosPhi * p[0][0]
                    }
                    else -> {
                        val denom = (n * n - m * m).toDouble()
                        val k1 = (2 * n - 1) / sqrt(denom)
                        val k2 = if (n - 2 >= m) sqrt(((n - 1) * (n - 1) - m * m) / denom) else 0.0
                        val p2 = if (n - 2 >= m) p[n - 2][m] else 0.0
                        val dp2 = if (n - 2 >= m) dp[n - 2][m] else 0.0
                        p[n][m] = k1 * sinPhi * p[n - 1][m] - k2 * p2
                        dp[n][m] = k1 * (sinPhi * dp[n - 1][m] + cosPhi * p[n - 1][m]) - k2 * dp2
                    }
                }
            }
        }

        val cosM = DoubleArray(MAX_DEGREE + 1) { cos(it * lonRad) }
        val sinM = DoubleArray(MAX_DEGREE + 1) { sin(it * lonRad) }

        var bxGc = 0.0
        var byGc = 0.0
        var bzGc = 0.0
        val ratio = REFERENCE_RADIUS_KM / r
        var rPow = ratio * ratio
        for (n in 1..MAX_DEGREE) {
            rPow *= ratio
            var sumX = 0.0
            var sumY = 0.0
            var sumZ = 0.0
            for (m in 0..n) {
                val idx = n * (n + 1) / 2 + m
                val gnm = G[idx] + dt * DG[idx]
                val hnm = H[idx] + dt * DH[idx]
                val ghCos = gnm * cosM[m] + hnm * sinM[m]
                val ghSin = gnm * sinM[m] - hnm * cosM[m]
                sumX -= ghCos * dp[n][m]
                sumY += m * ghSin * p[n][m]
                sumZ -= (n + 1) * ghCos * p[n][m]
            }
            bxGc += rPow * sumX
            byGc += rPow * sumY
            bzGc += rPow * sumZ
        }

        if (kotlin.math.abs(cosPhi) > 1e-10) {
            byGc /= cosPhi
        }

        val psi = phiGc - latRad
        val bx = bxGc * cos(psi) - bzGc * sin(psi)
        val by = byGc
        return atan2(by, bx) * DEG
    }

    private fun decimalYear(epochMillis: Long): Double {
        val dt = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC)
        val leap = dt.year % 4 == 0 && (dt.year % 100 != 0 || dt.year % 400 == 0)
        val daysInYear = if (leap) 366.0 else 365.0
        val dayFraction = (dt.dayOfYear - 1) + (dt.hour + (dt.minute + dt.second / 60.0) / 60.0) / 24.0
        return dt.year + dayFraction / daysInYear
    }

    // WMM-2025 main-field Gauss coefficients (nT) and secular variation (nT/yr), indexed by n*(n+1)/2 + m.
    private val G = doubleArrayOf(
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
    )

    private val H = doubleArrayOf(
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
    )

    private val DG = doubleArrayOf(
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
    )

    private val DH = doubleArrayOf(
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
    )
}
