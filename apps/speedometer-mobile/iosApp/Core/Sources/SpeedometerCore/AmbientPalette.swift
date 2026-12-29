import Foundation

public enum AmbientPalette {
    public static let teal: UInt32 = 0xFF3C_C8B4
    public static let amber: UInt32 = 0xFFFF_B547
    public static let red: UInt32 = 0xFFFF_5A4E
    public static let muted: UInt32 = 0xFF8A_938F

    public static let warnFrom = 0.85
    public static let redAt = 1.1
    public static let scaleWarnFrom = 0.6

    public static func color(speedMps: Double?, limitMps: Double?, scale: GaugeScale) -> UInt32 {
        guard let speedMps else { return muted }
        if let limitMps, limitMps > 0 {
            return forLimit(speedMps: speedMps, limitMps: limitMps)
        }
        return forScale(speedMps: speedMps, scale: scale)
    }

    public static func forLimit(speedMps: Double, limitMps: Double) -> UInt32 {
        let r = speedMps / limitMps
        if r <= warnFrom {
            return teal
        } else if r <= 1.0 {
            return lerp(from: teal, to: amber, fraction: (r - warnFrom) / (1.0 - warnFrom))
        } else if r < redAt {
            return lerp(from: amber, to: red, fraction: (r - 1.0) / (redAt - 1.0))
        } else {
            return red
        }
    }

    public static func forScale(speedMps: Double, scale: GaugeScale) -> UInt32 {
        let f = scale.fraction(speedMps)
        if f <= scaleWarnFrom {
            return teal
        }
        return lerp(from: teal, to: amber, fraction: (f - scaleWarnFrom) / (1.0 - scaleWarnFrom))
    }

    public static func lerp(from: UInt32, to: UInt32, fraction: Double) -> UInt32 {
        let f = min(max(fraction, 0.0), 1.0)
        var out: UInt32 = 0
        for shift in [UInt32(24), 16, 8, 0] {
            let a = Double((from >> shift) & 0xFF)
            let b = Double((to >> shift) & 0xFF)
            let c = UInt32(Units.roundHalfUp(a + (b - a) * f) & 0xFF)
            out |= c << shift
        }
        return out
    }
}
