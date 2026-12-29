import AVFoundation
import LiveKitWebRTC

/// Manages the app's single `AVAudioSession` (`playAndRecord`, default mode for uncolored room levels,
/// loudspeaker default, Bluetooth allowed). All blocking calls execute on `AudioSessionManager.queue`.
final class AudioSessionManager: @unchecked Sendable {
    static let shared = AudioSessionManager()

    static let queue = DispatchQueue(label: "app.plainoss.babymonitor.audio", qos: .userInitiated)

    static let didResume = Notification.Name("app.plainoss.babymonitor.audioSessionDidResume")
    static let didInterrupt = Notification.Name("app.plainoss.babymonitor.audioSessionDidInterrupt")
    static let didChangeRoute = Notification.Name("app.plainoss.babymonitor.audioSessionDidChangeRoute")

    enum Client: Hashable, Sendable {
        case nursery, parent, sound, call
    }

    private let session = AVAudioSession.sharedInstance()
    private let lock = NSRecursiveLock()
    private var clients = Set<Client>()
    private var active = false
    private var observers: [NSObjectProtocol] = []
    private var modeFixes: [Date] = []

    private init() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: session,
            queue: nil
        ) { [weak self] note in
            guard let self else { return }
            let type = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt)
                .flatMap(AVAudioSession.InterruptionType.init(rawValue:))
            Self.queue.async { self.onInterruption(type) }
        })
        observers.append(center.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification,
            object: session,
            queue: nil
        ) { [weak self] _ in
            guard let self else { return }
            Self.queue.async { self.onMediaServicesReset() }
        })
        observers.append(center.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: session,
            queue: nil
        ) { [weak self] note in
            guard let self else { return }
            let reason = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).map { "\($0)" } ?? "?"
            Self.queue.async { self.onRouteChange(reason) }
        })
    }

    func acquire(_ client: Client) {
        Self.queue.async { _ = self.acquireNow(client) }
    }

    func release(_ client: Client) {
        Self.queue.async { self.releaseNow(client) }
    }

    func acquireNow(_ client: Client) -> Bool {
        dispatchPrecondition(condition: .notOnQueue(.main))
        return locked {
            clients.insert(client)
            if active { return true }
            configure()
            do {
                try session.setActive(true)
                active = true
                AppLog.audio.info("Audio session active for \(String(describing: client), privacy: .public)")
            } catch {
                AppLog.audio.error("Audio session activation failed: \(error.localizedDescription, privacy: .public)")
            }
            return active
        }
    }

    func releaseNow(_ client: Client) {
        dispatchPrecondition(condition: .notOnQueue(.main))
        locked {
            clients.remove(client)
            guard clients.isEmpty, active else { return }
            do {
                try session.setActive(false, options: .notifyOthersOnDeactivation)
                AppLog.audio.info("Audio session inactive")
            } catch {
                AppLog.audio.info("Audio session deactivation: \(error.localizedDescription, privacy: .public)")
            }
            active = false
        }
    }

    func ensureActive() {
        dispatchPrecondition(condition: .notOnQueue(.main))
        locked {
            guard !clients.isEmpty, !active else { return }
            configure()
            active = (try? session.setActive(true)) != nil
        }
    }

    private var options: AVAudioSession.CategoryOptions {
        [.defaultToSpeaker, .allowBluetoothA2DP, AVAudioSession.CategoryOptions(rawValue: 0x4)]
    }

    func alignWebRtcConfiguration() {
        let config = LKRTCAudioSessionConfiguration.webRTC()
        config.category = AVAudioSession.Category.playAndRecord.rawValue
        config.mode = AVAudioSession.Mode.default.rawValue
        config.categoryOptions = options
        LKRTCAudioSessionConfiguration.setWebRTC(config)
    }

    private func keepDefaultMode() {
        guard active, session.mode != .default else { return }
        let now = Date()
        modeFixes = modeFixes.filter { now.timeIntervalSince($0) < 60 }
        guard modeFixes.count < 3 else { return }
        modeFixes.append(now)
        AppLog.audio.info("Audio session mode was \(self.session.mode.rawValue, privacy: .public); restoring default")
        configure()
    }

    private func configure() {
        do {
            try session.setCategory(.playAndRecord, mode: .default, options: options)
            try? session.setPreferredIOBufferDuration(0.02)
            try? session.overrideOutputAudioPort(.none)
            if session.currentRoute.outputs.contains(where: { $0.portType == .builtInReceiver }) {
                try? session.overrideOutputAudioPort(.speaker)
            }
        } catch {
            AppLog.audio.error("Audio session category failed: \(error.localizedDescription, privacy: .public)")
        }
    }

    private func onInterruption(_ type: AVAudioSession.InterruptionType?) {
        switch type {
        case .began:
            locked { active = false }
            AppLog.audio.info("Audio interrupted")
            NotificationCenter.default.post(name: Self.didInterrupt, object: self)
        case .ended:
            AppLog.audio.info("Audio interruption ended")
            resume()
        default:
            break
        }
    }

    private func onMediaServicesReset() {
        AppLog.audio.error("Media services were reset")
        locked { active = false }
        resume()
    }

    private func onRouteChange(_ reason: String) {
        locked {
            keepDefaultMode()
            if active, session.currentRoute.outputs.contains(where: { $0.portType == .builtInReceiver }) {
                try? session.overrideOutputAudioPort(.speaker)
            }
        }
        let outputs = session.currentRoute.outputs.map(\.portType.rawValue).joined(separator: ",")
        AppLog.audio.info("Audio route changed (\(reason, privacy: .public)): \(outputs, privacy: .public)")
        NotificationCenter.default.post(name: Self.didChangeRoute, object: self)
    }

    private func resume(attempt: Int = 0) {
        let shouldPost: Bool? = locked {
            guard !clients.isEmpty else { return nil }
            configure()
            do {
                try session.setActive(true)
                active = true
                return true
            } catch {
                AppLog.audio.error("Audio session re-activation failed: \(error.localizedDescription, privacy: .public)")
                return false
            }
        }
        guard let ok = shouldPost else { return }
        if ok {
            NotificationCenter.default.post(name: Self.didResume, object: self)
        } else if attempt < 10 {
            Self.queue.asyncAfter(deadline: .now() + 1) { self.resume(attempt: attempt + 1) }
        }
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
