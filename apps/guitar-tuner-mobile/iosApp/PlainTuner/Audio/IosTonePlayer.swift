@preconcurrency import AVFoundation
import Foundation
import os

protocol TonePlaying: Sendable {
    var sampleRate: Int { get }
    func play(_ samples: [Float])
    func stop()
}

final class IosTonePlayer: TonePlaying, @unchecked Sendable {
    private struct PlaybackState {
        var engine: AVAudioEngine?
        var player: AVAudioPlayerNode?
        var format: AVAudioFormat?
    }

    let sampleRate: Int = 48_000
    private let lock = OSAllocatedUnfairLock(initialState: PlaybackState())
    private let queue = DispatchQueue(label: "app.plainoss.tuner.tone-player", qos: .userInteractive)

    func play(_ samples: [Float]) {
        guard !samples.isEmpty else { return }
        queue.async { [self] in
            do {
                try IosAudioSession.configure()
            } catch {
                return
            }

            lock.withLockUnchecked { state in
                let engine: AVAudioEngine
                let player: AVAudioPlayerNode
                let format: AVAudioFormat

                if let existingEngine = state.engine,
                   let existingPlayer = state.player,
                   let existingFormat = state.format {
                    engine = existingEngine
                    player = existingPlayer
                    format = existingFormat
                } else {
                    guard let fmt = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 1) else {
                        return
                    }
                    let eng = AVAudioEngine()
                    let node = AVAudioPlayerNode()
                    guard eng.outputNode.outputFormat(forBus: 0).channelCount > 0 else {
                        return
                    }
                    eng.attach(node)
                    eng.connect(node, to: eng.mainMixerNode, format: fmt)
                    state.engine = eng
                    state.player = node
                    state.format = fmt
                    engine = eng
                    player = node
                    format = fmt
                }

                if !engine.isRunning {
                    engine.prepare()
                    do {
                        try engine.start()
                    } catch {
                        state.engine = nil
                        state.player = nil
                        state.format = nil
                        return
                    }
                }

                guard let buffer = AVAudioPCMBuffer(
                    pcmFormat: format,
                    frameCapacity: AVAudioFrameCount(samples.count)
                ) else {
                    return
                }
                buffer.frameLength = AVAudioFrameCount(samples.count)
                if let dst = buffer.floatChannelData?[0] {
                    samples.withUnsafeBufferPointer { src in
                        if let base = src.baseAddress {
                            dst.update(from: base, count: samples.count)
                        }
                    }
                }

                player.stop()
                player.scheduleBuffer(buffer, at: nil, options: .interrupts, completionHandler: nil)
                player.play()
            }
        }
    }

    func stop() {
        queue.async { [self] in
            lock.withLockUnchecked { state in
                state.player?.stop()
                state.engine?.stop()
            }
        }
    }
}
