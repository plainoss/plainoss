import Foundation

/// Loads canonical binary weights for `StringNet` (19,715 little-endian float32 values = 78,860 bytes).
public enum StringNetWeights {
    public static let sizes = [1320, 24, 2880, 24, 1728, 1728, 72, 72, 72, 1, 2232, 24, 3136, 32, 3072, 3072, 96, 96, 32, 1, 1]

    public static let tensors: [[Float]] = {
        let url = Bundle.module.url(forResource: "stringnet-weights", withExtension: "bin")
            ?? Bundle.module.url(forResource: "stringnet-weights", withExtension: "bin", subdirectory: "Resources")
        guard let url, let data = try? Data(contentsOf: url) else {
            fatalError("Missing stringnet-weights.bin in TunerCore resources")
        }
        let total = sizes.reduce(0, +)
        precondition(data.count == total * 4, "Expected \(total * 4) bytes in stringnet-weights.bin, got \(data.count)")
        var all = [Float](repeating: 0, count: total)
        data.withUnsafeBytes { raw in
            let ptr = raw.baseAddress!.assumingMemoryBound(to: UInt8.self)
            for i in 0..<total {
                let b0 = UInt32(ptr[i * 4])
                let b1 = UInt32(ptr[i * 4 + 1]) << 8
                let b2 = UInt32(ptr[i * 4 + 2]) << 16
                let b3 = UInt32(ptr[i * 4 + 3]) << 24
                all[i] = Float(bitPattern: b0 | b1 | b2 | b3)
            }
        }
        var out: [[Float]] = []
        out.reserveCapacity(sizes.count)
        var at = 0
        for count in sizes {
            out.append(Array(all[at..<(at + count)]))
            at += count
        }
        return out
    }()
}

/// Small learned listener saying whether a plucked guitar or bass string is sounding and near which pitch.
/// Nothing is allocated per step; not thread-safe.
public final class StringNet {
    public let sampleRate: Int
    public let firstMidi: Int
    public let fineBins: Int
    public let pitchBins: Int
    public let windowSize: Int
    public let hopSize: Int

    public private(set) var stringProbability: Float = 0
    public private(set) var midi: Double = 0
    public private(set) var steps: Int = 0
    public private(set) var features: [Float]
    public private(set) var salience: [Float]
    public private(set) var stringLogit: Float = 0

    private let w: [[Float]]
    private let fft: Fft
    private var re: [Double]
    private var im: [Double]
    private let hann: [Double]
    private let powerScale: Double
    private var ring: [Float]
    private var writePos = 0
    private var hopFill = 0

    private var bandStart: [Int]
    private var bandFirstBin: [Int]
    private let bandWeight: [Double]

    private let channels: Int
    private let inputs: Int
    private let kernel: Int
    private let hidden: Int
    private let coarse: Int
    private let head: Int
    private let pad: Int

    private var stacked: [Float]
    private var a1: [Float]
    private var a2: [Float]
    private let conv1: [Float]
    private let conv2: [Float]
    private var state: [Float]
    private var gateIn: [Float]
    private var gateState: [Float]
    private var semitones: [Float]
    private var pooled: [Float]
    private var levelRefs: [Double]
    private var levelInputs: [Float]
    private var dense: [Float]
    private var memory: [Float]
    private var memoryIn: [Float]
    private var memoryState: [Float]
    private var soft: [Float]
    private var one: [Float] = [0]

    public init(sampleRate: Int, weights: [[Float]] = StringNetWeights.tensors) {
        self.sampleRate = sampleRate
        self.w = weights
        let firstMidi = Int(w[20][0])
        self.firstMidi = firstMidi
        self.fineBins = (114 - firstMidi) * Self.fine
        self.pitchBins = (89 - firstMidi) * Self.fine
        let winSize = Int((Self.windowSeconds * Double(sampleRate)).rounded())
        self.windowSize = winSize
        self.hopSize = Int((Self.hopSeconds * Double(sampleRate)).rounded())

        let fftSize = Autocorrelation.nextPowerOfTwo(winSize)
        self.fft = Fft(size: fftSize)
        self.re = [Double](repeating: 0, count: fftSize)
        self.im = [Double](repeating: 0, count: fftSize)
        let hann = (0..<winSize).map { 0.5 - 0.5 * cos(2.0 * .pi * Double($0) / Double(winSize)) }
        self.hann = hann
        let hannSum = hann.reduce(0.0, +)
        self.powerScale = 4.0 / (hannSum * hannSum)
        self.ring = [Float](repeating: 0, count: winSize)

        self.bandStart = [Int](repeating: 0, count: fineBins + 1)
        self.bandFirstBin = [Int](repeating: 0, count: fineBins)

        let channels = w[1].count
        let inputs = Self.harmonics.count + 1 + Self.levelAlphas.count
        let kernel = w[0].count / (channels * inputs)
        let hidden = w[8].count / 3
        let coarse = w[11].count
        let head = w[13].count
        let pad = kernel / 2

        self.channels = channels
        self.inputs = inputs
        self.kernel = kernel
        self.hidden = hidden
        self.coarse = coarse
        self.head = head
        self.pad = pad

        self.features = [Float](repeating: 0, count: fineBins)
        self.salience = [Float](repeating: 0, count: pitchBins)
        self.stacked = [Float](repeating: 0, count: (pitchBins + 2 * pad) * inputs)
        self.a1 = [Float](repeating: 0, count: (pitchBins + 2 * pad) * channels)
        self.a2 = [Float](repeating: 0, count: pitchBins * channels)
        self.conv1 = Self.tapsFirst(w[0], cout: channels, cin: inputs)
        self.conv2 = Self.tapsFirst(w[2], cout: channels, cin: channels)
        self.state = [Float](repeating: 0, count: pitchBins * hidden)
        self.gateIn = [Float](repeating: 0, count: 3 * hidden)
        self.gateState = [Float](repeating: 0, count: 3 * hidden)
        self.semitones = [Float](repeating: 0, count: fineBins / Self.fine)
        self.pooled = [Float](repeating: 0, count: 3 * hidden + coarse + Self.levelAlphas.count)
        self.levelRefs = [Double](repeating: 0, count: Self.levelAlphas.count)
        self.levelInputs = [Float](repeating: 0, count: Self.levelAlphas.count)
        self.dense = [Float](repeating: 0, count: head)
        self.memory = [Float](repeating: 0, count: head)
        self.memoryIn = [Float](repeating: 0, count: 3 * head)
        self.memoryState = [Float](repeating: 0, count: 3 * head)
        self.soft = [Float](repeating: 0, count: pitchBins)

        let binHz = Double(sampleRate) / Double(fftSize)
        var weightsList: [Double] = []
        let bandHz: (Int) -> Double = { band in
            440.0 * pow(2.0, (Double(firstMidi) + Double(band) / Double(Self.fine) - 69.0) / 12.0)
        }
        for b in 0..<fineBins {
            let centre = bandHz(b)
            let below = max(centre - bandHz(b - 1), binHz)
            let above = max(bandHz(b + 1) - centre, binHz)
            bandStart[b] = weightsList.count
            var first = -1
            var sum = 0.0
            for k in 0...(fftSize / 2) {
                let f = Double(k) * binHz
                let t = f <= centre ? 1.0 - (centre - f) / below : 1.0 - (f - centre) / above
                if t <= 0.0 { continue }
                if first < 0 { first = k }
                weightsList.append(t)
                sum += t
            }
            bandFirstBin[b] = first
            for i in bandStart[b]..<weightsList.count {
                weightsList[i] /= sum
            }
        }
        bandStart[fineBins] = weightsList.count
        self.bandWeight = weightsList

        precondition(
            w.count == 21 && w[4].count == 3 * hidden * channels && w[12].count == head * (3 * hidden + coarse + Self.levelAlphas.count),
            "Weights do not match the network layout"
        )
        for p in 0..<pitchBins {
            stacked[(p + pad) * inputs + Self.harmonics.count] = -1.0 + 2.0 * Float(p) / Float(pitchBins - 1)
        }
    }

    @discardableResult
    public func add(_ sample: Float) -> Bool {
        ring[writePos] = sample
        writePos = (writePos + 1 == windowSize) ? 0 : writePos + 1
        hopFill += 1
        if hopFill < hopSize { return false }
        hopFill = 0
        computeFeatures()
        forward()
        steps += 1
        return true
    }

    public func reset() {
        for i in 0..<ring.count { ring[i] = 0 }
        writePos = 0
        hopFill = 0
        for i in 0..<state.count { state[i] = 0 }
        for i in 0..<memory.count { memory[i] = 0 }
        stringProbability = 0
        stringLogit = 0
        midi = 0
        steps = 0
    }

    private func computeFeatures() {
        var j = writePos
        for i in 0..<windowSize {
            re[i] = Double(ring[j]) * hann[i]
            j += 1
            if j == windowSize { j = 0 }
        }
        for i in windowSize..<fft.size { re[i] = 0.0 }
        for i in 0..<fft.size { im[i] = 0.0 }
        fft.transform(&re, &im)
        for k in 0...(fft.size / 2) {
            re[k] = (re[k] * re[k] + im[k] * im[k]) * powerScale
        }
        var mean = 0.0
        for b in 0..<fineBins {
            var s = 0.0
            var k = bandFirstBin[b]
            for i in bandStart[b]..<bandStart[b + 1] {
                s += bandWeight[i] * re[k]
                k += 1
            }
            let v = log(s + Self.floorVal)
            features[b] = Float(v)
            mean += v
        }
        let level = mean / Double(fineBins)
        let m = Float(level)
        for b in 0..<fineBins { features[b] -= m }
        for i in 0..<Self.levelAlphas.count {
            if steps == 0 { levelRefs[i] = level }
            let diff = min(max(level - levelRefs[i], -Self.levelClip), Self.levelClip)
            levelInputs[i] = Float(diff / Self.levelScale)
            levelRefs[i] += Self.levelAlphas[i] * (level - levelRefs[i])
        }
    }

    private func forward() {
        for p in 0..<pitchBins {
            let base = (p + pad) * inputs
            for h in 0..<Self.harmonics.count {
                let b = p + Self.shifts[h]
                stacked[base + h] = (0..<fineBins).contains(b) ? features[b] : 0
            }
            for i in 0..<Self.levelAlphas.count {
                stacked[base + Self.harmonics.count + 1 + i] = levelInputs[i]
            }
        }
        conv(stacked, cin: inputs, weight: conv1, bias: w[1], y: &a1, yAt: pad * channels)
        conv(a1, cin: channels, weight: conv2, bias: w[3], y: &a2, yAt: 0)
        for p in 0..<pitchBins {
            gru(
                a2, xAt: p * channels, n: channels,
                h: &state, at: p * hidden, size: hidden,
                wih: w[4], whh: w[5], bih: w[6], bhh: w[7],
                gi: &gateIn, gh: &gateState
            )
        }
        var best = 0
        var top = -Float.greatestFiniteMagnitude
        for p in 0..<pitchBins {
            var s = w[9][0]
            for t in 0..<3 {
                let q = p + t - 1
                if q < 0 || q >= pitchBins { continue }
                let base = q * hidden
                for g in 0..<hidden {
                    s += w[8][g * 3 + t] * state[base + g]
                }
            }
            salience[p] = s
            if s > top {
                top = s
                best = p
            }
        }
        midi = Double(firstMidi) + Double(best) / Double(Self.fine)
        var total: Float = 0
        for p in 0..<pitchBins {
            let e = exp(salience[p] - top)
            soft[p] = e
            total += e
        }
        for g in 0..<hidden {
            var at: Float = 0
            var maxV = -Float.greatestFiniteMagnitude
            var mean: Float = 0
            for p in 0..<pitchBins {
                let v = state[p * hidden + g]
                at += v * soft[p]
                if v > maxV { maxV = v }
                mean += v
            }
            pooled[g] = at / total
            pooled[hidden + g] = maxV
            pooled[2 * hidden + g] = mean / Float(pitchBins)
        }
        for s in 0..<semitones.count {
            var v: Float = 0
            for i in 0..<Self.fine { v += features[s * Self.fine + i] }
            semitones[s] = v / Float(Self.fine)
        }
        for o in 0..<coarse {
            var s = w[11][o]
            let base = o * semitones.count
            for i in 0..<semitones.count { s += w[10][base + i] * semitones[i] }
            pooled[3 * hidden + o] = s < 0 ? 0 : s
        }
        for i in 0..<Self.levelAlphas.count {
            pooled[3 * hidden + coarse + i] = levelInputs[i]
        }
        linear(pooled, weight: w[12], bias: w[13], y: &dense, relu: true)
        gru(
            dense, xAt: 0, n: head,
            h: &memory, at: 0, size: head,
            wih: w[14], whh: w[15], bih: w[16], bhh: w[17],
            gi: &memoryIn, gh: &memoryState
        )
        linear(memory, weight: w[18], bias: w[19], y: &one, relu: false)
        stringLogit = one[0]
        stringProbability = 1.0 / (1.0 + exp(-stringLogit))
    }

    private static func tapsFirst(_ weight: [Float], cout: Int, cin: Int) -> [Float] {
        let taps = weight.count / (cout * cin)
        return (0..<weight.count).map { i in
            let o = i / (taps * cin)
            let t = (i % (taps * cin)) / cin
            let c = i % cin
            return weight[(o * cin + c) * taps + t]
        }
    }

    private func conv(_ x: [Float], cin: Int, weight: [Float], bias: [Float], y: inout [Float], yAt: Int) {
        let cout = bias.count
        let span = kernel * cin
        x.withUnsafeBufferPointer { xPtr in
            weight.withUnsafeBufferPointer { wPtr in
                y.withUnsafeMutableBufferPointer { yPtr in
                    let xp = xPtr.baseAddress!
                    let wp = wPtr.baseAddress!
                    let yp = yPtr.baseAddress!
                    for p in 0..<pitchBins {
                        let xBase = p * cin
                        let yBase = yAt + p * cout
                        for o in 0..<cout {
                            let v = bias[o] + Self.dot(wp, o * span, xp, xBase, span)
                            yp[yBase + o] = v < 0 ? 0 : v
                        }
                    }
                }
            }
        }
    }

    private static func dot(
        _ a: UnsafePointer<Float>, _ ao: Int,
        _ b: UnsafePointer<Float>, _ bo: Int,
        _ n: Int
    ) -> Float {
        var s0: Float = 0, s1: Float = 0, s2: Float = 0, s3: Float = 0
        var i = 0
        let end = n - 3
        while i < end {
            s0 += a[ao + i] * b[bo + i]
            s1 += a[ao + i + 1] * b[bo + i + 1]
            s2 += a[ao + i + 2] * b[bo + i + 2]
            s3 += a[ao + i + 3] * b[bo + i + 3]
            i += 4
        }
        while i < n {
            s0 += a[ao + i] * b[bo + i]
            i += 1
        }
        return (s0 + s1) + (s2 + s3)
    }

    private func gru(
        _ x: [Float], xAt: Int, n: Int,
        h: inout [Float], at: Int, size: Int,
        wih: [Float], whh: [Float], bih: [Float], bhh: [Float],
        gi: inout [Float], gh: inout [Float]
    ) {
        x.withUnsafeBufferPointer { xPtr in
            wih.withUnsafeBufferPointer { wihPtr in
                whh.withUnsafeBufferPointer { whhPtr in
                    h.withUnsafeMutableBufferPointer { hPtr in
                        let xp = xPtr.baseAddress!
                        let wip = wihPtr.baseAddress!
                        let whp = whhPtr.baseAddress!
                        let hp = hPtr.baseAddress!
                        for o in 0..<(3 * size) {
                            gi[o] = bih[o] + Self.dot(wip, o * n, xp, xAt, n)
                            gh[o] = bhh[o] + Self.dot(whp, o * size, hp, at, size)
                        }
                        for i in 0..<size {
                            let r = Self.sigmoid(gi[i] + gh[i])
                            let z = Self.sigmoid(gi[size + i] + gh[size + i])
                            let c = 2.0 * Self.sigmoid(2.0 * (gi[2 * size + i] + r * gh[2 * size + i])) - 1.0
                            hp[at + i] = (1.0 - z) * c + z * hp[at + i]
                        }
                    }
                }
            }
        }
    }

    private func linear(_ x: [Float], weight: [Float], bias: [Float], y: inout [Float], relu: Bool) {
        let n = x.count
        x.withUnsafeBufferPointer { xPtr in
            weight.withUnsafeBufferPointer { wPtr in
                let xp = xPtr.baseAddress!
                let wp = wPtr.baseAddress!
                for o in 0..<y.count {
                    let s = bias[o] + Self.dot(wp, o * n, xp, 0, n)
                    y[o] = (relu && s < 0) ? 0 : s
                }
            }
        }
    }

    private static func sigmoid(_ x: Float) -> Float {
        if x <= -sigmoidRange { return 0 }
        if x >= sigmoidRange { return 1 }
        let at = (x + sigmoidRange) * sigmoidSteps
        let i = Int(at)
        let lo = sigmoidTable[i]
        return lo + (at - Float(i)) * (sigmoidTable[i + 1] - lo)
    }

    public static let windowSeconds = 4096.0 / 48000.0
    public static let hopSeconds = 1024.0 / 48000.0
    private static let floorVal = 1e-9
    public static let fine = 3
    private static let harmonics: [Double] = [0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0]
    private static let levelAlphas: [Double] = [1.0 / 141.0, 1.0 / 24.0]
    private static let levelClip = 30.0
    private static let levelScale = 10.0
    private static let sigmoidRange: Float = 16
    private static let sigmoidSteps: Float = 128
    private static let sigmoidTable: [Float] = {
        let count = Int(2 * sigmoidRange * sigmoidSteps) + 2
        return (0..<count).map { i in
            Float(1.0 / (1.0 + exp(Double(sigmoidRange) - Double(i) / Double(sigmoidSteps))))
        }
    }()
    private static let shifts: [Int] = harmonics.map { Int((Double(12 * fine) * log2($0)).rounded()) }
}
