import AVFoundation
import BabyMonitorKit
import UIKit

/**
 * Keeps monitoring alive with the screen off, through the `audio` background mode.
 *
 * Nursery: the microphone keeps recording in the background (it was started in the foreground), which keeps the
 * app running. The camera can't run in the background: video pauses when the app leaves and resumes when it
 * returns (the parent sees the video stop).
 *
 * Parent: in "Hear everything", the live WebRTC audio call keeps the app alive. In "Alerts only" (or when no call is
 * running), a silent audio output keeps the backgrounded app running so alerts and the connection-lost alarm can
 * still sound without holding a muted WebRTC call open all night.
 */
final class IosSessionHost: NSObject, SessionHost {
    private enum Mode { case none, nursery, parent }

    private var mode = Mode.none
    private var cameraOn = false
    private var inBackground = false
    private let keepAlive = SilentKeepAlive()

    func startNursery(babyName: String) {
        stopCurrent()
        mode = .nursery
        AudioSessionManager.shared.acquire(.nursery)
        Log.app.info("Nursery session started")
    }

    func updateNursery(cameraOn: Bool) {
        self.cameraOn = cameraOn
        if cameraOn && inBackground {
            Log.camera.info("Camera requested while in the background; it starts when the app is opened")
        }
    }

    func startParent(babyName: String) {
        stopCurrent()
        mode = .parent
        AudioSessionManager.shared.acquire(.parent)
        updateKeepAlive()
        Log.app.info("Parent session started")
    }

    func stop() {
        stopCurrent()
        Log.app.info("Session stopped")
    }

    /** Main thread, returns at once: the audio queue stops the keep-alive first, then releases the session. */
    private func stopCurrent() {
        keepAlive.stop()
        switch mode {
        case .nursery: AudioSessionManager.shared.release(.nursery)
        case .parent: AudioSessionManager.shared.release(.parent)
        case .none: break
        }
        mode = .none
        cameraOn = false
    }

    func setInBackground(_ background: Bool) {
        inBackground = background
        updateKeepAlive()
    }

    private func updateKeepAlive() {
        if mode == .parent && inBackground { keepAlive.start() } else { keepAlive.stop() }
    }
}

/**
 * Plays silence (an inaudible output) so iOS keeps a backgrounded parent app running. [start] and [stop] return at
 * once; the engine is started and stopped on the audio queue, in call order.
 *
 * Without it iOS suspends the parent app and no alarm could sound, so it never gives up while wanted: a start that
 * fails (the session or the engine) is retried with growing waits, and the engine is started again whenever it may
 * have stopped (its configuration changed, an interruption ended, the route changed, media services were reset), with
 * a watchdog for anything else.
 */
final class SilentKeepAlive {
    private var engine: AVAudioEngine? // audio queue only
    private var engineObserver: NSObjectProtocol? // audio queue only
    private var sessionObservers: [NSObjectProtocol] = []
    /** Audio queue only: started and not stopped since, so a failed start keeps trying. */
    private var wanted = false
    private var attempts = 0
    private var retryScheduled = false
    private var watchdogScheduled = false

    init() {
        let center = NotificationCenter.default
        // Interruptions end and media services come back with didResume; a new route can stop the engine too.
        for name in [AudioSessionManager.didResume, AudioSessionManager.didChangeRoute] {
            sessionObservers.append(center.addObserver(forName: name, object: nil, queue: nil) { [weak self] note in
                AudioSessionManager.queue.async { self?.restart(note.name.rawValue) }
            })
        }
    }

    deinit {
        sessionObservers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    func start() {
        AudioSessionManager.queue.async {
            self.wanted = true
            self.attempts = 0
            self.startNow()
            self.scheduleWatchdog()
        }
    }

    func stop() {
        AudioSessionManager.queue.async {
            self.wanted = false
            self.stopNow()
        }
    }

    /** Audio queue: a fresh engine, if one is wanted. */
    private func restart(_ why: String) {
        guard wanted else { return }
        Log.audio.info("Keep-alive: restarting (\(why, privacy: .public))")
        stopNow()
        startNow()
    }

    /** Audio queue: tries again after a while (1 s, 2 s, … up to 10 s); one retry pending at a time. */
    private func retryLater() {
        attempts += 1
        guard !retryScheduled else { return }
        retryScheduled = true
        AudioSessionManager.queue.asyncAfter(deadline: .now() + min(Double(attempts), 10)) { [weak self] in
            guard let self else { return }
            self.retryScheduled = false
            self.startNow()
        }
    }

    /** Audio queue: every so often, a wanted engine that isn't running (for whatever reason) is started again. */
    private func scheduleWatchdog() {
        guard !watchdogScheduled else { return }
        watchdogScheduled = true
        AudioSessionManager.queue.asyncAfter(deadline: .now() + Self.watchdogSeconds) { [weak self] in
            guard let self else { return }
            self.watchdogScheduled = false
            guard self.wanted else { return }
            if self.engine?.isRunning != true { self.restart("not running") }
            self.scheduleWatchdog()
        }
    }

    private func startNow() {
        guard wanted, engine == nil else { return }
        let engine = AVAudioEngine()
        let player = AVAudioPlayerNode()
        let format = AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1)!
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 16_000) else { return }
        buffer.frameLength = 16_000 // zero-filled: one second of silence
        engine.attach(player)
        engine.connect(player, to: engine.mainMixerNode, format: format)
        guard AudioSessionManager.shared.acquireNow(.parent) else {
            Log.audio.error("Keep-alive: audio session unavailable (attempt \(self.attempts + 1)); retrying")
            retryLater()
            return
        }
        do {
            try engine.start()
            player.scheduleBuffer(buffer, at: nil, options: [.loops])
            player.play()
            self.engine = engine
            attempts = 0
            // The engine stops itself when the hardware's configuration changes (a new route, a new sample rate).
            engineObserver = NotificationCenter.default.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: nil) { [weak self] _ in
                AudioSessionManager.queue.async { self?.restart("configuration change") }
            }
            Log.audio.info("Background keep-alive on")
        } catch {
            Log.audio.error("Keep-alive failed (attempt \(self.attempts + 1)): \(error.localizedDescription); retrying")
            retryLater()
        }
    }

    private func stopNow() {
        if let engineObserver { NotificationCenter.default.removeObserver(engineObserver) }
        engineObserver = nil
        guard let engine else { return }
        engine.stop()
        self.engine = nil
        Log.audio.info("Background keep-alive off")
    }

    private static let watchdogSeconds: Double = 30
}
