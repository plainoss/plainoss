import AVFoundation
import BabyMonitorShared

/**
 * The alarm and chimes (parent). One output-only AVAudioEngine, separate from the
 * WebRTC audio; it runs inside the app's playAndRecord session, so the ring/silent switch doesn't mute the alarm.
 * All engine work runs on its own serial queue; the calls return at once.
 */
final class SoundPlayer: NSObject, SoundPlatform {
    private let engine = AVAudioEngine()
    private let alarmNode = AVAudioPlayerNode()
    private let chimeNode = AVAudioPlayerNode()
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.sound")
    private let haptics: Haptics
    private static let synthRate = 44_100.0
    private let synthFormat = AVAudioFormat(standardFormatWithSampleRate: SoundPlayer.synthRate, channels: 1)!

    private var alarmKind: AlarmKind?
    private var alarmStartedAt: TimeInterval = 0
    private var rampTimer: DispatchSourceTimer?
    private var chimes = 0
    private var chimeGeneration: UInt64 = 0
    private var graphReady = false
    private var holdsAlarmSession = false
    private var holdsChimeSession = false
    private var observers: [NSObjectProtocol] = []

    init(haptics: Haptics) {
        self.haptics = haptics
        super.init()
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: nil) { [weak self] _ in
            self?.queue.async { self?.restart() }
        })
        observers.append(center.addObserver(forName: AudioSessionManager.didResume, object: nil, queue: nil) { [weak self] _ in
            self?.queue.async { self?.restart() }
        })
    }

    deinit {
        let center = NotificationCenter.default
        for observer in observers {
            center.removeObserver(observer)
        }
        observers.removeAll()
        stopRampTimer()
        let engine = self.engine
        let alarmNode = self.alarmNode
        let chimeNode = self.chimeNode
        let graphReady = self.graphReady
        let holdsAlarm = self.holdsAlarmSession
        let holdsChime = self.holdsChimeSession
        if graphReady || holdsAlarm || holdsChime {
            queue.async {
                if graphReady {
                    alarmNode.stop()
                    chimeNode.stop()
                }
                if engine.isRunning {
                    engine.stop()
                }
                if holdsAlarm {
                    AudioSessionManager.shared.releaseNow(.sound)
                }
                if holdsChime {
                    AudioSessionManager.shared.releaseNow(.chime)
                }
            }
        }
    }

    // MARK: SoundPlatform

    func startAlarm(kind: AlarmKind) {
        queue.async {
            self.alarmKind = kind
            self.alarmStartedAt = ProcessInfo.processInfo.systemUptime
            self.alarmNode.stop()
            guard self.ensureRunning(client: .sound) else { return }
            self.alarmNode.volume = self.currentRampGain()
            self.alarmNode.scheduleBuffer(self.alarmBuffer(kind), at: nil, options: [.loops])
            self.alarmNode.play()
            self.startRampTimer()
        }
        // The vibration repeats with the sound, so a phone in a pocket or on silent keeps buzzing.
        let cycle = PlatformKt.ALARM_VIBRATION
        haptics.startAlarm((0..<cycle.size).map { cycle.get(index: $0) })
    }

    func stopAlarm() {
        queue.async {
            self.alarmKind = nil
            self.stopRampTimer()
            if self.graphReady { self.alarmNode.stop() }
            self.stopIfIdle()
        }
        haptics.stopAlarm()
    }

    /** Stops all alarm/chime playback, releases audio session clients on [queue], and invokes [completion]. */
    func stopAndDrain(completion: @escaping () -> Void) {
        queue.async {
            self.alarmKind = nil
            self.chimes = 0
            self.chimeGeneration &+= 1
            self.stopRampTimer()
            if self.graphReady {
                self.alarmNode.stop()
                self.chimeNode.stop()
            }
            self.stopIfIdle()
            completion()
        }
        haptics.stopAlarm()
    }

    func chime(kind: AlarmKind) {
        queue.async {
            guard self.ensureRunning(client: .chime) else { return }
            self.chimes += 1
            let generation = self.chimeGeneration
            self.chimeNode.volume = 1
            self.chimeNode.scheduleBuffer(self.chimeBuffer(kind), at: nil, options: [.interrupts]) { [weak self] in
                self?.queue.asyncAfter(deadline: .now() + 0.2) {
                    guard let self, self.chimeGeneration == generation else { return }
                    self.chimes = max(0, self.chimes - 1)
                    self.stopIfIdle()
                }
            }
            self.chimeNode.play()
        }
        haptics.vibrate([0, 60])
    }

    // MARK: engine

    /**
     * Builds the graph on first use (sound queue). It touches the output device, so it never runs at launch or on
     * the main thread: an app that never plays a sound never pays for it.
     */
    private func prepareGraph() {
        guard !graphReady else { return }
        graphReady = true
        engine.attach(alarmNode)
        engine.attach(chimeNode)
        engine.connect(alarmNode, to: engine.mainMixerNode, format: synthFormat)
        engine.connect(chimeNode, to: engine.mainMixerNode, format: synthFormat)
    }

    private func ensureRunning(client: AudioSessionManager.Client) -> Bool {
        prepareGraph()
        switch client {
        case .sound:
            if !holdsAlarmSession {
                guard AudioSessionManager.shared.acquireNow(.sound) else { return false }
                holdsAlarmSession = true
            }
        case .chime:
            if !holdsChimeSession {
                guard AudioSessionManager.shared.acquireNow(.chime) else { return false }
                holdsChimeSession = true
            }
        default:
            break
        }
        if engine.isRunning { return true }
        do {
            engine.prepare()
            try engine.start()
            return true
        } catch {
            Log.audio.error("Sound engine start failed: \(error.localizedDescription)")
            return false
        }
    }

    private func stopIfIdle() {
        if alarmKind == nil && holdsAlarmSession {
            holdsAlarmSession = false
            AudioSessionManager.shared.releaseNow(.sound)
        }
        if chimes == 0 && holdsChimeSession {
            holdsChimeSession = false
            AudioSessionManager.shared.releaseNow(.chime)
        }
        guard alarmKind == nil, chimes == 0 else { return }
        if engine.isRunning { engine.stop() }
    }

    /** After an interruption or a route change the engine stops; start it again with what was playing. */
    private func restart() {
        guard let kind = alarmKind else { return }
        engine.stop()
        guard ensureRunning(client: .sound) else { return }
        alarmNode.stop()
        alarmNode.volume = currentRampGain()
        alarmNode.scheduleBuffer(alarmBuffer(kind), at: nil, options: [.loops])
        alarmNode.play()
    }

    /** Alarm loudness after [alarmStartedAt]: starts gentle (0.25) and grows to full volume over 20 s, matching ToneSynth.rampGain. */
    private func currentRampGain() -> Float {
        let elapsed = max(0, ProcessInfo.processInfo.systemUptime - alarmStartedAt)
        return Float(0.25 + 0.75 * min(1.0, elapsed / 20.0))
    }

    private func startRampTimer() {
        stopRampTimer()
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + .milliseconds(250), repeating: .milliseconds(250))
        timer.setEventHandler { [weak self] in
            guard let self, self.alarmKind != nil else {
                self?.stopRampTimer()
                return
            }
            let gain = self.currentRampGain()
            self.alarmNode.volume = gain
            if gain >= 1.0 { self.stopRampTimer() }
        }
        rampTimer = timer
        timer.resume()
    }

    private func stopRampTimer() {
        rampTimer?.cancel()
        rampTimer = nil
    }

    // MARK: synthesis

    /** Synthesises a phrase of bell-like notes matching Android's `ToneSynth.phrase`. */
    private func phrase(
        _ freqs: [Double],
        noteMs: Int,
        gapMs: Int,
        pauseMs: Int,
        decayMs: Double? = nil,
        amplitude: Double = 0.8
    ) -> AVAudioPCMBuffer {
        let rate = Self.synthRate
        let decay = decayMs ?? Double(noteMs) * 0.6
        let noteLen = Int(rate) * noteMs / 1000
        let gapLen = Int(rate) * gapMs / 1000
        let total = freqs.count * (noteLen + gapLen) + Int(rate) * pauseMs / 1000
        let frames = AVAudioFrameCount(total)
        let buffer = AVAudioPCMBuffer(pcmFormat: synthFormat, frameCapacity: frames)!
        buffer.frameLength = frames
        let out = buffer.floatChannelData![0]
        for i in 0..<total { out[i] = 0 }
        let attack = rate * 0.006
        let release = rate * 0.012
        for (idx, f) in freqs.enumerated() {
            let offset = idx * (noteLen + gapLen)
            for i in 0..<noteLen {
                let t = Double(i) / rate
                let env = min(1.0, Double(i) / attack) * min(1.0, Double(noteLen - i) / release) * exp(-t * 1000 / decay)
                let v = sin(2 * Double.pi * f * t) + 0.3 * sin(2 * Double.pi * 2 * f * t) + 0.12 * sin(2 * Double.pi * 3 * f * t)
                out[offset + i] = Float(v / 1.42 * env * amplitude)
            }
        }
        return buffer
    }

    /**
     * Alarm patterns, each a loop (matching `ToneSynth.alarmCycle`):
     * - `.connectionLost`: rising four-note phrase (784, 988, 1175, 1568 Hz), most urgent.
     * - `.cry`: A-major triad (880, 1109, 1319 Hz).
     * - `.warning`: falling two-tone (1047, 784 Hz).
     * - `.test`: brisk A-major triad (880, 1109, 1319 Hz).
     */
    private func alarmBuffer(_ kind: AlarmKind) -> AVAudioPCMBuffer {
        switch kind {
        case .connectionLost:
            return phrase([784.0, 988.0, 1175.0, 1568.0], noteMs: 170, gapMs: 30, pauseMs: 450)
        case .cry:
            return phrase([880.0, 1109.0, 1319.0], noteMs: 260, gapMs: 60, pauseMs: 900)
        case .warning:
            return phrase([1047.0, 784.0], noteMs: 300, gapMs: 80, pauseMs: 1500)
        case .test:
            return phrase([880.0, 1109.0, 1319.0], noteMs: 220, gapMs: 50, pauseMs: 600)
        default:
            return chimeBuffer(kind)
        }
    }

    private func chimeBuffer(_ kind: AlarmKind) -> AVAudioPCMBuffer {
        switch kind {
        case .warning:
            return phrase([1047.0, 784.0], noteMs: 260, gapMs: 40, pauseMs: 200, decayMs: 220.0)
        case .connected:
            return phrase([784.0, 1047.0], noteMs: 200, gapMs: 30, pauseMs: 200, decayMs: 180.0)
        default:
            return phrase([1319.0, 1760.0], noteMs: 240, gapMs: 40, pauseMs: 200, decayMs: 220.0)
        }
    }
}
