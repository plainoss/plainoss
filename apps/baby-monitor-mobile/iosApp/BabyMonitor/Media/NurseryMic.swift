import AVFoundation
import BabyMonitorCore
import Foundation

/// Converts captured audio (any rate, any channel count, Float32) to 16 kHz mono Int16 PCM.
final class PcmResampler: @unchecked Sendable {
    static let outputRate = 16_000.0
    private let outputFormat = AVAudioFormat(
        commonFormat: .pcmFormatInt16,
        sampleRate: PcmResampler.outputRate,
        channels: 1,
        interleaved: true
    )!
    private let lock = NSLock()
    private var converter: AVAudioConverter?
    private var inputFormat: AVAudioFormat?

    func convert(_ input: AVAudioPCMBuffer) -> Data? {
        guard input.frameLength > 0 else { return nil }
        let mono = Self.downmix(input)
        lock.lock()
        defer { lock.unlock() }
        if inputFormat != mono.format {
            inputFormat = mono.format
            converter = AVAudioConverter(from: mono.format, to: outputFormat)
            converter?.sampleRateConverterQuality = AVAudioQuality.medium.rawValue
        }
        guard let converter else { return nil }
        let capacity = AVAudioFrameCount(Double(mono.frameLength) * Self.outputRate / mono.format.sampleRate) + 32
        guard let out = AVAudioPCMBuffer(pcmFormat: outputFormat, frameCapacity: capacity) else { return nil }
        nonisolated(unsafe) var fed = false
        nonisolated(unsafe) let inputBuffer = mono
        var error: NSError?
        let status = converter.convert(to: out, error: &error) { _, inputStatus in
            if fed {
                inputStatus.pointee = .noDataNow
                return nil
            }
            fed = true
            inputStatus.pointee = .haveData
            return inputBuffer
        }
        guard status != .error, out.frameLength > 0, let samples = out.int16ChannelData else { return nil }
        return Data(bytes: samples[0], count: Int(out.frameLength) * 2)
    }

    static func downmix(_ input: AVAudioPCMBuffer) -> AVAudioPCMBuffer {
        let channels = Int(input.format.channelCount)
        guard channels > 1,
              let src = input.floatChannelData,
              let format = AVAudioFormat(
                  commonFormat: .pcmFormatFloat32,
                  sampleRate: input.format.sampleRate,
                  channels: 1,
                  interleaved: false
              ),
              let out = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: input.frameLength) else {
            return input
        }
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

/// Taps WebRTC's microphone input node before processing so YAMNet receives uncolored 16 kHz mono audio.
final class InputTap: @unchecked Sendable {
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.mic", qos: .userInitiated)
    private let lock = NSLock()
    private var sink: (@Sendable (Data) -> Void)?
    private weak var node: AVAudioNode?
    private let resampler = PcmResampler()
    private var lastBufferAt = Date.distantPast

    func setSink(_ sink: (@Sendable (Data) -> Void)?) {
        lock.lock()
        self.sink = sink
        lock.unlock()
    }

    var lastFrameAt: Date {
        lock.lock()
        defer { lock.unlock() }
        return lastBufferAt
    }

    func install(on source: AVAudioNode, format: AVAudioFormat) {
        remove()
        source.installTap(onBus: 0, bufferSize: 1_600, format: format) { [weak self] buffer, _ in
            self?.onBuffer(buffer)
        }
        lock.lock()
        node = source
        lock.unlock()
        AppLog.audio.info("Mic tap on WebRTC input: \(format.sampleRate, privacy: .public) Hz, \(format.channelCount) ch")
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
        guard let sink, let pcm = resampler.convert(buffer) else { return }
        queue.async { sink(pcm) }
    }
}

/// Sliding-window 16 kHz PCM accumulator feeding `YamnetClassifier` with 15,600-sample frames at 8,000-sample hops.
final class NurseryMic: @unchecked Sendable {
    private let classifier: YamnetClassifier
    private let lock = NSLock()
    private var ring: [Float] = []
    private var onScores: (@Sendable (ClassifierScores) -> Void)?

    init(classifier: YamnetClassifier = YamnetClassifier()) {
        self.classifier = classifier
        ring.reserveCapacity(YamnetClassifier.windowSize * 2)
    }

    func start(onScores: @escaping @Sendable (ClassifierScores) -> Void) throws {
        try classifier.load()
        lock.lock()
        self.onScores = onScores
        ring.removeAll(keepingCapacity: true)
        lock.unlock()
    }

    func stop() {
        lock.lock()
        onScores = nil
        ring.removeAll(keepingCapacity: true)
        lock.unlock()
    }

    func ingest(pcm16Data: Data) {
        let count = pcm16Data.count / 2
        guard count > 0 else { return }
        var window: [Float]?
        var callback: (@Sendable (ClassifierScores) -> Void)?
        pcm16Data.withUnsafeBytes { raw in
            guard let samples = raw.bindMemory(to: Int16.self).baseAddress else { return }
            lock.lock()
            for i in 0..<count {
                ring.append(Float(samples[i]) / Float(Int16.max))
            }
            if ring.count >= YamnetClassifier.windowSize {
                window = Array(ring.prefix(YamnetClassifier.windowSize))
                ring.removeFirst(min(YamnetClassifier.hopSize, ring.count))
                callback = onScores
            }
            lock.unlock()
        }
        guard let window, let callback, let scores = classifier.classify(window) else { return }
        callback(scores)
    }
}
