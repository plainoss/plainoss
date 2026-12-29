import BabyMonitorCore
import Foundation
import TensorFlowLiteC

/// On-device YAMNet (521 AudioSet classes) via TensorFlowLiteC using `specs/baby-monitor/assets/yamnet.tflite`.
final class YamnetClassifier: @unchecked Sendable {
    static let windowSize = 15_600
    static let hopSize = 8_000

    private let lock = NSLock()
    private var model: OpaquePointer?
    private var options: OpaquePointer?
    private var interpreter: OpaquePointer?
    private var outputCount = 0
    private let bundle: Bundle

    enum LoadError: Error {
        case missingModel
        case badModel
        case interpreterFailed
        case allocateFailed
        case badInputSize(Int)
        case badOutputSize(Int)
    }

    init(bundle: Bundle = .main) {
        self.bundle = bundle
    }

    var isLoaded: Bool {
        lock.lock()
        defer { lock.unlock() }
        return interpreter != nil
    }

    func load() throws {
        lock.lock()
        defer { lock.unlock() }
        guard interpreter == nil else { return }
        guard let path = bundle.path(forResource: "yamnet", ofType: "tflite") else {
            throw LoadError.missingModel
        }
        guard let m = TfLiteModelCreateFromFile(path) else {
            throw LoadError.badModel
        }
        model = m
        let opts = TfLiteInterpreterOptionsCreate()
        TfLiteInterpreterOptionsSetNumThreads(opts, 1)
        options = opts
        guard let interp = TfLiteInterpreterCreate(m, opts) else {
            closeLocked()
            throw LoadError.interpreterFailed
        }
        interpreter = interp
        guard TfLiteInterpreterAllocateTensors(interp) == kTfLiteOk else {
            closeLocked()
            throw LoadError.allocateFailed
        }
        let inCount = TfLiteTensorByteSize(TfLiteInterpreterGetInputTensor(interp, 0)) / MemoryLayout<Float32>.size
        guard inCount == Self.windowSize else {
            closeLocked()
            throw LoadError.badInputSize(inCount)
        }
        outputCount = TfLiteTensorByteSize(TfLiteInterpreterGetOutputTensor(interp, 0)) / MemoryLayout<Float32>.size
        guard outputCount == SoundCategories.classes else {
            closeLocked()
            throw LoadError.badOutputSize(outputCount)
        }
    }

    func classify(_ samples: [Float]) -> ClassifierScores? {
        lock.lock()
        defer { lock.unlock() }
        guard let interp = interpreter, samples.count == Self.windowSize else { return nil }
        let input = TfLiteInterpreterGetInputTensor(interp, 0)
        let copied = samples.withUnsafeBytes { TfLiteTensorCopyFromBuffer(input, $0.baseAddress, $0.count) }
        guard copied == kTfLiteOk, TfLiteInterpreterInvoke(interp) == kTfLiteOk else { return nil }
        var out = [Float](repeating: 0, count: outputCount)
        let output = TfLiteInterpreterGetOutputTensor(interp, 0)
        let read = out.withUnsafeMutableBytes { TfLiteTensorCopyToBuffer(output, $0.baseAddress, $0.count) }
        guard read == kTfLiteOk else { return nil }
        return ClassifierScores(scores: out)
    }

    func close() {
        lock.lock()
        defer { lock.unlock() }
        closeLocked()
    }

    private func closeLocked() {
        if let interpreter { TfLiteInterpreterDelete(interpreter) }
        interpreter = nil
        if let options { TfLiteInterpreterOptionsDelete(options) }
        options = nil
        if let model { TfLiteModelDelete(model) }
        model = nil
    }

    deinit {
        closeLocked()
    }
}
