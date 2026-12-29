import Foundation

/// One analysis result. `hz` is nil when there is no confident pitch.
public struct PitchReading: Equatable, Sendable {
    public let hz: Double?
    public let clarity: Float
    public let levelDb: Float
    public let noisy: Bool

    public init(hz: Double?, clarity: Float, levelDb: Float, noisy: Bool = false) {
        self.hz = hz
        self.clarity = clarity
        self.levelDb = levelDb
        self.noisy = noisy
    }
}

/// Streams microphone samples into pitch readings.
public final class PitchTracker {
    public let sampleRate: Int
    public let windowSize: Int
    public let minHz: Double
    public let maxHz: Double
    public let options: TrackerOptions
    public let hopSize: Int

    public var targetsHz: [Double]?

    private let mpm: Mpm
    private let net: StringNet?
    private var sureHops = 0
    private var doubtHops = 0
    private var agreeHops = 0
    private var ring: [Float]
    private var frame: [Float]
    private var writePos = 0
    private var hopFill = 0
    private var hopEnergy = 0.0
    private var previousMeanSquare = 0.0
    private var skipHops = 0
    private var hopsSinceOnset = Int.max / 2
    private var pluckedSinceNote = false
    private var unclearHops = 0

    private let holdHops: Int
    private var hopsWithoutPitch = 0

    private var recent: [Double]
    private var sorted: [Double]
    private var recentCount = 0
    private var recentPos = 0
    private var pending: [Double]
    private var pendingCount = 0
    private var smoothedCents = Double.nan

    private let steadyHops: Int
    private let roomHops: Int
    private var roomMeanSquare = 0.0
    private let roomRunHops: Int
    private var roomRun = 0
    private var roomLevelMean = 0.0
    private var roomLevelDev = 0.0

    public init(
        sampleRate: Int,
        windowSize: Int = 4096,
        minHz: Double = 27.0,
        maxHz: Double = 1600.0,
        options: TrackerOptions = .default
    ) {
        self.sampleRate = sampleRate
        self.windowSize = windowSize
        self.minHz = minHz
        self.maxHz = maxHz
        self.options = options
        let hop = windowSize / 4
        self.hopSize = hop
        self.mpm = Mpm(sampleRate: sampleRate, windowSize: windowSize, minHz: minHz, maxHz: maxHz, options: options)
        self.net = options.stringLead ? StringNet(sampleRate: sampleRate) : nil
        self.ring = [Float](repeating: 0, count: windowSize)
        self.frame = [Float](repeating: 0, count: windowSize)
        self.holdHops = Int((Self.holdSeconds * Double(sampleRate) / Double(hop)).rounded())
        self.recent = [Double](repeating: 0, count: Self.medianSize)
        self.sorted = [Double](repeating: 0, count: Self.medianSize)
        let pendingCap = max(Self.jumpConfirmHops, options.startConfirmHops, options.offTargetConfirmHops, Self.harmonicStartHops)
        self.pending = [Double](repeating: 0, count: pendingCap)
        self.steadyHops = Int((Self.steadySeconds * Double(sampleRate) / Double(hop)).rounded())
        self.roomHops = Int((Self.roomAfterPluckSeconds * Double(sampleRate) / Double(hop)).rounded())
        self.roomRunHops = Int((TrackerOptions.roomRunSeconds * Double(sampleRate) / Double(hop)).rounded())
    }

    public func process(_ samples: [Float], count: Int? = nil) -> PitchReading? {
        let n = count ?? samples.count
        var reading: PitchReading? = nil
        for i in 0..<n {
            let s = samples[i]
            ring[writePos] = s
            writePos = (writePos + 1 == windowSize) ? 0 : writePos + 1
            net?.add(s)
            hopEnergy += Double(s * s)
            hopFill += 1
            if hopFill == hopSize {
                reading = analyzeHop()
                hopFill = 0
                hopEnergy = 0.0
            }
        }
        return reading
    }

    public func reset() {
        for i in 0..<ring.count { ring[i] = 0 }
        writePos = 0
        hopFill = 0
        hopEnergy = 0.0
        previousMeanSquare = 0.0
        skipHops = 0
        hopsSinceOnset = Int.max / 2
        unclearHops = 0
        mpm.resetNoise()
        net?.reset()
        sureHops = 0
        doubtHops = 0
        agreeHops = 0
        roomMeanSquare = 0.0
        roomRun = 0
        hopsWithoutPitch = 0
        clearNote()
    }

    private func analyzeHop() -> PitchReading {
        let meanSquare = hopEnergy / Double(hopSize)
        let levelDb = 10.0 * log10(max(meanSquare, Self.minMeanSquare))
        let gated = levelDb < Self.gateDb
        if !gated && previousMeanSquare > Self.minMeanSquare && meanSquare > Self.onsetRatio * previousMeanSquare {
            skipHops = Self.onsetSkipHops
            hopsSinceOnset = 0
            pluckedSinceNote = true
        } else {
            hopsSinceOnset += 1
        }
        previousMeanSquare = meanSquare

        var clarity = 0.0
        var unclear = false
        var skipped = false
        if gated {
            roomRun = 0
            withoutPitch()
        } else if skipHops > 0 {
            roomRun = 0
            skipHops -= 1
            skipped = true
        } else {
            let tail = windowSize - writePos
            for i in 0..<tail { frame[i] = ring[writePos + i] }
            for i in 0..<writePos { frame[tail + i] = ring[i] }
            var estimate = mpm.detect(frame, targetsHz: targetsHz)
            if options.stringLead { estimate = led(estimate) }
            clarity = estimate?.clarity ?? 0.0
            let periodic = estimate != nil && estimate!.clarity >= Self.minClarity
            let hum = periodic && hopsSinceOnset > steadyHops && isMains(estimate!.hz)
            if periodic && !hum {
                roomRun = 0
                hopsWithoutPitch = 0
                accept(1200.0 * log2(estimate!.hz / Self.a4Hz), fromHarmonics: estimate!.fromHarmonics)
            } else if hum {
                if !smoothedCents.isNaN && isMains(Self.a4Hz * pow(2.0, smoothedCents / 1200.0)) {
                    clearNote()
                }
                roomRun = 0
                mpm.learnNoise(frame)
                withoutPitch()
            } else {
                unclear = true
                if options.learnRoom { trackRoomLevel(levelDb) }
                if options.learnRoom && smoothedCents.isNaN && hopsSinceOnset > roomHops && quietAsRoom(meanSquare) && steadyRoom() {
                    mpm.learnNoise(frame)
                    roomMeanSquare = (roomMeanSquare == 0.0)
                        ? meanSquare
                        : roomMeanSquare + Self.roomLevelAlpha * (meanSquare - roomMeanSquare)
                }
                withoutPitch()
            }
        }
        if !skipped {
            unclearHops = (unclear && levelDb > Self.noisyDb && smoothedCents.isNaN) ? unclearHops + 1 : 0
        }
        let hz: Double? = smoothedCents.isNaN ? nil : Self.a4Hz * pow(2.0, smoothedCents / 1200.0)
        return PitchReading(hz: hz, clarity: Float(clarity), levelDb: Float(levelDb), noisy: unclearHops > steadyHops)
    }

    private func led(_ estimate: PitchEstimate?) -> PitchEstimate? {
        guard let net else { return estimate }
        let p = Double(net.stringProbability)
        let heardHz = Self.a4Hz * pow(2.0, (net.midi - 69.0) / 12.0)
        let held = !smoothedCents.isNaN
        let heldHz = held ? Self.a4Hz * pow(2.0, smoothedCents / 1200.0) : 0.0
        let isString = p >= options.leadKeep
        sureHops = p >= options.leadStart ? sureHops + 1 : 0
        doubtHops = isString ? 0 : doubtHops + 1
        let agrees = p >= options.leadAgree && estimate != nil && estimate!.clarity >= Self.minClarity &&
            abs(1200.0 * log2(estimate!.hz / heardHz)) <= Self.leadCents
        agreeHops = agrees ? agreeHops + 1 : 0
        let starts = sureHops >= Self.leadStartHops || agreeHops >= Self.leadStartHops
        let other = held && abs(1200.0 * log2(heardHz / heldHz)) > Self.leadCents
        if held && doubtHops >= Self.leadReleaseHops { clearNote() }
        let hz: Double
        let span: Double
        if starts && (!held || other) {
            hz = heardHz
            span = Self.leadCents
        } else if held && isString {
            hz = heldHz
            span = Self.leadHeldCents
        } else {
            return nil
        }
        if let estimate, estimate.clarity >= Self.minClarity, abs(1200.0 * log2(estimate.hz / hz)) <= span {
            return estimate
        }
        if let found = mpm.harmonicsNear(hz, minSalience: Self.leadSalience, cents: span) {
            return found
        }
        if held && !other && span < Self.leadCents {
            return mpm.harmonicsNear(heardHz, minSalience: Self.leadSalience, cents: Self.leadCents)
        }
        return nil
    }

    private func trackRoomLevel(_ levelDb: Double) {
        if roomRun == 0 {
            roomRun = 1
            roomLevelMean = levelDb
            roomLevelDev = 0.0
        } else {
            roomRun += 1
            roomLevelMean += Self.roomSteadyAlpha * (levelDb - roomLevelMean)
            roomLevelDev += Self.roomSteadyAlpha * (abs(levelDb - roomLevelMean) - roomLevelDev)
        }
    }

    private func steadyRoom() -> Bool {
        options.roomSteadyDb <= 0.0 || (roomRun >= roomRunHops && roomLevelDev < options.roomSteadyDb)
    }

    private func quietAsRoom(_ meanSquare: Double) -> Bool {
        options.roomGuardDb <= 0.0 || roomMeanSquare == 0.0 || roomRun >= Self.roomChangeRuns * roomRunHops ||
            10.0 * log10(meanSquare / roomMeanSquare) <= options.roomGuardDb
    }

    private func isMains(_ hz: Double) -> Bool {
        Self.mains.contains { base in
            Self.mainsMultiples.contains { k in abs(hz / (base * k) - 1.0) < Self.mainsTolerance }
        }
    }

    private func isSubharmonicSlip(_ cents: Double, _ held: Double) -> Bool {
        let ratio = pow(2.0, abs(held - cents) / 1200.0)
        let k = ratio.rounded()
        return (2.0...Self.maxSlipRatio).contains(k) && abs(1200.0 * log2(ratio / k)) < Self.slipCents
    }

    private func withoutPitch() {
        if smoothedCents.isNaN { pendingCount = 0 }
        hopsWithoutPitch += 1
        if hopsWithoutPitch > holdHops { clearNote() }
    }

    private func accept(_ cents: Double, fromHarmonics: Bool = false) {
        let harmonicHops = fromHarmonics ? Self.harmonicStartHops : 1
        if smoothedCents.isNaN {
            if pendingCount > 0 && abs(cents - pending[pendingCount - 1]) > TrackerOptions.startCents {
                pendingCount = 0
            }
            pending[pendingCount] = cents
            pendingCount += 1
            if pendingCount >= max(harmonicHops, needed(cents, base: options.startConfirmHops)) {
                startNote()
            }
            return
        }
        if abs(cents - smoothedCents) <= Self.jumpCents {
            pendingCount = 0
            push(cents)
            smoothedCents += Self.emaAlpha * (median() - smoothedCents)
            return
        }
        if !pluckedSinceNote && isSubharmonicSlip(cents, smoothedCents) {
            withoutPitch()
            return
        }
        if pendingCount > 0 && abs(cents - pending[pendingCount - 1]) > Self.jumpCents {
            pendingCount = 0
        }
        pending[pendingCount] = cents
        pendingCount += 1
        if pendingCount >= max(harmonicHops, needed(cents, base: Self.jumpConfirmHops)) {
            startNote()
        }
    }

    private func needed(_ cents: Double, base: Int) -> Int {
        guard options.offTargetConfirmHops > 0, let targets = targetsHz, !targets.isEmpty else {
            return base
        }
        let near = targets.contains { abs(cents - 1200.0 * log2($0 / Self.a4Hz)) <= Self.offTargetCents }
        return near ? base : max(base, options.offTargetConfirmHops)
    }

    private func startNote() {
        pluckedSinceNote = false
        recentCount = 0
        recentPos = 0
        for i in 0..<pendingCount { push(pending[i]) }
        pendingCount = 0
        smoothedCents = median()
    }

    private func clearNote() {
        recentCount = 0
        recentPos = 0
        pendingCount = 0
        smoothedCents = .nan
    }

    private func push(_ cents: Double) {
        recent[recentPos] = cents
        recentPos = (recentPos + 1) % Self.medianSize
        if recentCount < Self.medianSize { recentCount += 1 }
    }

    private func median() -> Double {
        for i in 0..<recentCount { sorted[i] = recent[i] }
        sorted[0..<recentCount].sort()
        let mid = recentCount / 2
        if recentCount % 2 == 1 { return sorted[mid] }
        return 0.5 * (sorted[mid - 1] + sorted[mid])
    }

    public static let gateDb = -65.0
    public static let minClarity = 0.85
    public static let onsetRatio = 2.5
    public static let onsetSkipHops = 2
    public static let medianSize = 5
    public static let emaAlpha = 0.3
    public static let jumpCents = 60.0
    public static let jumpConfirmHops = 2
    public static let holdSeconds = 1.0
    public static let steadySeconds = 1.0
    private static let mains = [50.0, 60.0]
    private static let mainsMultiples = [0.5, 1.0, 2.0, 3.0, 4.0]
    private static let mainsTolerance = 0.012
    public static let noisyDb = -40.0
    private static let slipCents = 25.0
    private static let maxSlipRatio = 8.0
    public static let roomAfterPluckSeconds = 1.5
    private static let roomLevelAlpha = 0.05
    private static let roomChangeRuns = 3
    private static let roomSteadyAlpha = 0.1
    private static let offTargetCents = 150.0
    public static let harmonicStartHops = 4
    public static let leadStartHops = 3
    public static let leadReleaseHops = 6
    public static let leadCents = 100.0
    public static let leadHeldCents = 40.0
    public static let leadSalience = 2.0
    private static let a4Hz = 440.0
    private static let minMeanSquare = 1e-12
}
