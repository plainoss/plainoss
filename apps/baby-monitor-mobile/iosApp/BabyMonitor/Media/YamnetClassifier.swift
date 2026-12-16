import BabyMonitorShared
import Foundation
import TensorFlowLiteC

/**
 * YAMNet (AudioSet's 521 classes) through the TensorFlow Lite C API (downloaded into Vendor/, see Vendor/README.md): the nursery's cry
 * detection and what it hears (shared code reads the scores by class index), with the same model file as Android (`androidApp/src/main/assets/yamnet`, bundled from there by
 * project.yml), so both phones decide alike. The microphone queue only copies samples into a ring; twice a second the
 * latest 0.975 s window goes to one utility queue for inference. If the last window is still running, the next is
 * skipped rather than queued.
 *
 * The nursery microphone already arrives as 16 kHz mono (see [PcmResampler]), YAMNet's own rate: no resampling here.
 */
final class YamnetClassifier: NSObject, SoundClassifier {
    static let window = 15_600 // 0.975 s at 16 kHz: YAMNet's input
    static let hop = 8_000 // classify twice a second: windows overlap by half (see AlertDetector)

    /** Guards the ring and the callback (taken briefly on the mic queue); [modelLock] guards the interpreter. */
    private let lock = NSLock()
    private let modelLock = NSLock()
    private var ring = [Int16](repeating: 0, count: YamnetClassifier.window)
    private var ringPos = 0
    private var filled = 0
    private var sinceLast = 0
    private var busy = false
    private var onScores: ((ClassifierScores) -> Void)?
    private let queue = DispatchQueue(label: "app.plainoss.babymonitor.yamnet", qos: .utility)

    private var model: OpaquePointer?
    private var options: OpaquePointer?
    private var interpreter: OpaquePointer?
    private var outputCount = 0
    private let bundle: Bundle

    init(bundle: Bundle = .main) {
        self.bundle = bundle
        super.init()
    }

    func start(onScores: @escaping (ClassifierScores) -> Void) -> Bool {
        modelLock.lock()
        defer { modelLock.unlock() }
        if interpreter == nil {
            do {
                try load()
            } catch {
                // Model missing or unreadable: the nursery reports it can't detect crying.
                Log.audio.error("YAMNet unavailable: \(String(describing: error), privacy: .public)")
                close()
                return false
            }
        }
        lock.lock()
        ringPos = 0; filled = 0; sinceLast = 0; busy = false
        self.onScores = onScores
        lock.unlock()
        return true
    }

    enum LoadError: Error { case noModel, badModel, noInterpreter, allocate, inputSize(Int), outputSize(Int) }

    /** Holds [modelLock]. */
    private func load() throws {
        guard let path = bundle.path(forResource: "yamnet", ofType: "tflite") else { throw LoadError.noModel }
        // Memory-maps the file; the model must outlive the interpreter.
        guard let m = TfLiteModelCreateFromFile(path) else { throw LoadError.badModel }
        model = m
        let opts = TfLiteInterpreterOptionsCreate()
        TfLiteInterpreterOptionsSetNumThreads(opts, 1)
        options = opts
        guard let interp = TfLiteInterpreterCreate(m, opts) else { throw LoadError.noInterpreter }
        interpreter = interp
        guard TfLiteInterpreterAllocateTensors(interp) == kTfLiteOk else { throw LoadError.allocate }
        let inCount = TfLiteTensorByteSize(TfLiteInterpreterGetInputTensor(interp, 0)) / MemoryLayout<Float32>.size
        guard inCount == Self.window else { throw LoadError.inputSize(inCount) }
        outputCount = TfLiteTensorByteSize(TfLiteInterpreterGetOutputTensor(interp, 0)) / MemoryLayout<Float32>.size
        guard outputCount == Int(SoundCategories.shared.CLASSES) else { throw LoadError.outputSize(outputCount) }
    }

    func feed(pcm: KotlinShortArray, count: Int32) {
        let total = min(Int(count), Int(pcm.size))
        guard total > 0 else { return }
        let startOffset = max(0, total - Self.window)
        let take = total - startOffset
        var window: [Float]?
        lock.lock()
        guard onScores != nil else { lock.unlock(); return }
        let first = min(take, Self.window - ringPos)
        ring.withUnsafeMutableBufferPointer { buf in
            let base = buf.baseAddress!
            IosBridge.shared.writeShorts(pcm: pcm, offset: Int32(startOffset), count: Int32(first), dest: base.advanced(by: ringPos))
            if take > first {
                IosBridge.shared.writeShorts(pcm: pcm, offset: Int32(startOffset + first), count: Int32(take - first), dest: base)
            }
        }
        ringPos = (ringPos + take) % Self.window
        window = advanceRingLocked(samples: take)
        lock.unlock()
        if let window { queue.async { [weak self] in self?.classifyAndReport(window) } }
    }

    /** 16 kHz mono 16-bit little-endian PCM. Called on the microphone queue: copies, never blocks on the model. */
    func feed(_ data: Data) {
        let n = data.count / 2
        guard n > 0 else { return }
        var window: [Float]?
        lock.lock()
        guard onScores != nil else { lock.unlock(); return }
        data.withUnsafeBytes { raw in
            let src = raw.bindMemory(to: Int16.self)
            // Only the newest window's worth matters if a large chunk arrives at once.
            for i in max(0, n - Self.window)..<n {
                ring[ringPos] = Int16(littleEndian: src[i])
                ringPos = (ringPos + 1) % Self.window
            }
        }
        window = advanceRingLocked(samples: n)
        lock.unlock()
        if let window { queue.async { [weak self] in self?.classifyAndReport(window) } }
    }

    /** Updates ring counters under [lock] and returns the next 0.975 s window when ready. */
    private func advanceRingLocked(samples: Int) -> [Float]? {
        filled = min(Self.window, filled + samples)
        sinceLast += samples
        guard filled >= Self.window, sinceLast >= Self.hop, !busy else { return nil }
        sinceLast = 0
        busy = true
        let pos = ringPos
        return (0..<Self.window).map { Float(ring[(pos + $0) % Self.window]) / 32768 }
    }

    private func classifyAndReport(_ window: [Float]) {
        defer {
            lock.lock()
            busy = false
            lock.unlock()
        }
        let scores = classifyNow(window)
        lock.lock()
        let callback = onScores
        lock.unlock()
        if let scores { callback?(scores) }
    }

    /** Scores one 0.975 s window of 16 kHz audio in −1..1 on the caller's thread (tests). Nil before [start] or on failure. */
    func classifyNow(_ window: [Float]) -> ClassifierScores? {
        modelLock.lock()
        defer { modelLock.unlock() }
        guard let interp = interpreter, window.count == Self.window else { return nil }
        let input = TfLiteInterpreterGetInputTensor(interp, 0)
        let copied = window.withUnsafeBytes { TfLiteTensorCopyFromBuffer(input, $0.baseAddress, $0.count) }
        guard copied == kTfLiteOk, TfLiteInterpreterInvoke(interp) == kTfLiteOk else {
            Log.audio.error("YAMNet failed")
            return nil
        }
        var scores = Data(count: outputCount * MemoryLayout<Float32>.size)
        let output = TfLiteInterpreterGetOutputTensor(interp, 0)
        guard scores.withUnsafeMutableBytes({ TfLiteTensorCopyToBuffer(output, $0.baseAddress, $0.count) }) == kTfLiteOk else { return nil }
        return ClassifierScores(scores: IosBridge.shared.floatsFrom(data: scores))
    }

    func stop() {
        modelLock.lock()
        lock.lock()
        onScores = nil
        lock.unlock()
        // A window already queued finds no interpreter and does nothing.
        close()
        modelLock.unlock()
    }

    /** Holds [modelLock] (or runs in deinit). */
    private func close() {
        if let interpreter { TfLiteInterpreterDelete(interpreter) }
        interpreter = nil
        if let options { TfLiteInterpreterOptionsDelete(options) }
        options = nil
        if let model { TfLiteModelDelete(model) }
        model = nil
    }

    deinit {
        close()
    }
}
