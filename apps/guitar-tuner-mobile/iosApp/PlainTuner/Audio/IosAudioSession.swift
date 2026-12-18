@preconcurrency import AVFoundation
import Foundation
import TunerCore

enum IosAudioSession {
    static func configure() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(
            .playAndRecord,
            mode: .measurement,
            options: [.defaultToSpeaker, .allowBluetoothA2DP]
        )
        try session.setPreferredIOBufferDuration(0.02)
        try session.setActive(true)
    }

    static func deactivate() {
        try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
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
