import Foundation

/// In-place iterative radix-2 complex FFT of a fixed power-of-two `size`.
/// Twiddle factors and bit-reversal permutation are precomputed, so `transform` does not allocate.
public final class Fft {
    public let size: Int
    private let cosTable: [Double]
    private let sinTable: [Double]
    private let reversed: [Int]

    public init(size: Int) {
        precondition(size >= 2 && (size & (size - 1)) == 0, "FFT size must be a power of two ≥ 2")
        self.size = size
        self.cosTable = (0..<(size / 2)).map { cos(2.0 * .pi * Double($0) / Double(size)) }
        self.sinTable = (0..<(size / 2)).map { sin(2.0 * .pi * Double($0) / Double(size)) }
        let bits = size.trailingZeroBitCount
        var rev = [Int](repeating: 0, count: size)
        for i in 0..<size {
            var v = i
            var r = 0
            for _ in 0..<bits {
                r = (r << 1) | (v & 1)
                v >>= 1
            }
            rev[i] = r
        }
        self.reversed = rev
    }

    /// Transforms `(re, im)` in place. Forward uses e^(-iωt); `inverse` uses e^(+iωt).
    public func transform(_ re: inout [Double], _ im: inout [Double], inverse: Bool = false) {
        let n = size
        let sign = inverse ? 1.0 : -1.0
        re.withUnsafeMutableBufferPointer { rBuf in
            im.withUnsafeMutableBufferPointer { iBuf in
                let rPtr = rBuf.baseAddress!
                let iPtr = iBuf.baseAddress!
                for i in 0..<n {
                    let j = reversed[i]
                    if j > i {
                        let tr = rPtr[i]; rPtr[i] = rPtr[j]; rPtr[j] = tr
                        let ti = iPtr[i]; iPtr[i] = iPtr[j]; iPtr[j] = ti
                    }
                }
                var len = 2
                while len <= n {
                    let half = len / 2
                    let step = n / len
                    var start = 0
                    while start < n {
                        for k in 0..<half {
                            let twiddle = k * step
                            let wr = cosTable[twiddle]
                            let wi = sign * sinTable[twiddle]
                            let a = start + k
                            let b = a + half
                            let xr = rPtr[b] * wr - iPtr[b] * wi
                            let xi = rPtr[b] * wi + iPtr[b] * wr
                            rPtr[b] = rPtr[a] - xr
                            iPtr[b] = iPtr[a] - xi
                            rPtr[a] += xr
                            iPtr[a] += xi
                        }
                        start += len
                    }
                    len *= 2
                }
            }
        }
    }
}

/// Linear (non-circular) autocorrelation of real signals of `length` samples.
public final class Autocorrelation {
    public let length: Int
    private let fft: Fft
    private var re: [Double]
    private var im: [Double]

    public var bins: Int { fft.size }

    public init(length: Int) {
        self.length = length
        let fftSize = Self.nextPowerOfTwo(2 * length)
        self.fft = Fft(size: fftSize)
        self.re = [Double](repeating: 0.0, count: fftSize)
        self.im = [Double](repeating: 0.0, count: fftSize)
    }

    public func compute(_ x: [Double], out: inout [Double], noisePower: [Double]? = nil, oversubtract: Double = 1.0) -> Double {
        spectrum(x)
        var before = 0.0
        var after = 0.0
        let n = fft.size
        for i in 0..<n { before += re[i] }
        if let noisePower {
            for i in 0..<n {
                re[i] = max(re[i] - oversubtract * noisePower[i], Self.noiseFloor * re[i])
            }
        }
        for i in 0..<n { after += re[i] }
        fft.transform(&re, &im, inverse: true)
        let scale = 1.0 / Double(n)
        for tau in 0..<length { out[tau] = re[tau] * scale }
        return before > 0.0 ? after / before : 0.0
    }

    public func learn(_ x: [Double], noisePower: inout [Double], alpha: Double) {
        spectrum(x)
        for i in 0..<fft.size {
            noisePower[i] += alpha * (re[i] - noisePower[i])
        }
    }

    private func spectrum(_ x: [Double]) {
        for i in 0..<length { re[i] = x[i] }
        for i in length..<fft.size { re[i] = 0.0 }
        for i in 0..<fft.size { im[i] = 0.0 }
        fft.transform(&re, &im)
        for i in 0..<fft.size {
            re[i] = re[i] * re[i] + im[i] * im[i]
            im[i] = 0.0
        }
    }

    private static let noiseFloor = 0.02

    static func nextPowerOfTwo(_ n: Int) -> Int {
        var p = 1
        while p < n { p <<= 1 }
        return p
    }
}
