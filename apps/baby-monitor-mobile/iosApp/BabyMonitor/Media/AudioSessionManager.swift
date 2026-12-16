import AVFoundation
import LiveKitWebRTC

/**
 * The app's one AVAudioSession. Every part that makes or records sound (the monitoring session, WebRTC, the sound
 * player) acquires it while it needs it; it is deactivated when nobody does.
 *
 * Category playAndRecord (the nursery records, both sides play; the parent's mic only runs while talking),
 * default mode (no system voice processing: the nursery detector needs real levels), the loudspeaker,
 * Bluetooth allowed, not mixable (a baby monitor shouldn't be ducked under music). The ring/silent switch does
 * not mute playAndRecord, so alarms are heard.
 *
 * Threading: activating or deactivating the session (and starting or stopping audio engines) can block for a long
 * time inside Core Audio, so none of it ever runs on the main thread. Everything happens on [queue], one serial
 * queue shared with the other audio work (microphone, keep-alive), which also keeps acquire/release in order.
 * [acquire] and [release] return at once.
 *
 * After an interruption (a phone call, Siri, an alarm) or a media-services reset the session is re-activated and
 * [didResume] is posted so capture and playback restart.
 */
final class AudioSessionManager {
    static let shared = AudioSessionManager()

    /** Serial queue for all blocking audio work: session activation, engine start/stop, WebRTC recording. */
    static let queue = DispatchQueue(label: "app.plainoss.babymonitor.audio", qos: .userInitiated)

    /** Posted (on [queue]) after the session came back from an interruption or a reset; restart engines. */
    static let didResume = Notification.Name("app.plainoss.babymonitor.audioSessionDidResume")
    /** Posted when an interruption begins (engines are stopped by the system). */
    static let didInterrupt = Notification.Name("app.plainoss.babymonitor.audioSessionDidInterrupt")
    /** Posted after an audio route change (headset, Bluetooth, speaker). */
    static let didChangeRoute = Notification.Name("app.plainoss.babymonitor.audioSessionDidChangeRoute")

    enum Client: Hashable {
        case nursery, parent, sound, chime, call
    }

    private let session = AVAudioSession.sharedInstance()
    /** Guards the state below; held while the session is being (re)configured, never on the main thread. */
    private let lock = NSRecursiveLock()
    private var clients = Set<Client>()
    private var active = false
    private var observers: [NSObjectProtocol] = []

    private init() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: session, queue: nil) { [weak self] note in
            let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init(rawValue:))
            Self.queue.async { self?.onInterruption(type) }
        })
        observers.append(center.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: session, queue: nil) { [weak self] _ in
            Self.queue.async { self?.onMediaServicesReset() }
        })
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: session, queue: nil) { [weak self] note in
            let reason = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).map { "\($0)" } ?? "?"
            Self.queue.async { self?.onRouteChange(reason) }
        })
    }

    /** Activates the session for [client], asynchronously on [queue]. */
    func acquire(_ client: Client) {
        Self.queue.async { _ = self.acquireNow(client) }
    }

    /** Deactivates the session when [client] was the last one, asynchronously on [queue]. */
    func release(_ client: Client) {
        Self.queue.async { self.releaseNow(client) }
    }

    /**
     * Activates the session for [client] and returns whether it is active. Blocks: call it on [queue] (or a
     * background queue in tests), never on the main thread.
     */
    func acquireNow(_ client: Client) -> Bool {
        dispatchPrecondition(condition: .notOnQueue(.main))
        return locked {
            let hadUrgent = clients.contains(where: { $0 != .chime })
            clients.insert(client)
            let wantUrgent = clients.contains(where: { $0 != .chime })
            if active && hadUrgent == wantUrgent { return true }
            configure()
            do {
                try session.setActive(true)
                active = true
                Log.audio.info("Audio session active for \(String(describing: client), privacy: .public)")
            } catch {
                Log.audio.error("Audio session activation failed: \(error.localizedDescription)")
            }
            return active
        }
    }

    /** Blocking counterpart of [release]; never on the main thread. */
    func releaseNow(_ client: Client) {
        dispatchPrecondition(condition: .notOnQueue(.main))
        locked {
            clients.remove(client)
            guard clients.isEmpty, active else { return }
            do {
                try session.setActive(false, options: .notifyOthersOnDeactivation)
                Log.audio.info("Audio session inactive")
            } catch {
                // Fails while an audio unit still runs (it stops right after); harmless.
                Log.audio.info("Audio session deactivation: \(error.localizedDescription)")
            }
            active = false
        }
    }

    /**
     * Makes sure the session is active if anyone holds it. Called from WebRTC's audio thread right before its
     * engine starts (never from the main thread): runs right there, under the lock, so it doesn't wait for
     * [queue], which may itself be waiting for WebRTC.
     */
    func ensureActive() {
        dispatchPrecondition(condition: .notOnQueue(.main))
        locked {
            guard !clients.isEmpty, !active else { return }
            configure()
            active = (try? session.setActive(true)) != nil
        }
    }

    private var options: AVAudioSession.CategoryOptions {
        // Bluetooth headsets (HFP: `allowBluetooth`, renamed `allowBluetoothHFP` in iOS 26, same raw value 0x4).
        [.defaultToSpeaker, .allowBluetoothA2DP, AVAudioSession.CategoryOptions(rawValue: 0x4)]
    }

    /**
     * WebRTC keeps its own idea of the session (play and record in voice-chat mode) and applies it when calls start.
     * Voice-chat mode changes how the microphone hears the room and plays through the quieter call volume, so give
     * WebRTC our configuration instead. Called once, before the first peer connection.
     */
    func alignWebRtcConfiguration() {
        let config = LKRTCAudioSessionConfiguration.webRTC()
        config.category = AVAudioSession.Category.playAndRecord.rawValue
        config.mode = AVAudioSession.Mode.default.rawValue
        config.categoryOptions = options
        LKRTCAudioSessionConfiguration.setWebRTC(config)
    }

    private var modeFixes: [Date] = []

    /** Puts the mode back to default if something switched it (at most 3 times a minute, so we never fight a loop). */
    private func keepDefaultMode() {
        guard active, session.mode != .default else { return }
        let now = Date()
        modeFixes = modeFixes.filter { now.timeIntervalSince($0) < 60 }
        guard modeFixes.count < 3 else { return }
        modeFixes.append(now)
        Log.audio.info("Audio session mode was \(self.session.mode.rawValue, privacy: .public); restoring default")
        configure()
    }

    private func configure() {
        let wantUrgent = clients.contains(where: { $0 != .chime })
        let options = self.options
        do {
            if wantUrgent {
                try session.setCategory(.playAndRecord, mode: .default, options: options)
                try? session.setPreferredIOBufferDuration(0.02)
                // Headphones and Bluetooth take over; without them it is the loudspeaker, never the earpiece.
                try? session.overrideOutputAudioPort(.none)
                if session.currentRoute.outputs.contains(where: { $0.portType == .builtInReceiver }) {
                    try? session.overrideOutputAudioPort(.speaker)
                }
            } else {
                // Gentle chimes when idle follow the Ring/Silent switch.
                try session.setCategory(.ambient, mode: .default)
            }
        } catch {
            Log.audio.error("Audio session category failed: \(error.localizedDescription)")
        }
    }

    // MARK: notifications (handled on [queue])

    private func onInterruption(_ type: AVAudioSession.InterruptionType?) {
        switch type {
        case .began:
            locked { active = false }
            Log.audio.info("Audio interrupted")
            NotificationCenter.default.post(name: Self.didInterrupt, object: self)
        case .ended:
            // Resume even without .shouldResume: a monitor must keep listening after a call ends.
            Log.audio.info("Audio interruption ended")
            resume()
        default:
            break
        }
    }

    private func onMediaServicesReset() {
        Log.audio.error("Media services were reset")
        locked { active = false }
        resume()
    }

    private func onRouteChange(_ reason: String) {
        locked {
            keepDefaultMode()
            // Headphones unplugged: back to the loudspeaker, never the earpiece.
            if active, session.currentRoute.outputs.contains(where: { $0.portType == .builtInReceiver }) {
                try? session.overrideOutputAudioPort(.speaker)
            }
        }
        Log.audio.info("Audio route changed (\(reason, privacy: .public)): \(self.session.currentRoute.outputs.map(\.portType.rawValue).joined(separator: ","), privacy: .public)")
        NotificationCenter.default.post(name: Self.didChangeRoute, object: self)
    }

    private func resume(attempt: Int = 0) {
        let ok: Bool = locked {
            guard !clients.isEmpty else { return true }
            configure()
            do {
                try session.setActive(true)
                active = true
                return true
            } catch {
                Log.audio.error("Audio session re-activation failed: \(error.localizedDescription)")
                return false
            }
        }
        if ok {
            NotificationCenter.default.post(name: Self.didResume, object: self)
        } else if attempt < 10 {
            // Another app may still hold the session for a moment (e.g. the phone app); retry.
            Self.queue.asyncAfter(deadline: .now() + 1) { self.resume(attempt: attempt + 1) }
        }
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
