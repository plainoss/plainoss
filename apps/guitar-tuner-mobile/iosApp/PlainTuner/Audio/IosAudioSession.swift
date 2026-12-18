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

    @MainActor
    static func micAccess() -> MicAccess {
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

    @MainActor
    static func requestMicPermission() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }
}
