import Foundation
import XCTest
@testable import TunerCore

final class GoldenVectorsTests: XCTestCase {
    private func specDirectory(filePath: StaticString = #filePath) throws -> URL {
        var url = URL(fileURLWithPath: "\(filePath)").deletingLastPathComponent()
        while url.path != "/" {
            let candidate = url.appendingPathComponent("specs/guitar-tuner")
            if FileManager.default.fileExists(atPath: candidate.appendingPathComponent("SPEC.md").path) {
                return candidate
            }
            url.deleteLastPathComponent()
        }
        throw XCTSkip("Could not locate specs/guitar-tuner from \(filePath)")
    }

    private func loadJSON<T: Decodable>(_ name: String, as type: T.Type) throws -> T {
        let url = try specDirectory().appendingPathComponent("vectors/\(name)")
        let data = try Data(contentsOf: url)
        return try JSONDecoder().decode(T.self, from: data)
    }

    // MARK: - StringNet & Weights

    func testStringNetMatchesGoldenVectorsAndCanonicalWeightsFile() throws {
        let canonicalURL = try specDirectory().appendingPathComponent("assets/stringnet-weights.bin")
        let canonicalBytes = try Data(contentsOf: canonicalURL)
        XCTAssertEqual(canonicalBytes.count, 78_860)

        let bundledURL = try XCTUnwrap(Bundle.module.url(forResource: "stringnet-weights", withExtension: "bin"))
        let bundledBytes = try Data(contentsOf: bundledURL)
        XCTAssertEqual(canonicalBytes, bundledBytes, "Bundled stringnet-weights.bin must match specs/guitar-tuner/assets")

        let vec = try loadJSON("stringnet.json", as: StringNetVectors.self)
        XCTAssertEqual(StringNetWeights.sizes, vec.tensorSizes)

        let signal = TestSignals.goldenPluck(rate: vec.sampleRate, seconds: 1.6)
        XCTAssertEqual(signal.count, vec.goldenPluckCount)
        for i in 0..<16 {
            XCTAssertEqual(signal[i], vec.goldenPluckHead16[i], accuracy: 1e-6)
            XCTAssertEqual(signal[signal.count - 16 + i], vec.goldenPluckTail16[i], accuracy: 1e-6)
        }

        let net = StringNet(sampleRate: vec.sampleRate)
        let width = 1 + net.pitchBins
        var maxFeatErr: Float = 0
        var maxOutErr: Float = 0
        for s in signal {
            guard net.add(s) else { continue }
            let step = net.steps - 1
            if let at = vec.featureSteps.firstIndex(of: step) {
                for b in 0..<net.fineBins {
                    maxFeatErr = max(maxFeatErr, abs(net.features[b] - vec.goldenFeatures[at * net.fineBins + b]))
                }
            }
            maxOutErr = max(maxOutErr, abs(net.stringLogit - vec.goldenOutputs[step * width]))
            for p in 0..<net.pitchBins {
                maxOutErr = max(maxOutErr, abs(net.salience[p] - vec.goldenOutputs[step * width + 1 + p]))
            }
            let expectedStep = vec.kotlinSteps[step]
            XCTAssertEqual(net.midi, expectedStep.midi, accuracy: 1e-6)
            XCTAssertEqual(net.stringLogit, expectedStep.logit, accuracy: 1e-4)
            XCTAssertEqual(net.stringProbability, expectedStep.prob, accuracy: 1e-4)
        }
        XCTAssertEqual(net.steps, vec.steps)
        XCTAssertLessThan(maxFeatErr, 1e-4, "feature error \(maxFeatErr)")
        XCTAssertLessThan(maxOutErr, 1e-4, "output error \(maxOutErr)")

        for item in vec.multiRatePlucks {
            let pluck = ToneSynth.pluck(hz: Pitches.hz(item.midi), sampleRate: item.rate, seconds: 1.0, seed: Int32(item.midi))
            let rateNet = StringNet(sampleRate: item.rate)
            var bestProb: Float = 0
            var bestMidi = 0.0
            for sample in pluck {
                if rateNet.add(sample), rateNet.stringProbability > bestProb {
                    bestProb = rateNet.stringProbability
                    bestMidi = rateNet.midi
                }
            }
            XCTAssertEqual(bestProb, item.bestProb, accuracy: 1e-3, "midi \(item.midi) @ \(item.rate)")
            XCTAssertEqual(bestMidi, item.bestMidi, accuracy: 1e-2, "midi \(item.midi) @ \(item.rate)")
        }
    }

    // MARK: - DSP & ToneSynth

    func testDspMatchesGoldenVectors() throws {
        let vec = try loadJSON("dsp.json", as: DspVectors.self)

        // FFT 64
        var re = vec.fft64.inRe
        var im = vec.fft64.inIm
        let fft = Fft(size: 64)
        fft.transform(&re, &im, inverse: false)
        for i in 0..<64 {
            XCTAssertEqual(re[i], vec.fft64.fwdRe[i], accuracy: 1e-9)
            XCTAssertEqual(im[i], vec.fft64.fwdIm[i], accuracy: 1e-9)
        }
        fft.transform(&re, &im, inverse: true)
        for i in 0..<64 {
            XCTAssertEqual(re[i], vec.fft64.invRe[i], accuracy: 1e-9)
            XCTAssertEqual(im[i], vec.fft64.invIm[i], accuracy: 1e-9)
        }

        // MPM cases
        let mpmInputs: [String: [Float]] = [
            "sine_E2_48k": TestSignals.sine(hz: Pitches.hz(40.05), sampleRate: 48000, seconds: 0.2),
            "sine_B0_48k": TestSignals.sine(hz: Pitches.hz(22.8), sampleRate: 48000, seconds: 0.4),
            "weak_fund_E2_44k": TestSignals.harmonics(hz: Pitches.hz(40), sampleRate: 44100, seconds: 0.2, amplitudes: [0.08, 1.0, 0.7, 0.4]),
            "missing_fund_E2_48k": TestSignals.harmonics(hz: Pitches.hz(40), sampleRate: 48000, seconds: 0.2, amplitudes: [0.0, 1.0, 0.8, 0.6]),
        ]
        for row in vec.mpm {
            let sig = try XCTUnwrap(mpmInputs[row.name])
            let window = Array(sig.prefix(row.windowSize))
            let mpm = Mpm(sampleRate: row.rate, windowSize: row.windowSize)
            let est = try XCTUnwrap(mpm.detect(window), row.name)
            XCTAssertEqual(est.hz, row.hz, accuracy: 1e-4, row.name)
            XCTAssertEqual(Double(est.clarity), Double(row.clarity), accuracy: 1e-5, row.name)
        }

        // ToneSynth
        let sine440 = ToneSynth.sine(hz: 440.0, sampleRate: 48000, seconds: 0.1)
        XCTAssertEqual(sine440.count, vec.toneSine440.size)
        for i in 0..<16 {
            XCTAssertEqual(sine440[i], vec.toneSine440.head16[i], accuracy: 1e-6)
        }
        if let mid16 = vec.toneSine440.mid16 {
            let mid = sine440.count / 2
            for i in 0..<16 {
                XCTAssertEqual(sine440[mid + i], mid16[i], accuracy: 1e-6)
            }
        }
        if let tail16 = vec.toneSine440.tail16 {
            for i in 0..<16 {
                XCTAssertEqual(sine440[sine440.count - 16 + i], tail16[i], accuracy: 1e-6)
            }
        }

        let pluckE2 = ToneSynth.pluck(hz: Pitches.hz(40), sampleRate: 48000, seconds: 0.5, seed: 3)
        XCTAssertEqual(pluckE2.count, vec.tonePluckE2Seed3.size)
        for i in 0..<16 {
            XCTAssertEqual(pluckE2[i], vec.tonePluckE2Seed3.head16[i], accuracy: 1e-6)
            XCTAssertEqual(pluckE2[1000 + i], vec.tonePluckE2Seed3.at1000_16![i], accuracy: 1e-6)
            XCTAssertEqual(pluckE2[pluckE2.count - 16 + i], vec.tonePluckE2Seed3.tail16![i], accuracy: 1e-6)
        }

        let pluck1318 = ToneSynth.pluck(hz: 1318.5, sampleRate: 48000, seconds: 0.5, seed: 1)
        XCTAssertEqual(pluck1318.count, vec.tonePluck1318Seed1.size)
        for i in 0..<16 {
            XCTAssertEqual(pluck1318[i], vec.tonePluck1318Seed1.head16[i], accuracy: 1e-6)
            XCTAssertEqual(pluck1318[1000 + i], vec.tonePluck1318Seed1.at1000_16![i], accuracy: 1e-6)
            XCTAssertEqual(pluck1318[pluck1318.count - 16 + i], vec.tonePluck1318Seed1.tail16![i], accuracy: 1e-6)
        }

        // PitchTracker golden pluck
        let stdTargets = Tunings.default.notes.map { Pitches.hz($0) }
        let tracker = PitchTracker(sampleRate: 48000, windowSize: 4096, options: .stringLed)
        tracker.targetsHz = stdTargets
        let actualPluck = TestSignals.track(tracker: tracker, signal: TestSignals.goldenPluck(rate: 48000, seconds: 1.6))
        XCTAssertEqual(actualPluck.count, vec.trackerGoldenPluck.count)
        for (i, exp) in vec.trackerGoldenPluck.enumerated() {
            assertReadingMatches(actualPluck[i], expected: exp, label: "goldenPluck[\(i)]")
        }

        // PitchTracker Bass B0
        let bassTracker = PitchTracker(sampleRate: 48000, windowSize: 8192, options: .stringLed)
        bassTracker.targetsHz = Tunings.find("bass5")!.notes.map { Pitches.hz($0) }
        let actualB0 = TestSignals.track(tracker: bassTracker, signal: ToneSynth.pluck(hz: Pitches.hz(23), sampleRate: 48000, seconds: 1.6, seed: 23))
        XCTAssertEqual(actualB0.count, vec.trackerBassB0.count)
        for (i, exp) in vec.trackerBassB0.enumerated() {
            assertReadingMatches(actualB0[i], expected: exp, label: "bassB0[\(i)]")
        }

        // PitchTracker Noisy A2 15dB
        let a2Sine = TestSignals.sine(hz: Pitches.hz(45), sampleRate: 48000, seconds: 1.5)
        let noiseRms = TestSignals.rms(a2Sine) / pow(10.0, 15.0 / 20.0)
        let a2Noisy = TestSignals.add(a2Sine, TestSignals.whiteNoise(sampleRate: 48000, seconds: 1.5, rms: noiseRms, seed: 45))
        let noisyTracker = PitchTracker(sampleRate: 48000, windowSize: 4096, options: .stringLed)
        noisyTracker.targetsHz = stdTargets
        let actualNoisy = TestSignals.track(tracker: noisyTracker, signal: a2Noisy)
        XCTAssertEqual(actualNoisy.count, vec.trackerA2Noisy15dB.count)
        for (i, exp) in vec.trackerA2Noisy15dB.enumerated() {
            assertReadingMatches(actualNoisy[i], expected: exp, label: "noisyA2[\(i)]")
        }

        // PitchTracker Hum 60Hz (amplitude 0.002 + low-level noise? Let's verify 60Hz sine amplitude 0.002 or 0.5 rejected by hum/string gate)
        let humTracker = PitchTracker(sampleRate: 48000, windowSize: 4096, options: .stringLed)
        humTracker.targetsHz = stdTargets
        let humSignal = TestSignals.sine(hz: 60.0, sampleRate: 48000, seconds: 2.0, amplitude: 0.25)
        let actualHum = TestSignals.track(tracker: humTracker, signal: humSignal)
        XCTAssertEqual(actualHum.count, vec.trackerHum60Hz.count)
        for (i, exp) in vec.trackerHum60Hz.enumerated() {
            assertReadingMatches(actualHum[i], expected: exp, label: "hum60Hz[\(i)]")
        }
    }

    // MARK: - Engine & Music

    func testEngineAndMusicMatchGoldenVectors() throws {
        let vec = try loadJSON("engine_and_music.json", as: EngineAndMusicVectors.self)

        for row in vec.pitches {
            let hz = Pitches.hz(row.midi, a4: row.a4)
            XCTAssertEqual(hz, row.hz, accuracy: 1e-9)
            XCTAssertEqual(Pitches.midi(hz, a4: row.a4), row.backMidi, accuracy: 1e-9)
            XCTAssertEqual(Pitches.nearest(hz * 1.015, a4: row.a4), row.nearestPlus15Pct)
            XCTAssertEqual(Pitches.cents(hz * 1.015, targetHz: hz), row.centsPlus15Pct, accuracy: 1e-9)
        }

        for row in vec.noteNaming {
            let nn = NoteName.of(row.midi)
            XCTAssertEqual(nn.pitchClass, row.pitchClass)
            XCTAssertEqual(nn.octave, row.octave)
            XCTAssertEqual(nn.isSharp, row.isSharp)
            XCTAssertEqual(NoteNaming.english.name(row.midi), row.english)
            XCTAssertEqual(NoteNaming.german.name(row.midi), row.german)
            XCTAssertEqual(NoteNaming.solfege.name(row.midi), row.solfege)
        }

        // TuningCodec
        let decoded = TuningCodec.decode(vec.tuningCodec.encoded)
        XCTAssertEqual(decoded.count, vec.tuningCodec.decoded.count)
        for (got, exp) in zip(decoded, vec.tuningCodec.decoded) {
            XCTAssertEqual(got.id, exp.id)
            XCTAssertEqual(got.name, exp.name)
            XCTAssertEqual(got.instrument.rawValue, exp.instrument)
            XCTAssertEqual(got.notes, exp.notes)
            XCTAssertEqual(got.custom, exp.custom)
        }
        XCTAssertEqual(TuningCodec.encode(decoded), vec.tuningCodec.encoded)

        let decodedMal = TuningCodec.decode(vec.tuningCodec.malformedInput)
        XCTAssertEqual(decodedMal.count, vec.tuningCodec.malformedDecoded.count)
        XCTAssertEqual(decodedMal.first?.id, vec.tuningCodec.malformedDecoded.first?.id)

        // SettingsCodec
        let rt = SettingsCodec.decode(vec.settingsCodec.encoded)
        XCTAssertEqual(rt.a4, 432)
        XCTAssertEqual(rt.tuningId, "dropd")
        XCTAssertEqual(rt.mode, .pick)
        XCTAssertEqual(rt.style, .strobe)
        XCTAssertEqual(rt.toleranceCents, 1)
        XCTAssertEqual(rt.autoAdvance, false)
        XCTAssertEqual(rt.haptics, false)
        XCTAssertEqual(rt.lockSound, true)
        XCTAssertEqual(rt.keepScreenOn, false)
        XCTAssertEqual(rt.tone, .sine)
        XCTAssertEqual(rt.theme, .black)
        XCTAssertEqual(rt.naming, .german)
        XCTAssertEqual(rt.leftHanded, true)
        XCTAssertEqual(rt.onboarded, true)
        XCTAssertEqual(rt.recentTunings, ["std", "uke", "bass4"])

        let corrupted = SettingsCodec.decode([
            "a4": "999",
            "mode": "Invalid",
            "style": "Invalid",
            "tolerance": "99",
            "autoAdvance": "maybe",
            "recent": "a,b,c,d",
        ])
        XCTAssertEqual(corrupted.a4, vec.settingsCodec.decodedCorrupted.a4)
        XCTAssertEqual(corrupted.tuningId, vec.settingsCodec.decodedCorrupted.tuningId)
        XCTAssertEqual(corrupted.mode.rawValue, vec.settingsCodec.decodedCorrupted.mode)
        XCTAssertEqual(corrupted.style.rawValue, vec.settingsCodec.decodedCorrupted.style)
        XCTAssertEqual(corrupted.toleranceCents, vec.settingsCodec.decodedCorrupted.toleranceCents)
        XCTAssertEqual(corrupted.recentTunings, vec.settingsCodec.decodedCorrupted.recentTunings)

        // Sequence 1: Auto Lock -> Drift -> Unmatched -> Tuning change
        let e1 = TunerEngine()
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(45.0 - 0.12), clarity: 0.95, levelDb: -20), nowMs: 0), vec.seqAutoLockDriftUnmatched[0])
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.01), clarity: 0.95, levelDb: -20), nowMs: 100), vec.seqAutoLockDriftUnmatched[1])
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.01), clarity: 0.95, levelDb: -20), nowMs: 550), vec.seqAutoLockDriftUnmatched[2])
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.04), clarity: 0.95, levelDb: -20), nowMs: 800), vec.seqAutoLockDriftUnmatched[3])
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.15), clarity: 0.95, levelDb: -20), nowMs: 900), vec.seqAutoLockDriftUnmatched[4])
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.15), clarity: 0.95, levelDb: -20), nowMs: 1300), vec.seqAutoLockDriftUnmatched[5])
        e1.setTuning(Tunings.find("dropc")!)
        assertState(e1.onReading(PitchReading(hz: Pitches.hz(40.0), clarity: 0.95, levelDb: -20), nowMs: 1400), vec.seqAutoLockDriftUnmatched[6])

        // Sequence 2: Pick other-string -> Auto advance
        let e2 = TunerEngine(settings: TunerSettings(mode: .pick))
        e2.select(0)
        assertState(e2.onReading(PitchReading(hz: Pitches.hz(45.0), clarity: 0.95, levelDb: -20), nowMs: 0), vec.seqPickOtherStringAdvance[0])
        assertState(e2.onReading(PitchReading(hz: Pitches.hz(40.0), clarity: 0.95, levelDb: -20), nowMs: 50), vec.seqPickOtherStringAdvance[1])
        assertState(e2.onReading(PitchReading(hz: Pitches.hz(40.0), clarity: 0.95, levelDb: -20), nowMs: 500), vec.seqPickOtherStringAdvance[2])
        assertState(e2.onReading(PitchReading(hz: nil, clarity: 0, levelDb: -100), nowMs: 1200), vec.seqPickOtherStringAdvance[3])

        // Sequence 3: 12-string unison locking & drift
        let g12 = Tuning(id: "g12", name: "12-string", instrument: .guitar, notes: [40, 52, 45, 57, 50, 62, 55, 67, 59, 59, 64, 64])
        let e3 = TunerEngine(tuning: g12)
        assertState(e3.onReading(PitchReading(hz: Pitches.hz(59), clarity: 0.95, levelDb: -20), nowMs: 0), vec.seq12StringUnison[0])
        assertState(e3.onReading(PitchReading(hz: Pitches.hz(59), clarity: 0.95, levelDb: -20), nowMs: 500), vec.seq12StringUnison[1])
        assertState(e3.onReading(PitchReading(hz: Pitches.hz(59.2), clarity: 0.95, levelDb: -20), nowMs: 600), vec.seq12StringUnison[2])
        assertState(e3.onReading(PitchReading(hz: Pitches.hz(59.2), clarity: 0.95, levelDb: -20), nowMs: 1000), vec.seq12StringUnison[3])
    }

    // MARK: - Helpers

    private func assertReadingMatches(_ actual: PitchReading, expected: PitchReadingVector, label: String) {
        if let expHz = expected.hz {
            XCTAssertNotNil(actual.hz, label)
            if let gotHz = actual.hz {
                XCTAssertEqual(gotHz, expHz, accuracy: 1e-4, label)
            }
        } else {
            XCTAssertNil(actual.hz, label)
        }
        XCTAssertEqual(actual.clarity, expected.clarity, accuracy: 1e-4, label)
        XCTAssertEqual(actual.levelDb, expected.levelDb, accuracy: 1e-3, label)
        XCTAssertEqual(actual.noisy, expected.noisy, label)
    }

    private func assertState(_ actual: TunerEngineState, _ expected: EngineStateVector) {
        XCTAssertEqual(actual.tuning.id, expected.tuningId)
        XCTAssertEqual(actual.done, expected.done)
        XCTAssertEqual(actual.selected, expected.selected)
        XCTAssertEqual(actual.lockCount, expected.lockCount)
        XCTAssertEqual(actual.allDone, expected.allDone)
        XCTAssertEqual(actual.history.count, expected.historyLen)

        let er = expected.reading
        XCTAssertEqual(actual.reading.hasSignal, er.hasSignal)
        XCTAssertEqual(actual.reading.targetIndex, er.targetIndex)
        XCTAssertEqual(actual.reading.noteMidi, er.noteMidi)
        XCTAssertEqual(actual.reading.cents, er.cents, accuracy: 1e-6)
        XCTAssertEqual(actual.reading.heardMidi, er.heardMidi)
        XCTAssertEqual(actual.reading.state.rawValue, er.state)
        XCTAssertEqual(actual.reading.unmatched, er.unmatched)
        XCTAssertEqual(actual.reading.otherString, er.otherString)
        XCTAssertEqual(actual.reading.farOff, er.farOff)
        XCTAssertEqual(actual.reading.tooHigh, er.tooHigh)
        XCTAssertEqual(actual.reading.semitonesOff, er.semitonesOff)
    }
}

// MARK: - Decodable Vector Schemas

private struct StringNetVectors: Decodable {
    struct KotlinStep: Decodable {
        let midi: Double
        let logit: Float
        let prob: Float
    }

    struct MultiRatePluck: Decodable {
        let rate: Int
        let midi: Int
        let bestProb: Float
        let bestMidi: Double
    }

    let sampleRate: Int
    let steps: Int
    let tensorSizes: [Int]
    let featureSteps: [Int]
    let goldenPluckCount: Int
    let goldenPluckHead16: [Float]
    let goldenPluckTail16: [Float]
    let goldenFeatures: [Float]
    let goldenOutputs: [Float]
    let kotlinSteps: [KotlinStep]
    let multiRatePlucks: [MultiRatePluck]
}

private struct PitchReadingVector: Decodable {
    let hz: Double?
    let clarity: Float
    let levelDb: Float
    let noisy: Bool
}

private struct DspVectors: Decodable {
    struct Fft64: Decodable {
        let inRe: [Double]
        let inIm: [Double]
        let fwdRe: [Double]
        let fwdIm: [Double]
        let invRe: [Double]
        let invIm: [Double]
    }

    struct MpmRow: Decodable {
        let name: String
        let rate: Int
        let windowSize: Int
        let hz: Double
        let clarity: Float
    }

    struct ToneRow: Decodable {
        let size: Int
        let head16: [Float]
        let mid16: [Float]?
        let at1000_16: [Float]?
        let tail16: [Float]?
    }

    let fft64: Fft64
    let mpm: [MpmRow]
    let trackerGoldenPluck: [PitchReadingVector]
    let trackerBassB0: [PitchReadingVector]
    let trackerA2Noisy15dB: [PitchReadingVector]
    let trackerHum60Hz: [PitchReadingVector]
    let toneSine440: ToneRow
    let tonePluckE2Seed3: ToneRow
    let tonePluck1318Seed1: ToneRow
}

private struct EngineStateVector: Decodable {
    struct Reading: Decodable {
        let hasSignal: Bool
        let targetIndex: Int?
        let noteMidi: Int?
        let cents: Double
        let heardMidi: Int?
        let state: String
        let unmatched: Bool
        let otherString: Int?
        let farOff: Bool
        let tooHigh: Bool
        let semitonesOff: Int
    }

    let tuningId: String
    let done: [Bool]
    let selected: Int
    let lockCount: Int
    let allDone: Bool
    let historyLen: Int
    let reading: Reading
}

private struct EngineAndMusicVectors: Decodable {
    struct PitchRow: Decodable {
        let a4: Double
        let midi: Int
        let hz: Double
        let backMidi: Double
        let nearestPlus15Pct: Int
        let centsPlus15Pct: Double
    }

    struct NoteNamingRow: Decodable {
        let midi: Int
        let pitchClass: Int
        let octave: Int
        let isSharp: Bool
        let english: String
        let german: String
        let solfege: String
    }

    struct TuningRow: Decodable {
        let id: String
        let name: String
        let instrument: String
        let notes: [Int]
        let custom: Bool
    }

    struct TuningCodecVec: Decodable {
        let encoded: String
        let decoded: [TuningRow]
        let malformedInput: String
        let malformedDecoded: [TuningRow]
    }

    struct SettingsCorrupted: Decodable {
        let a4: Int
        let tuningId: String
        let mode: String
        let style: String
        let toleranceCents: Int
        let recentTunings: [String]
    }

    struct SettingsCodecVec: Decodable {
        let encoded: [String: String]
        let decodedCorrupted: SettingsCorrupted
    }

    let pitches: [PitchRow]
    let noteNaming: [NoteNamingRow]
    let tuningCodec: TuningCodecVec
    let settingsCodec: SettingsCodecVec
    let seqAutoLockDriftUnmatched: [EngineStateVector]
    let seqPickOtherStringAdvance: [EngineStateVector]
    let seq12StringUnison: [EngineStateVector]
}

enum TestSignals {
    static func partials(
        sampleRate: Int,
        seconds: Double,
        amplitudes: [Double],
        partialHz: (Int) -> Double
    ) -> [Float] {
        let steps = amplitudes.indices.map { 2.0 * .pi * partialHz($0 + 1) / Double(sampleRate) }
        let n = Int(seconds * Double(sampleRate))
        var out = [Float](repeating: 0, count: n)
        for i in 0..<n {
            var s = 0.0
            for k in amplitudes.indices {
                s += amplitudes[k] * sin(steps[k] * Double(i) + Double(k))
            }
            out[i] = Float(s)
        }
        return out
    }

    static func sine(hz: Double, sampleRate: Int, seconds: Double, amplitude: Double = 0.5) -> [Float] {
        partials(sampleRate: sampleRate, seconds: seconds, amplitudes: [amplitude]) { _ in hz }
    }

    static func harmonics(hz: Double, sampleRate: Int, seconds: Double, amplitudes: [Double]) -> [Float] {
        partials(sampleRate: sampleRate, seconds: seconds, amplitudes: amplitudes) { Double($0) * hz }
    }

    static func whiteNoise(sampleRate: Int, seconds: Double, rms: Double, seed: Int = 7) -> [Float] {
        let random = SeededRandom(seed: Int32(seed))
        let n = Int(seconds * Double(sampleRate))
        return (0..<n).map { _ in Float(rms * random.nextGaussian()) }
    }

    static func add(_ a: [Float], _ b: [Float]) -> [Float] {
        (0..<a.count).map { a[$0] + b[$0] }
    }

    static func rms(_ x: [Float]) -> Double {
        var sum = 0.0
        for v in x {
            let d = Double(v)
            sum += d * d
        }
        return sqrt(sum / Double(x.count))
    }

    static func goldenPluck(rate: Int = 48000, seconds: Double = 1.6) -> [Float] {
        var seed: Int64 = 12345
        let n = Int(seconds * Double(rate))
        var out = [Float](repeating: 0, count: n)
        for i in 0..<n {
            seed = (seed &* 1_103_515_245 &+ 12_345) % 2_147_483_648
            var x = 0.01 * (Double(seed) / 1_073_741_824.0 - 1.0)
            let t = Double(i) / Double(rate) - 0.3
            if t >= 0 {
                for k in 1...6 {
                    x += 0.2 / Double(k) * exp(-1.5 * t) * sin(2.0 * .pi * 110.0 * Double(k) * t)
                }
            }
            out[i] = Float(x)
        }
        return out
    }

    static func track(tracker: PitchTracker, signal: [Float]) -> [PitchReading] {
        var readings: [PitchReading] = []
        var start = 0
        while start + tracker.hopSize <= signal.count {
            let chunk = Array(signal[start..<(start + tracker.hopSize)])
            if let r = tracker.process(chunk) {
                readings.append(r)
            } else {
                XCTFail("A full hop must yield a reading")
            }
            start += tracker.hopSize
        }
        return readings
    }
}
