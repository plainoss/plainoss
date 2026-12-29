import Foundation

/// Reference tones as mono float samples in -1..1.
public enum ToneSynth {
    private static let sineAmplitude = 0.5
    private static let pluckPeak = 0.6
    private static let sineFadeSeconds = 0.015
    private static let pluckFadeSeconds = 0.03
    private static let pluckT60Seconds = 4.0

    /// A sine at `hz` with amplitude 0.5 and 15 ms fades at both ends.
    public static func sine(hz: Double, sampleRate: Int, seconds: Double) -> [Float] {
        let n = Int((seconds * Double(sampleRate)).rounded())
        let fade = sineFadeSeconds * Double(sampleRate)
        let step = 2.0 * .pi * hz / Double(sampleRate)
        var out = [Float](repeating: 0, count: n)
        for i in 0..<n {
            let envelope = min(1.0, Double(min(i, n - 1 - i)) / fade)
            out[i] = Float(sineAmplitude * envelope * sin(step * Double(i)))
        }
        return out
    }

    /// A plucked string at `hz` (Karplus–Strong with allpass fractional delay), normalized to 0.6 peak.
    public static func pluck(hz: Double, sampleRate: Int, seconds: Double, seed: Int32 = 1) -> [Float] {
        let period = Double(sampleRate) / hz
        let delay = Int(floor(period - 0.5 - 0.1))
        precondition(delay >= 2, "\(hz) Hz is too high for \(sampleRate) Hz")
        let fraction = period - 0.5 - Double(delay)
        let omega = 2.0 * .pi * hz / Double(sampleRate)
        let c = sin(omega * (1.0 - fraction) / 2.0) / sin(omega * (1.0 + fraction) / 2.0)
        let loopGain = pow(10.0, -3.0 / (pluckT60Seconds * hz))

        let random = SeededRandom(seed: seed)
        var line = (0..<delay).map { _ in random.nextSigned() }
        let mean = line.reduce(0.0, +) / Double(delay)
        for i in 0..<delay { line[i] -= mean }

        let count = Int((seconds * Double(sampleRate)).rounded())
        var out = [Float](repeating: 0, count: count)
        var pos = 0
        var previous = 0.0
        var allpassIn = 0.0
        var allpassOut = 0.0
        var peak = 0.0
        for i in 0..<count {
            let s = line[pos]
            let averaged = 0.5 * (s + previous)
            previous = s
            allpassOut = c * averaged + allpassIn - c * allpassOut
            allpassIn = averaged
            line[pos] = loopGain * allpassOut
            pos = (pos + 1 == delay) ? 0 : pos + 1
            out[i] = Float(s)
            peak = max(peak, abs(s))
        }
        let fade = Double(Int(pluckFadeSeconds * Double(sampleRate)))
        let scale = peak > 0.0 ? pluckPeak / peak : 0.0
        for i in 0..<count {
            let envelope = min(1.0, Double(count - 1 - i) / fade)
            out[i] = Float(Double(out[i]) * scale * envelope)
        }
        return out
    }
}

/// Deterministic xorshift32 generator matching Kotlin's `SeededRandom` bit-for-bit.
public final class SeededRandom {
    private var state: UInt32

    public init(seed: Int32) {
        self.state = seed == 0 ? 0x9E3779B9 : UInt32(bitPattern: seed)
    }

    public func nextInt() -> Int32 {
        var x = state
        x ^= x << 13
        x ^= x >> 17
        x ^= x << 5
        state = x
        return Int32(bitPattern: x)
    }

    /// Uniform in [-1, 1).
    public func nextSigned() -> Double {
        Double(nextInt()) / 2147483648.0
    }

    /// Standard normal sample (Box–Muller).
    public func nextGaussian() -> Double {
        let u1 = (Double(UInt32(bitPattern: nextInt())) + 1.0) / 4294967297.0
        let u2 = Double(UInt32(bitPattern: nextInt())) / 4294967296.0
        return sqrt(-2.0 * log(u1)) * sin(2.0 * .pi * u2)
    }
}
