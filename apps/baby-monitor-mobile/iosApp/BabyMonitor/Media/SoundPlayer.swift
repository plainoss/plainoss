import AVFoundation
import Foundation

enum AlarmKind: String, Sendable {
    case cry
    case connectionLost
    case warning
    case connected
    case test
}

/// Output-only `AVAudioEngine` synthesizing alarm loops and chimes matching Android's `ToneSynth`.
final class SoundPlayer: @unchecked Sendable {
    static let alarmVibration: [Int64] = [0, 350, 200, 350, 900]

    private let engine = AVAudioEngine()
    private let alarmNode = AVAudioPlayerNode()
    private let chimeNode = AVAudioPlayerNode()
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.sound")
    private static let synthRate = 44_100.0
    private let synthFormat = AVAudioFormat(standardFormatWithSampleRate: SoundPlayer.synthRate, channels: 1)!

    private var alarmKind: AlarmKind?
    private var alarmStartedAt: TimeInterval = 0
    private var rampTimer: DispatchSourceTimer?
    private var chimes = 0
    private var graphReady = false
    private var holdsSession = false
    private var observers: [NSObjectProtocol] = []

    init() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(
            forName: .AVAudioEngineConfigurationChange,
            object: engine,
            queue: nil
        ) { [weak self] _ in
            guard let player = self else { return }
            player.queue.async { player.restart() }
        })
        observers.append(center.addObserver(
            forName: AudioSessionManager.didResume,
            object: nil,
            queue: nil
        ) { [weak self] _ in
            guard let player = self else { return }
            player.queue.async { player.restart() }
        })
    }

    deinit {
        observers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    func startAlarm(kind: AlarmKind) {
        queue.async {
            self.alarmKind = kind
            self.alarmStartedAt = ProcessInfo.processInfo.systemUptime
            self.alarmNode.stop()
            guard self.ensureRunning() else { return }
            self.alarmNode.volume = self.currentRampGain()
            self.alarmNode.scheduleBuffer(self.alarmBuffer(kind), at: nil, options: [.loops])
            self.alarmNode.play()
            self.startRampTimer()
        }
        Task { @MainActor in
            Haptics.shared.startAlarm(Self.alarmVibration)
        }
    }

    func stopAlarm() {
        queue.async {
            self.alarmKind = nil
            self.stopRampTimer()
            if self.graphReady { self.alarmNode.stop() }
            self.stopIfIdle()
        }
        Task { @MainActor in
            Haptics.shared.stopAlarm()
        }
    }

    func chime(kind: AlarmKind) {
        queue.async {
            guard self.ensureRunning() else { return }
            self.chimes += 1
            self.chimeNode.volume = 0.7
            self.chimeNode.scheduleBuffer(self.chimeBuffer(kind), at: nil, options: []) { [weak self] in
                guard let player = self else { return }
                player.queue.async {
                    player.chimes = max(0, player.chimes - 1)
                    player.stopIfIdle()
                }
            }
            if !self.chimeNode.isPlaying { self.chimeNode.play() }
        }
    }

    private func ensureRunning() -> Bool {
        if !graphReady {
            engine.attach(alarmNode)
            engine.attach(chimeNode)
            engine.connect(alarmNode, to: engine.mainMixerNode, format: synthFormat)
            engine.connect(chimeNode, to: engine.mainMixerNode, format: synthFormat)
            graphReady = true
        }
        if !holdsSession {
            guard AudioSessionManager.shared.acquireNow(.sound) else { return false }
            holdsSession = true
        }
        if engine.isRunning { return true }
        do {
            engine.prepare()
            try engine.start()
            return true
        } catch {
            AppLog.audio.error("Sound engine start failed: \(error.localizedDescription, privacy: .public)")
            if alarmKind == nil && chimes == 0 && holdsSession {
                holdsSession = false
                AudioSessionManager.shared.releaseNow(.sound)
            }
            return false
        }
    }

    private func stopIfIdle() {
        guard alarmKind == nil, chimes == 0 else { return }
        if engine.isRunning { engine.stop() }
        if holdsSession {
            holdsSession = false
            AudioSessionManager.shared.releaseNow(.sound)
        }
    }

    private func restart() {
        guard let kind = alarmKind else { return }
        engine.stop()
        guard ensureRunning() else { return }
        alarmNode.stop()
        alarmNode.volume = currentRampGain()
        alarmNode.scheduleBuffer(alarmBuffer(kind), at: nil, options: [.loops])
        alarmNode.play()
    }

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
        let noteLen = Int(rate) * noteMs / 1_000
        let gapLen = Int(rate) * gapMs / 1_000
        let total = freqs.count * (noteLen + gapLen) + Int(rate) * pauseMs / 1_000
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
                let env = min(1.0, Double(i) / attack) * min(1.0, Double(noteLen - i) / release) * exp(-t * 1_000 / decay)
                let v = sin(2 * Double.pi * f * t) + 0.3 * sin(2 * Double.pi * 2 * f * t) + 0.12 * sin(2 * Double.pi * 3 * f * t)
                out[offset + i] = Float(v / 1.42 * env * amplitude)
            }
        }
        return buffer
    }

    private func alarmBuffer(_ kind: AlarmKind) -> AVAudioPCMBuffer {
        switch kind {
        case .connectionLost:
            return phrase([784.0, 988.0, 1175.0, 1568.0], noteMs: 170, gapMs: 30, pauseMs: 450)
        case .cry:
            return phrase([880.0, 1109.0, 1319.0], noteMs: 260, gapMs: 60, pauseMs: 900)
        case .warning:
            return phrase([1047.0, 784.0], noteMs: 300, gapMs: 80, pauseMs: 1_500)
        case .test:
            return phrase([880.0, 1109.0, 1319.0], noteMs: 220, gapMs: 50, pauseMs: 600)
        case .connected:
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
