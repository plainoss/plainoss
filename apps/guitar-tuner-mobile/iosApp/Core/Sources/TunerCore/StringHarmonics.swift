import Foundation

/// A pitch found from the harmonics of a string near an expected pitch, with its `salience` score.
public struct StringPitch: Equatable, Sendable {
    public let hz: Double
    public let salience: Double
}

/// Looks for the harmonics of a string near given pitches in one frame (subharmonic summation).
public final class StringHarmonics {
    public let sampleRate: Int
    public let windowSize: Int

    private var partialHz: [Double]
    private var partialWeight: [Double]
    private let fft: Fft
    private let half: Int
    private let binHz: Double
    private var re: [Double]
    private var im: [Double]
    private var magnitude: [Double]
    private var white: [Double]
    private var prefix: [Double]
    private var floorBuf: [Double]
    private let hann: [Double]
    private let whitenBins: Int

    public init(sampleRate: Int, windowSize: Int) {
        self.sampleRate = sampleRate
        self.windowSize = windowSize
        self.partialHz = [Double](repeating: 0, count: Self.measurePartials)
        self.partialWeight = [Double](repeating: 0, count: Self.measurePartials)
        let fftSize = Autocorrelation.nextPowerOfTwo(4 * windowSize)
        self.fft = Fft(size: fftSize)
        self.half = fftSize / 2
        self.binHz = Double(sampleRate) / Double(fftSize)
        self.re = [Double](repeating: 0, count: fftSize)
        self.im = [Double](repeating: 0, count: fftSize)
        self.magnitude = [Double](repeating: 0, count: half)
        self.white = [Double](repeating: 0, count: half)
        self.prefix = [Double](repeating: 0, count: half + 1)
        self.floorBuf = [Double](repeating: 0, count: half)
        self.hann = (0..<windowSize).map { 0.5 - 0.5 * cos(2.0 * .pi * Double($0) / Double(windowSize)) }
        self.whitenBins = max(1, Int(Self.whitenHz / binHz))
    }

    public func find(
        signal: [Double],
        targetsHz: [Double],
        minSalience: Double,
        searchCents: Double = searchCentsDefault
    ) -> StringPitch? {
        spectrum(signal)
        var bestHz = 0.0
        var bestScore = 0.0
        for target in targetsHz {
            var cents = -searchCents
            while cents <= searchCents {
                let f0 = target * pow(2.0, cents / 1200.0)
                let s = score(f0)
                if s > bestScore {
                    bestScore = s
                    bestHz = f0
                }
                cents += Self.stepCents
            }
        }
        if bestScore < minSalience || !oddPartialsPresent(bestHz) { return nil }
        return StringPitch(hz: measure(bestHz), salience: bestScore)
    }

    private func spectrum(_ signal: [Double]) {
        for i in 0..<windowSize { re[i] = signal[i] * hann[i] }
        for i in windowSize..<fft.size { re[i] = 0.0 }
        for i in 0..<fft.size { im[i] = 0.0 }
        fft.transform(&re, &im)
        for i in 0..<half {
            magnitude[i] = sqrt(sqrt(re[i] * re[i] + im[i] * im[i]))
            white[i] = magnitude[i]
        }
        for pass in 0..<Self.floorPasses {
            prefix[0] = 0.0
            for i in 0..<half { prefix[i + 1] = prefix[i] + white[i] }
            for i in 0..<half {
                let lo = max(0, i - whitenBins)
                let hi = min(half, i + whitenBins + 1)
                floorBuf[i] = (prefix[hi] - prefix[lo]) / Double(hi - lo)
            }
            if pass < Self.floorPasses - 1 {
                for i in 0..<half { white[i] = min(magnitude[i], Self.clip * floorBuf[i]) }
            }
        }
        for i in 0..<half {
            white[i] = floorBuf[i] > 0.0 ? magnitude[i] / floorBuf[i] : 0.0
        }
    }

    private func score(_ f0: Double) -> Double {
        var s = 0.0
        for k in 1...Self.partials {
            s += partialScore(f0, k: k) * Self.weights[k]
        }
        return s
    }

    private func partialScore(_ f0: Double, k: Int) -> Double {
        let peak = white[peakBin(f0, k: k)]
        return peak > 1.0 ? log(peak) : 0.0
    }

    private func peakBin(_ f0: Double, k: Int) -> Int {
        let f = Double(k) * f0
        let lo = Int((f * (1.0 - Self.lowTolerance)) / binHz - 2.0)
        let hi = Int((f * (1.0 + Self.highTolerance * Double(k * k) / Double(Self.partials * Self.partials) + Self.lowTolerance)) / binHz + 2.0)
        if lo < 1 || hi >= half - 1 || f > Self.maxPartialHz { return 0 }
        var best = lo
        if lo + 1 <= hi {
            for i in (lo + 1)...hi where white[i] > white[best] {
                best = i
            }
        }
        return best
    }

    private func oddPartialsPresent(_ f0: Double) -> Bool {
        var odd = 0.0
        var even = 0.0
        for k in 1...Self.partials {
            let s = partialScore(f0, k: k)
            if k % 2 == 1 { odd += s } else { even += s }
        }
        return odd >= Self.minOddShare * even
    }

    private func measure(_ f0: Double) -> Double {
        var n = 0
        var total = 0.0
        for k in 1...Self.measurePartials {
            var bin = peakBin(f0, k: k)
            if bin == 0 || white[bin] < Self.measureMinPeak { continue }
            while bin + 2 < half && magnitude[bin + 1] > magnitude[bin] { bin += 1 }
            while bin > 1 && magnitude[bin - 1] > magnitude[bin] { bin -= 1 }
            let a = log(max(magnitude[bin - 1], Self.tiny))
            let b = log(max(magnitude[bin], Self.tiny))
            let c = log(max(magnitude[bin + 1], Self.tiny))
            let d = a - 2.0 * b + c
            let offset = d < 0.0 ? min(max(0.5 * (a - c) / d, -0.5), 0.5) : 0.0
            partialHz[n] = (Double(bin) + offset) * binHz / Double(k)
            partialWeight[n] = log(white[bin])
            total += partialWeight[n]
            n += 1
        }
        if n == 0 { return f0 }
        var median = partialHz[0]
        var bestGap = Double.greatestFiniteMagnitude
        for i in 0..<n {
            var below = 0.0
            for j in 0..<n where partialHz[j] < partialHz[i] { below += partialWeight[j] }
            let gap = abs(below + 0.5 * partialWeight[i] - 0.5 * total)
            if gap < bestGap {
                bestGap = gap
                median = partialHz[i]
            }
        }
        let span = median * (pow(2.0, Self.measureCents / 1200.0) - 1.0)
        var sum = 0.0
        var weight = 0.0
        for i in 0..<n where abs(partialHz[i] - median) <= span {
            sum += partialWeight[i] * partialHz[i]
            weight += partialWeight[i]
        }
        return weight > 0.0 ? sum / weight : median
    }

    public static let searchCentsDefault = 150.0
    private static let stepCents = 3.0
    private static let partials = 8
    private static let partialDecay = 0.5
    private static let whitenHz = 200.0
    private static let floorPasses = 3
    private static let clip = 1.5
    private static let maxPartialHz = 5000.0
    private static let lowTolerance = 0.004
    private static let highTolerance = 0.02
    private static let minOddShare = 0.35
    private static let measureMinPeak = 2.0
    private static let measurePartials = 6
    private static let measureCents = 12.0
    private static let tiny = 1e-30
    private static let weights: [Double] = (0...partials).map { $0 == 0 ? 0.0 : pow(Double($0), -partialDecay) }
}
