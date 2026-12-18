@preconcurrency import AVFoundation
import Foundation
import TunerCore

enum IosAudioSession {
    private static let queue = DispatchQueue(label: "app.plainoss.tuner.audio-session", qos: .userInitiated)

    static func configure() throws {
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
        }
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
