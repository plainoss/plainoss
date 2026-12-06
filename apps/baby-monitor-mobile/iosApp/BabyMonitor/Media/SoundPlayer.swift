import AVFoundation
import BabyMonitorKit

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
    private var chimes = 0
    private var graphReady = false
    private var holdsSession = false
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

    // MARK: SoundPlatform

    func startAlarm(kind: AlarmKind) {
        queue.async {
            self.alarmKind = kind
            self.alarmNode.stop()
            guard self.ensureRunning() else { return }
            self.alarmNode.volume = 1
            self.alarmNode.scheduleBuffer(self.alarmBuffer(kind), at: nil, options: [.loops])
            self.alarmNode.play()
        }
        // The vibration repeats with the sound, so a phone in a pocket or on silent keeps buzzing.
        let cycle = PlatformKt.ALARM_VIBRATION
        haptics.startAlarm((0..<cycle.size).map { cycle.get(index: $0) })
    }

    func stopAlarm() {
        queue.async {
            self.alarmKind = nil
            if self.graphReady { self.alarmNode.stop() }
            self.stopIfIdle()
        }
        haptics.stopAlarm()
    }

    func chime(kind: AlarmKind) {
        queue.async {
            guard self.ensureRunning() else { return }
            self.chimes += 1
            self.chimeNode.volume = 0.8
            self.chimeNode.scheduleBuffer(self.chimeBuffer(kind), at: nil, options: [.interrupts]) { [weak self] in
                self?.queue.asyncAfter(deadline: .now() + 0.2) {
                    guard let self else { return }
                    self.chimes = max(0, self.chimes - 1)
                    self.stopIfIdle()
                }
            }
            self.chimeNode.play()
        }
        haptics.vibrate([0, 120, 80, 120])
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

    private func ensureRunning() -> Bool {
        prepareGraph()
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
            Log.audio.error("Sound engine start failed: \(error.localizedDescription)")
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

    /** After an interruption or a route change the engine stops; start it again with what was playing. */
    private func restart() {
        guard let kind = alarmKind else { return }
        engine.stop()
        guard ensureRunning() else { return }
        alarmNode.stop()
        alarmNode.scheduleBuffer(alarmBuffer(kind), at: nil, options: [.loops])
        alarmNode.play()
    }

    // MARK: synthesis

    /** A note with a soft attack and decay, a little second harmonic for warmth. */
    private struct Note {
        let freq: Double
        let start: Double
        let length: Double
        let gain: Double
    }

    private func render(_ notes: [Note], total: Double) -> AVAudioPCMBuffer {
        let rate = Self.synthRate
        let frames = AVAudioFrameCount(total * rate)
        let buffer = AVAudioPCMBuffer(pcmFormat: synthFormat, frameCapacity: frames)!
        buffer.frameLength = frames
        let out = buffer.floatChannelData![0]
        for i in 0..<Int(frames) { out[i] = 0 }
        for note in notes {
            let start = Int(note.start * rate)
            let count = Int(note.length * rate)
            let attack = 0.012 * rate
            for n in 0..<count where start + n < Int(frames) {
                let t = Double(n) / rate
                let env = min(1, Double(n) / attack) * exp(-3.2 * t / note.length)
                let phase = 2 * Double.pi * note.freq * t
                let s = sin(phase) + 0.28 * sin(2 * phase) + 0.08 * sin(3 * phase)
                out[start + n] += Float(note.gain * env * s / 1.36)
            }
        }
        for i in 0..<Int(frames) { out[i] = max(-1, min(1, out[i])) }
        return buffer
    }

    /**
     * Alarm patterns, each a loop. Crying: a bright rising triad, repeated urgently. Connection lost: a falling
     * two-tone that sounds clearly different. Warning (low battery, no cry detection): two low beeps and a longer pause.
     */
    private func alarmBuffer(_ kind: AlarmKind) -> AVAudioPCMBuffer {
        switch kind {
        case .connectionLost:
            return render([
                Note(freq: 1318.5, start: 0.0, length: 0.32, gain: 0.95),
                Note(freq: 987.8, start: 0.34, length: 0.32, gain: 0.95),
                Note(freq: 1318.5, start: 0.7, length: 0.32, gain: 0.95),
                Note(freq: 987.8, start: 1.04, length: 0.32, gain: 0.95),
            ], total: 1.8)
        case .warning:
            return render([
                Note(freq: 659.3, start: 0.0, length: 0.22, gain: 0.8),
                Note(freq: 659.3, start: 0.3, length: 0.22, gain: 0.8),
            ], total: 2.0)
        default:
            return render([
                Note(freq: 1046.5, start: 0.0, length: 0.16, gain: 0.9),
                Note(freq: 1318.5, start: 0.14, length: 0.16, gain: 0.9),
                Note(freq: 1568.0, start: 0.28, length: 0.3, gain: 0.95),
                Note(freq: 1046.5, start: 0.62, length: 0.16, gain: 0.9),
                Note(freq: 1318.5, start: 0.76, length: 0.16, gain: 0.9),
                Note(freq: 1568.0, start: 0.9, length: 0.3, gain: 0.95),
            ], total: 1.6)
        }
    }

    private func chimeBuffer(_ kind: AlarmKind) -> AVAudioPCMBuffer {
        switch kind {
        case .warning:
            return render([Note(freq: 784.0, start: 0, length: 0.5, gain: 0.6), Note(freq: 659.3, start: 0.22, length: 0.7, gain: 0.6)], total: 1.0)
        case .connected:
            return render([Note(freq: 784.0, start: 0, length: 0.4, gain: 0.5), Note(freq: 1046.5, start: 0.2, length: 0.6, gain: 0.5)], total: 0.9)
        default:
            return render([
                Note(freq: 1046.5, start: 0, length: 0.6, gain: 0.55),
                Note(freq: 1318.5, start: 0.18, length: 0.6, gain: 0.55),
                Note(freq: 1568.0, start: 0.36, length: 0.9, gain: 0.55),
            ], total: 1.3)
        }
    }
}
