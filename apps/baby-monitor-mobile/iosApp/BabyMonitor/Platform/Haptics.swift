import AudioToolbox
import CoreHaptics
import UIKit

/// Vibration from millisecond patterns: [wait, on, off, on, ...].
/// Core Haptics plays the exact pattern in the foreground; in the background each "on" pulse falls back to system vibration.
@MainActor
final class Haptics {
    static let shared = Haptics()

    private var engine: CHHapticEngine?
    private var player: CHHapticPatternPlayer?
    private var fallbackWork: [DispatchWorkItem] = []
    private var alarmTimer: DispatchSourceTimer?

    func vibrate(_ pattern: [Int64]) {
        guard alarmTimer == nil else { return }
        play(pattern)
    }

    /// Repeats `cycle` until `stopAlarm()` is called.
    func startAlarm(_ cycle: [Int64]) {
        alarmTimer?.cancel()
        let length = max(cycle.reduce(0) { $0 + max($1, 0) }, 500)
        let timer = DispatchSource.makeTimerSource(queue: .main)
        timer.schedule(deadline: .now(), repeating: .milliseconds(Int(length)))
        timer.setEventHandler { [weak self] in
            MainActor.assumeIsolated {
                self?.play(cycle)
            }
        }
        alarmTimer = timer
        timer.resume()
    }

    func stopAlarm() {
        alarmTimer?.cancel()
        alarmTimer = nil
        stop()
    }

    private func play(_ pattern: [Int64]) {
        stop()
        guard !pattern.isEmpty else { return }
        if UIApplication.shared.applicationState == .active,
           CHHapticEngine.capabilitiesForHardware().supportsHaptics,
           playCoreHaptics(pattern) {
            return
        }
        var t: Int64 = 0
        for (i, ms) in pattern.enumerated() {
            if i % 2 == 1 && ms > 0 {
                let item = DispatchWorkItem { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
                fallbackWork.append(item)
                DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int(t)), execute: item)
            }
            t += max(ms, 0)
        }
    }

    private func playCoreHaptics(_ pattern: [Int64]) -> Bool {
        do {
            if engine == nil {
                let created = try CHHapticEngine()
                created.isAutoShutdownEnabled = true
                created.resetHandler = { [weak self] in
                    Task { @MainActor in
                        self?.engine = nil
                    }
                }
                engine = created
            }
            try engine?.start()
            var events: [CHHapticEvent] = []
            var t = 0.0
            for (i, ms) in pattern.enumerated() {
                let seconds = Double(max(ms, 0)) / 1_000
                if i % 2 == 1 && seconds > 0 {
                    events.append(CHHapticEvent(
                        eventType: .hapticContinuous,
                        parameters: [
                            CHHapticEventParameter(parameterID: .hapticIntensity, value: 1),
                            CHHapticEventParameter(parameterID: .hapticSharpness, value: 0.6),
                        ],
                        relativeTime: t,
                        duration: seconds
                    ))
                }
                t += seconds
            }
            guard !events.isEmpty else { return true }
            let createdPlayer = try engine?.makePlayer(with: CHHapticPattern(events: events, parameters: []))
            try createdPlayer?.start(atTime: CHHapticTimeImmediate)
            player = createdPlayer
            return true
        } catch {
            AppLog.app.error("Core Haptics failed: \(error.localizedDescription, privacy: .public)")
            return false
        }
    }

    private func stop() {
        fallbackWork.forEach { $0.cancel() }
        fallbackWork.removeAll()
        try? player?.stop(atTime: CHHapticTimeImmediate)
        player = nil
    }
}
