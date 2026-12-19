import AVFAudio
import Foundation
import UIKit

@MainActor
public final class IosAlertSink {
    private let haptics = UINotificationFeedbackGenerator()
    private var player: AVAudioPlayer?
    private static let toneData: Data = makeToneWav()

    public init() {}

    public func vibrate() {
        haptics.notificationOccurred(.warning)
    }

    public func chime() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, options: [.duckOthers, .mixWithOthers])
        try? session.setActive(true)
        guard let tone = try? AVAudioPlayer(data: Self.toneData) else { return }
        tone.volume = 0.8
        tone.play()
        player = tone
        Task { @MainActor [weak self, weak tone] in
            try? await Task.sleep(for: .milliseconds(600))
            guard let self, let tone, self.player === tone else { return }
            self.player = nil
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    /// Two short 880 Hz sine beeps with soft fade edges, 16-bit mono WAV at 44.1 kHz.
    private static func makeToneWav() -> Data {
        let rate = 44_100
        let durationMs = 400
        let sampleCount = rate * durationMs / 1000
        var pcm = [Int16](repeating: 0, count: sampleCount)
        let fadeSamples = Double(rate) * 0.01
        let beep1End = 0.17
        let beep2Start = 0.23
        let beep1EndSample = Int(beep1End * Double(rate))
        let beep2StartSample = Int(beep2Start * Double(rate))
        for i in 0..<sampleCount {
            let t = Double(i) / Double(rate)
            let edge: Double
            if i < beep1EndSample {
                edge = min(1.0, Double(min(i, beep1EndSample - i)) / fadeSamples)
            } else if i >= beep2StartSample {
                edge = min(1.0, Double(min(i - beep2StartSample, sampleCount - i)) / fadeSamples)
            } else {
                edge = 0.0
            }
            let val = sin(2.0 * Double.pi * 880.0 * t) * edge * 0.6 * Double(Int16.max)
            pcm[i] = Int16(val)
        }

        let dataSize = pcm.count * 2
        var data = Data(capacity: 44 + dataSize)
        func appendASCII(_ s: String) { data.append(contentsOf: s.utf8) }
        func appendU32(_ v: UInt32) { var le = v.littleEndian; data.append(Data(bytes: &le, count: 4)) }
        func appendU16(_ v: UInt16) { var le = v.littleEndian; data.append(Data(bytes: &le, count: 2)) }

        appendASCII("RIFF")
        appendU32(UInt32(36 + dataSize))
        appendASCII("WAVE")
        appendASCII("fmt ")
        appendU32(16)
        appendU16(1)
        appendU16(1)
        appendU32(UInt32(rate))
        appendU32(UInt32(rate * 2))
        appendU16(2)
        appendU16(16)
        appendASCII("data")
        appendU32(UInt32(dataSize))
        for sample in pcm {
            var le = sample.littleEndian
            data.append(Data(bytes: &le, count: 2))
        }
        return data
    }
}
