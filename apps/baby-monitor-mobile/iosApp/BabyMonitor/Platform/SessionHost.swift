import AVFoundation
import BabyMonitorShared
import UIKit

/**
 * Coordinates the active monitoring session's lifecycle on iOS (no silent-audio keep-alive).
 *
 * Nursery keeps the microphone audio session active while listening, and keeps the screen awake
 * when the camera (or explicit bedside keep-awake mode) is enabled so remote Watch works reliably.
 * Parent relies on WebRTC (.call) when "Hear everything" is active, and APNs push notifications
 * + Alarm/Chime SoundPlayer otherwise — never holding an idle AVAudioSession in the background.
 */
final class IosSessionHost: NSObject, SessionHost {
    private var role: Role?
    private var cameraOn = false
    private var bedsideKeepAwake = false

    private enum Role { case nursery, parent }

    func startNursery(babyName: String) {
        Log.app.info("Nursery session started for \(babyName, privacy: .public)")
        role = .nursery
        AudioSessionManager.shared.acquire(.nursery)
        updateIdleTimer()
    }

    func updateNursery(cameraOn: Bool) {
        self.cameraOn = cameraOn
        updateIdleTimer()
    }

    func setBedsideKeepAwake(_ on: Bool) {
        bedsideKeepAwake = on
        updateIdleTimer()
    }

    func startParent(babyName: String) {
        Log.app.info("Parent session started for \(babyName, privacy: .public)")
        role = .parent
        updateIdleTimer()
    }

    func stop() {
        Log.app.info("Session stopped")
        let was = role
        role = nil
        cameraOn = false
        bedsideKeepAwake = false
        switch was {
        case .nursery:
            AudioSessionManager.shared.release(.nursery)
        case .parent, .none:
            break
        }
        updateIdleTimer()
    }

    private func updateIdleTimer() {
        let shouldKeepAwake = (role == .nursery) && (cameraOn || bedsideKeepAwake)
        DispatchQueue.main.async {
            UIApplication.shared.isIdleTimerDisabled = shouldKeepAwake
        }
    }
}
