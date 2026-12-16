import AVFoundation
import BabyMonitorShared

/** Converts captured audio (any rate, any channel count, float) to 16 kHz mono 16-bit PCM. */
final class PcmResampler {
    static let outputRate = 16_000.0
    private let outputFormat = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: PcmResampler.outputRate, channels: 1, interleaved: true)!
    private var converter: AVAudioConverter?
    private var inputFormat: AVAudioFormat?

    /** [input] must be deinterleaved Float32. Returns little-endian Int16 bytes. */
    func convert(_ input: AVAudioPCMBuffer) -> Data? {
        guard input.frameLength > 0 else { return nil }
        let mono = Self.downmix(input)
        if inputFormat != mono.format {
            inputFormat = mono.format
            converter = AVAudioConverter(from: mono.format, to: outputFormat)
            converter?.sampleRateConverterQuality = AVAudioQuality.medium.rawValue
        }
        guard let converter else { return nil }
        let capacity = AVAudioFrameCount(Double(mono.frameLength) * Self.outputRate / mono.format.sampleRate) + 32
        guard let out = AVAudioPCMBuffer(pcmFormat: outputFormat, frameCapacity: capacity) else { return nil }
        var fed = false
        var error: NSError?
        let status = converter.convert(to: out, error: &error) { _, inputStatus in
            if fed {
                inputStatus.pointee = .noDataNow
                return nil
            }
            fed = true
            inputStatus.pointee = .haveData
            return mono
        }
        guard status != .error, out.frameLength > 0, let samples = out.int16ChannelData else { return nil }
        return Data(bytes: samples[0], count: Int(out.frameLength) * 2)
    }

    /** Averages all channels into one (deinterleaved Float32 in, mono Float32 out). */
    static func downmix(_ input: AVAudioPCMBuffer) -> AVAudioPCMBuffer {
        let channels = Int(input.format.channelCount)
        guard channels > 1, let src = input.floatChannelData,
              let format = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: input.format.sampleRate, channels: 1, interleaved: false),
              let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: input.frameLength) else { return input }
        out.frameLength = input.frameLength
        let dst = out.floatChannelData![0]
        let n = Int(input.frameLength)
        let scale = 1 / Float(channels)
        for i in 0..<n {
            var sum: Float = 0
            for c in 0..<channels { sum += src[c][i] }
            dst[i] = sum * scale
        }
        return out
    }
}

/**
 * Taps the microphone inside WebRTC's own AVAudioEngine (LiveKit's audio device), so the nursery's cry detection
 * hears the same microphone whether or not a call runs. WebRTC's audio device owns the microphone for the whole
 * nursery session: [WebRtcMedia] starts its recording without a call (`initAndStartRecording`) and calls simply add
 * senders to it. No hand-over between recorders, no gap, one microphone client.
 *
 * The tap sits on the input node, before any processing (no gain control, no noise suppression), so levels mean
 * the same thing all night.
 */
final class InputTap {
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.mic", qos: .userInitiated)
    private let lock = NSLock()
    private var sink: ((Data) -> Void)?
    private weak var node: AVAudioNode?
    private let resampler = PcmResampler()
    private var lastBufferAt = Date.distantPast

    /** Sets (or clears) who receives 16 kHz mono PCM. */
    func setSink(_ sink: ((Data) -> Void)?) {
        lock.lock()
        self.sink = sink
        lock.unlock()
    }

    var lastFrameAt: Date {
        lock.lock()
        defer { lock.unlock() }
        return lastBufferAt
    }

    /** Called while WebRTC wires its engine's input: [source] is the microphone (input node). */
    func install(on source: AVAudioNode, format: AVAudioFormat) {
        remove()
        source.installTap(onBus: 0, bufferSize: 1600, format: format) { [weak self] buffer, _ in
            self?.onBuffer(buffer)
        }
        lock.lock()
        node = source
        lock.unlock()
        Log.audio.info("Mic tap on WebRTC input: \(format.sampleRate, privacy: .public) Hz, \(format.channelCount) ch")
    }

    func remove() {
        lock.lock()
        let old = node
        node = nil
        lock.unlock()
        old?.removeTap(onBus: 0)
    }

    private func onBuffer(_ buffer: AVAudioPCMBuffer) {
        lock.lock()
        lastBufferAt = Date()
        let sink = self.sink
        lock.unlock()
        // Tap blocks run on their own (non-real-time) thread and the buffer is only valid during the call:
        // resample here, deliver on the queue so the detector never holds up capture.
        guard let sink, let pcm = resampler.convert(buffer) else { return }
        queue.async { sink(pcm) }
    }
}

/**
 * Fallback recorder for when WebRTC's audio device can't record (it never should): a plain AVAudioEngine input tap.
 * Only used while no call runs, because two recorders on one microphone don't mix well.
 */
final class EngineMicCapture {
    private let engine = AVAudioEngine()
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.enginemic", qos: .userInitiated)
    private let resampler = PcmResampler()
    private(set) var running = false

    func start(_ sink: @escaping (Data) -> Void) -> Bool {
        guard !running else { return true }
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            Log.audio.error("No microphone input available")
            return false
        }
        input.installTap(onBus: 0, bufferSize: 4096, format: format) { [queue, resampler] buffer, _ in
            guard let pcm = resampler.convert(buffer) else { return }
            queue.async { sink(pcm) }
        }
        do {
            engine.prepare()
            try engine.start()
            running = true
            return true
        } catch {
            Log.audio.error("Fallback recorder failed: \(error.localizedDescription)")
            input.removeTap(onBus: 0)
            return false
        }
    }

    func stop() {
        guard running else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        running = false
    }
}
