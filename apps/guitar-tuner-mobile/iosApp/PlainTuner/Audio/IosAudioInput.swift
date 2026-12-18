@preconcurrency import AVFoundation
import Dispatch
import Foundation
import os

enum AudioInputError: Error, Sendable {
    case unavailable
    case routeChanged
}

protocol AudioCapturing: Sendable {
    var sampleRate: Int { get }
    func samples(chunkSize: Int) -> AsyncThrowingStream<[Float], Error>
    func stop()
}

/// Real-time safe pre-allocated ring buffer written from CoreAudio's tap thread and drained on a serial queue.
private final class AudioRingSink: @unchecked Sendable {
    private struct State {
        var buffer: [Float]
        let capacity: Int
        var readPos: Int = 0
        var writePos: Int = 0
        var count: Int = 0
        var stopped: Bool = false
    }

    private let lock: OSAllocatedUnfairLock<State>
    private let chunkSize: Int
    private let gainMultiplier: Float
    private let source: DispatchSourceUserDataAdd
    private let continuation: AsyncThrowingStream<[Float], Error>.Continuation

    init(
        capacity: Int,
        chunkSize: Int,
        gainMultiplier: Float,
        drainQueue: DispatchQueue,
        continuation: AsyncThrowingStream<[Float], Error>.Continuation
    ) {
        self.chunkSize = max(1, chunkSize)
        self.gainMultiplier = gainMultiplier
        self.continuation = continuation
        self.lock = OSAllocatedUnfairLock(
            initialState: State(
                buffer: [Float](repeating: 0, count: capacity),
                capacity: capacity
            )
        )
        let src = DispatchSource.makeUserDataAddSource(queue: drainQueue)
        self.source = src

        src.setEventHandler { [weak self] in
            self?.drainAvailableChunks()
        }
        src.resume()
    }

    /// Called on CoreAudio's real-time audio thread: zero heap allocations, no Swift Concurrency calls.
    func pushRealTime(_ ptr: UnsafeBufferPointer<Float>) {
        guard !ptr.isEmpty else { return }
        let gain = gainMultiplier
        let wroteEnough = lock.withLockUnchecked { state -> Bool in
            if state.stopped { return false }
            let cap = state.capacity
            for sample in ptr {
                let s = (gain == 1.0) ? sample : min(1.0, max(-1.0, sample * gain))
                state.buffer[state.writePos] = s
                state.writePos = (state.writePos + 1) % cap
                if state.count == cap {
                    state.readPos = (state.readPos + 1) % cap
                } else {
                    state.count += 1
                }
            }
            return state.count >= chunkSize
        }
        if wroteEnough {
            source.add(data: 1)
        }
    }

    func finish(throwing error: Error? = nil) {
        let shouldFinish = lock.withLockUnchecked { state -> Bool in
            if state.stopped { return false }
            state.stopped = true
            return true
        }
        guard shouldFinish else { return }
        source.cancel()
        if let error {
            continuation.finish(throwing: error)
        } else {
            continuation.finish()
        }
    }

    private func drainAvailableChunks() {
        while true {
            let chunk: [Float]? = lock.withLockUnchecked { state in
                guard !state.stopped, state.count >= chunkSize else { return nil }
                var out = [Float](repeating: 0, count: chunkSize)
                let cap = state.capacity
                for i in 0..<chunkSize {
                    out[i] = state.buffer[state.readPos]
                    state.readPos = (state.readPos + 1) % cap
                }
                state.count -= chunkSize
                return out
            }
            guard let chunk else { return }
            continuation.yield(chunk)
        }
    }
}

final class IosAudioInput: AudioCapturing, @unchecked Sendable {
    private struct ActiveCapture {
        let engine: AVAudioEngine
        let sink: AudioRingSink
        let tokens: [NSObjectProtocol]
    }

    private let stateLock = OSAllocatedUnfairLock<ActiveCapture?>(initialState: nil)
    private let sampleRateLock = OSAllocatedUnfairLock<Int>(initialState: 48_000)
    private let drainQueue = DispatchQueue(label: "app.plainoss.tuner.audio-drain", qos: .userInteractive)

    var sampleRate: Int {
        sampleRateLock.withLock { $0 }
    }

    func samples(chunkSize: Int) -> AsyncThrowingStream<[Float], Error> {
        AsyncThrowingStream { continuation in
            do {
                try startCapture(chunkSize: chunkSize, continuation: continuation)
                continuation.onTermination = { [weak self] _ in
                    self?.stop()
                }
            } catch {
                continuation.finish(throwing: error)
            }
        }
    }

    func stop() {
        let active = stateLock.withLockUnchecked { current -> ActiveCapture? in
            let old = current
            current = nil
            return old
        }
        guard let active else { return }
        teardown(active, error: nil)
    }

    private func startCapture(
        chunkSize: Int,
        continuation: AsyncThrowingStream<[Float], Error>.Continuation
    ) throws {
        stop()
        let gainMultiplier = try IosAudioSession.configure()

        let engine = AVAudioEngine()
        let inputNode = engine.inputNode
        let format = inputNode.outputFormat(forBus: 0)
        guard format.channelCount > 0, format.sampleRate > 0 else {
            throw AudioInputError.unavailable
        }

        let rate = Int(format.sampleRate.rounded())
        sampleRateLock.withLock { $0 = rate }

        // Hold at least ~1.3 seconds of audio in the pre-allocated circular buffer.
        let capacity = max(chunkSize * 64, rate + chunkSize)
        let sink = AudioRingSink(
            capacity: capacity,
            chunkSize: chunkSize,
            gainMultiplier: gainMultiplier,
            drainQueue: drainQueue,
            continuation: continuation
        )

        inputNode.installTap(onBus: 0, bufferSize: AVAudioFrameCount(chunkSize), format: format) { buffer, _ in
            guard let channelData = buffer.floatChannelData else { return }
            let frameLength = Int(buffer.frameLength)
            guard frameLength > 0 else { return }
            sink.pushRealTime(UnsafeBufferPointer(start: channelData[0], count: frameLength))
        }

        var tokens: [NSObjectProtocol] = []
        let center = NotificationCenter.default
        tokens.append(
            center.addObserver(
                forName: .AVAudioEngineConfigurationChange,
                object: engine,
                queue: nil
            ) { [weak self] _ in
                self?.abortActiveCapture(throwing: AudioInputError.routeChanged)
            }
        )
        tokens.append(
            center.addObserver(
                forName: AVAudioSession.interruptionNotification,
                object: AVAudioSession.sharedInstance(),
                queue: nil
            ) { [weak self] note in
                let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
                let type = raw.flatMap(AVAudioSession.InterruptionType.init(rawValue:))
                if type == .began {
                    self?.abortActiveCapture(throwing: AudioInputError.routeChanged)
                }
            }
        )

        let active = ActiveCapture(engine: engine, sink: sink, tokens: tokens)
        stateLock.withLockUnchecked { $0 = active }

        engine.prepare()
        do {
            try engine.start()
        } catch {
            let removed = stateLock.withLockUnchecked { current -> ActiveCapture? in
                let old = current
                current = nil
                return old
            }
            if let removed {
                teardown(removed, error: error)
            }
            throw error
        }
    }

    private func abortActiveCapture(throwing error: Error) {
        let active = stateLock.withLockUnchecked { current -> ActiveCapture? in
            let old = current
            current = nil
            return old
        }
        guard let active else { return }
        teardown(active, error: error)
    }

    private func teardown(_ active: ActiveCapture, error: Error?) {
        for token in active.tokens {
            NotificationCenter.default.removeObserver(token)
        }
        active.engine.inputNode.removeTap(onBus: 0)
        active.engine.stop()
        active.sink.finish(throwing: error)
    }
}
