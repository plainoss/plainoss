@preconcurrency import AVFoundation
import Foundation
import TunerCore

enum IosAudioSession {
    private static let queue = DispatchQueue(label: "app.plainoss.tuner.audio-session", qos: .userInitiated)

    /// Built-in iPad mics default to `inputGain = 0.5` in `.measurement` mode (~-74..-83 dBFS ambient,
    /// under `PitchTracker.gateDb = -65`), while built-in iPhone mics lock `isInputGainSettable = false`
    /// around -65 dBFS. Raising hardware gain to 0.85 (when settable) or applying +8 dB (2.5x) software
    /// pre-gain on fixed-gain built-in mics aligns both to ~-57 dBFS (comparable to Pixel 5 at -61.4 dBFS)
    /// without engaging `.default` voice processing / AGC pumping.
    static let preferredBuiltInInputGain: Float = 0.85
    static let fixedBuiltInMicGainMultiplier: Float = 2.5

    /// Configures `.playAndRecord` + `.measurement` and returns the software sample multiplier to apply.
    @discardableResult
    static func configure() throws -> Float {
        try queue.sync {
            let session = AVAudioSession.sharedInstance()
            if session.category != .playAndRecord ||
                session.mode != .measurement ||
                !session.categoryOptions.contains(.defaultToSpeaker) ||
                !session.categoryOptions.contains(.allowBluetoothA2DP) {
                try session.setCategory(
                    .playAndRecord,
                    mode: .measurement,
                    options: [.defaultToSpeaker, .allowBluetoothA2DP]
                )
            }
            if abs(session.preferredIOBufferDuration - 0.02) > 0.001 {
                try session.setPreferredIOBufferDuration(0.02)
            }
            try session.setActive(true)
            return applyBuiltInMicCalibration(session: session)
        }
    }

    static func applyBuiltInMicCalibration(session: AVAudioSession) -> Float {
        let isBuiltInMic = session.currentRoute.inputs.contains { $0.portType == .builtInMic }
        guard isBuiltInMic else { return 1.0 }

        let threshold = preferredBuiltInInputGain - 0.05
        if session.isInputGainSettable {
            if session.inputGain < threshold {
                try? session.setInputGain(preferredBuiltInInputGain)
            }
            return session.inputGain < threshold ? fixedBuiltInMicGainMultiplier : 1.0
        }
        return fixedBuiltInMicGainMultiplier
    }

    static func deactivate() {
        queue.async {
            try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
        }
    }

    nonisolated static func micAccess() -> MicAccess {
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            return .granted
        case .denied:
            return .blocked
        case .undetermined:
            return .canAsk
        @unknown default:
            return .canAsk
        }
    }

    /// Queries microphone TCC state off `@MainActor` so cold launch never stalls the first UI frame.
    nonisolated static func fetchMicAccess() async -> MicAccess {
        await withCheckedContinuation { continuation in
            queue.async {
                continuation.resume(returning: micAccess())
            }
        }
    }

    @MainActor
    static func requestMicPermission() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }
}
