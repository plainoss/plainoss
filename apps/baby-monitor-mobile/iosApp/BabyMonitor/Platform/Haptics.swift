import AudioToolbox
import CoreHaptics
import UIKit

/**
 * Vibration from an Android-style pattern: [wait, on, off, on, …] in milliseconds. Core Haptics plays the exact
 * pattern while the app is in the foreground; in the background (where Core Haptics stops) each "on" pulse falls
 * back to the system vibration. The alarm's cycle repeats until stopped; while it does, one-off vibrations are left
 * out (they would cut a cycle short).
 */
final class Haptics {
    private var engine: CHHapticEngine?
    private var player: CHHapticPatternPlayer?
    private var fallbackWork: [DispatchWorkItem] = []
    private var alarmTimer: DispatchSourceTimer?

    func vibrate(_ pattern: [Int64]) {
        DispatchQueue.main.async {
            guard self.alarmTimer == nil else { return }
            self.play(pattern)
        }
    }

    /** Plays [cycle] over and over (the app keeps running in the background while the alarm sounds) until [stopAlarm]. */
    func startAlarm(_ cycle: [Int64]) {
        DispatchQueue.main.async {
            self.alarmTimer?.cancel()
            let length = max(cycle.reduce(0) { $0 + max($1, 0) }, 500)
            let timer = DispatchSource.makeTimerSource(queue: .main)
            timer.schedule(deadline: .now(), repeating: .milliseconds(Int(length)))
            timer.setEventHandler { [weak self] in self?.play(cycle) }
            self.alarmTimer = timer
            timer.resume()
        }
    }

    func stopAlarm() {
        DispatchQueue.main.async {
            self.alarmTimer?.cancel()
            self.alarmTimer = nil
            self.stop()
        }
    }

    private func play(_ pattern: [Int64]) {
        stop()
        guard !pattern.isEmpty else { return }
        if UIApplication.shared.applicationState == .active, CHHapticEngine.capabilitiesForHardware().supportsHaptics,
           playCoreHaptics(pattern) {
            return
        }
        var t: Int64 = 0
        for (i, ms) in pattern.enumerated() {
            if i % 2 == 1 && ms > 0 {
                let work = DispatchWorkItem { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
                fallbackWork.append(work)
                DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int(t)), execute: work)
            }
            t += max(ms, 0)
        }
    }

    private func playCoreHaptics(_ pattern: [Int64]) -> Bool {
        do {
            if engine == nil {
                let e = try CHHapticEngine()
                e.isAutoShutdownEnabled = true
                e.resetHandler = { [weak self] in try? self?.engine?.start() }
                engine = e
            }
            try engine?.start()
            var events: [CHHapticEvent] = []
            var t = 0.0
            for (i, ms) in pattern.enumerated() {
                let seconds = Double(max(ms, 0)) / 1000
                if i % 2 == 1 && seconds > 0 {
                    events.append(CHHapticEvent(
                        eventType: .hapticContinuous,
                        parameters: [
                            CHHapticEventParameter(parameterID: .hapticIntensity, value: 1),
                            CHHapticEventParameter(parameterID: .hapticSharpness, value: 0.6),
                        ],
                        relativeTime: t, duration: seconds
                    ))
                }
                t += seconds
            }
            guard !events.isEmpty else { return true }
            let player = try engine?.makePlayer(with: CHHapticPattern(events: events, parameters: []))
            try player?.start(atTime: CHHapticTimeImmediate)
            self.player = player
            return true
        } catch {
            Log.app.error("Core Haptics failed: \(error.localizedDescription)")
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
