import Foundation

/// A single-frame pitch estimate. `clarity` is the NSDF peak height, 1 for a perfectly periodic frame.
public struct PitchEstimate: Equatable, Sendable {
    public let hz: Double
    public let clarity: Double
    public let fromHarmonics: Bool

    public init(hz: Double, clarity: Double, fromHarmonics: Bool = false) {
        self.hz = hz
        self.clarity = clarity
        self.fromHarmonics = fromHarmonics
    }
}

/// McLeod Pitch Method (MPM) on raw frames with optional learned background subtraction and harmonic fallback.
public final class Mpm {
    public let sampleRate: Int
    public let windowSize: Int
    public let minHz: Double
    public let maxHz: Double
    private let keyThreshold: Double
    private let options: TrackerOptions

    private let minLag: Int
    private let maxLag: Int
    private let refineLag: Int

    private let autocorrelation: Autocorrelation
    private var signal: [Double]
    private var acf: [Double]
    private var nsdf: [Double]
    private var peaks: [Int]
    private var noisePower: [Double]
    private var noiseLearned = false
    private let harmonics: StringHarmonics?
    private var oneTarget: [Double] = [0.0]

    public init(
        sampleRate: Int,
        windowSize: Int,
        minHz: Double = 27.0,
        maxHz: Double = 1600.0,
        keyThreshold: Double = 0.9,
        options: TrackerOptions = .default
    ) {
        self.sampleRate = sampleRate
        self.windowSize = windowSize
        self.minHz = minHz
        self.maxHz = maxHz
        self.keyThreshold = keyThreshold
        self.options = options
        self.minLag = max(2, Int(floor(Double(sampleRate) / maxHz)))
        self.maxLag = min(windowSize - 2, Int(ceil(Double(sampleRate) / minHz)))
        self.refineLag = windowSize * 2 / 3
        precondition(minLag < maxLag, "Window too short for \(minHz)..\(maxHz) Hz")

        let ac = Autocorrelation(length: windowSize)
        self.autocorrelation = ac
        self.signal = [Double](repeating: 0, count: windowSize)
        self.acf = [Double](repeating: 0, count: windowSize)
        self.nsdf = [Double](repeating: 0, count: max(maxLag, refineLag) + 2)
        self.peaks = [Int](repeating: 0, count: maxLag / 2 + 1)
        self.noisePower = [Double](repeating: 0, count: ac.bins)
        self.harmonics = options.stringLead ? StringHarmonics(sampleRate: sampleRate, windowSize: windowSize) : nil
    }

    public func learnNoise(_ frame: [Float], alpha: Double = noiseAlphaDefault) {
        removeMean(frame)
        autocorrelation.learn(signal, noisePower: &noisePower, alpha: noiseLearned ? alpha : 1.0)
        noiseLearned = true
    }

    public func resetNoise() {
        for i in 0..<noisePower.count { noisePower[i] = 0.0 }
        noiseLearned = false
    }

    private func removeMean(_ frame: [Float]) {
        var mean = 0.0
        for i in 0..<windowSize { mean += Double(frame[i]) }
        mean /= Double(windowSize)
        for i in 0..<windowSize { signal[i] = Double(frame[i]) - mean }
    }

    public func detect(_ frame: [Float], targetsHz: [Double]? = nil) -> PitchEstimate? {
        removeMean(frame)
        var energy = 0.0
        for i in 0..<windowSize { energy += signal[i] * signal[i] }
        if energy <= 0.0 { return nil }
        let rawLeft = autocorrelation.compute(
            signal,
            out: &acf,
            noisePower: noiseLearned ? noisePower : nil,
            oversubtract: options.oversubtract
        )
        let energyLeft = min(max(rawLeft, 0.0), 1.0)
        if acf[0] <= 0.0 || energyLeft < options.minEnergyLeft { return nil }

        var m = 2.0 * energy
        for tau in 0..<nsdf.count {
            if tau > 0 {
                let a = signal[tau - 1]
                let b = signal[windowSize - tau]
                m -= a * a + b * b
            }
            nsdf[tau] = m > 0.0 ? 2.0 * acf[tau] / (m * energyLeft) : 0.0
        }

        let count = findKeyMaxima()
        if count == 0 { return nil }
        var highest = 0.0
        for i in 0..<count { highest = max(highest, nsdf[peaks[i]]) }
        var chosen = 0
        while nsdf[peaks[chosen]] < keyThreshold * highest { chosen += 1 }

        var lag = refinedLag(peaks[chosen])
        var clarity = refinedValue(peaks[chosen])

        while true {
            let target = 2.0 * lag
            var better = -1
            if chosen + 1 < count {
                for i in (chosen + 1)..<count {
                    let candidate = refinedLag(peaks[i])
                    if abs(candidate - target) > Self.octaveTolerance * target { continue }
                    let value = refinedValue(peaks[i])
                    if value - clarity > Self.octaveMinGain && 1.0 - value < 0.5 * (1.0 - clarity) {
                        better = i
                    }
                    break
                }
            }
            if better < 0 { break }
            chosen = better
            lag = refinedLag(peaks[chosen])
            clarity = refinedValue(peaks[chosen])
        }

        if options.preferTargets, let targetsHz, !targetsHz.isEmpty, !nearTarget(Double(sampleRate) / lag, targetsHz) {
            var best = -1
            for i in 0..<count {
                let f = Double(sampleRate) / refinedLag(peaks[i])
                if !nearTarget(f, targetsHz) { continue }
                if harmonicallyRelated(f, Double(sampleRate) / lag) { continue }
                if best < 0 || nsdf[peaks[i]] > nsdf[peaks[best]] { best = i }
            }
            if best >= 0 && refinedValue(peaks[best]) >= max(Self.priorMinClarity, Self.priorMinShare * clarity) {
                chosen = best
                lag = refinedLag(peaks[chosen])
                clarity = refinedValue(peaks[chosen])
            }
        }
        return PitchEstimate(hz: Double(sampleRate) / refine(lag), clarity: min(clarity, 1.0))
    }

    public func harmonicsNear(_ hz: Double, minSalience: Double, cents: Double) -> PitchEstimate? {
        guard let harmonics else { return nil }
        oneTarget[0] = hz
        guard let found = harmonics.find(signal: signal, targetsHz: oneTarget, minSalience: minSalience, searchCents: cents) else {
            return nil
        }
        return PitchEstimate(hz: found.hz, clarity: Self.harmonicsClarity, fromHarmonics: true)
    }

    private func harmonicallyRelated(_ a: Double, _ b: Double) -> Bool {
        let ratio = a > b ? a / b : b / a
        let k = Int((ratio).rounded())
        return k >= 2 && abs(ratio / Double(k) - 1.0) < Self.harmonicTolerance
    }

    private func nearTarget(_ hz: Double, _ targetsHz: [Double]) -> Bool {
        targetsHz.contains { abs(1200.0 * log2(hz / $0)) <= Self.priorCents }
    }

    private func refine(_ lag: Double) -> Double {
        let multiple = Int(Double(refineLag) / lag)
        if multiple < 2 { return lag }
        var tau = Int((Double(multiple) * lag).rounded())
        while tau + 2 < nsdf.count && nsdf[tau + 1] > nsdf[tau] { tau += 1 }
        while tau > 1 && nsdf[tau - 1] > nsdf[tau] { tau -= 1 }
        if nsdf[tau] <= 0.0 || tau + 1 >= nsdf.count { return lag }
        let refined = refinedLag(tau) / Double(multiple)
        return abs(refined - lag) < Self.refineTolerance * lag ? refined : lag
    }

    private func findKeyMaxima() -> Int {
        var tau = 1
        while tau <= maxLag && nsdf[tau] > 0.0 { tau += 1 }
        var count = 0
        var best = -1
        while tau <= maxLag {
            if nsdf[tau] > 0.0 {
                if tau >= minLag && (best < 0 || nsdf[tau] > nsdf[best]) { best = tau }
            } else if best >= 0 {
                count = addPeak(best, count)
                best = -1
            }
            tau += 1
        }
        if best >= 0 { count = addPeak(best, count) }
        return count
    }

    private func addPeak(_ tau: Int, _ count: Int) -> Int {
        if tau == minLag || tau == maxLag || nsdf[tau] < nsdf[tau - 1] || nsdf[tau] < nsdf[tau + 1] {
            return count
        }
        peaks[count] = tau
        return count + 1
    }

    private func refinedLag(_ tau: Int) -> Double {
        let a = nsdf[tau - 1]
        let b = nsdf[tau]
        let c = nsdf[tau + 1]
        let denominator = a - 2.0 * b + c
        return denominator == 0.0 ? Double(tau) : Double(tau) + 0.5 * (a - c) / denominator
    }

    private func refinedValue(_ tau: Int) -> Double {
        let a = nsdf[tau - 1]
        let b = nsdf[tau]
        let c = nsdf[tau + 1]
        let denominator = a - 2.0 * b + c
        return denominator == 0.0 ? b : b - (a - c) * (a - c) / (8.0 * denominator)
    }

    public static let noiseAlphaDefault = 0.08
    private static let octaveTolerance = 0.03
    private static let octaveMinGain = 0.02
    private static let refineTolerance = 0.01
    private static let priorCents = 150.0
    private static let priorMinShare = 0.5
    private static let priorMinClarity = 0.85
    private static let harmonicTolerance = 0.015
    private static let harmonicsClarity = 0.9
}
