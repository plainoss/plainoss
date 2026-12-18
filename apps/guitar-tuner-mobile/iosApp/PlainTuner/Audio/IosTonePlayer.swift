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
        var tokens: [NSObjectProtocol] = []
    }

    let sampleRate: Int = 48_000
    private let lock = OSAllocatedUnfairLock(initialState: PlaybackState())
    private let queue = DispatchQueue(label: "app.plainoss.tuner.tone-player", qos: .userInteractive)

    deinit {
        let old = lock.withLockUnchecked { state -> PlaybackState in
            let snapshot = state
            state = PlaybackState()
            return snapshot
        }
        for token in old.tokens {
            NotificationCenter.default.removeObserver(token)
        }
        old.player?.stop()
        old.engine?.stop()
    }

    func play(_ samples: [Float]) {
        guard !samples.isEmpty else { return }
        queue.async { [self] in
            do {
                try IosAudioSession.configure()
            } catch {
                return
            }

            guard let (player, format) = prepareEngine(retryOnStartFailure: true) else {
                return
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

    func stop() {
        queue.async { [self] in
            let (player, engine) = lock.withLockUnchecked { ($0.player, $0.engine) }
            player?.stop()
            engine?.stop()
        }
    }

    private func prepareEngine(retryOnStartFailure: Bool) -> (AVAudioPlayerNode, AVAudioFormat)? {
        let existing = lock.withLockUnchecked { ($0.engine, $0.player, $0.format) }
        let engine: AVAudioEngine
        let player: AVAudioPlayerNode
        let format: AVAudioFormat
        let usedCached: Bool

        if let e = existing.0, let p = existing.1, let f = existing.2 {
            engine = e
            player = p
            format = f
            usedCached = true
        } else {
            guard let fmt = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 1) else {
                return nil
            }
            let eng = AVAudioEngine()
            let node = AVAudioPlayerNode()
            guard eng.outputNode.outputFormat(forBus: 0).channelCount > 0 else {
                return nil
            }
            eng.attach(node)
            eng.connect(node, to: eng.mainMixerNode, format: fmt)

            let center = NotificationCenter.default
            let configToken = center.addObserver(
                forName: .AVAudioEngineConfigurationChange,
                object: eng,
                queue: nil
            ) { [weak self, weak eng] _ in
                self?.invalidate(ifEngineMatches: eng)
            }
            let interruptionToken = center.addObserver(
                forName: AVAudioSession.interruptionNotification,
                object: AVAudioSession.sharedInstance(),
                queue: nil
            ) { [weak self, weak eng] note in
                let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
                let type = raw.flatMap(AVAudioSession.InterruptionType.init(rawValue:))
                if type == .began {
                    self?.invalidate(ifEngineMatches: eng)
                }
            }

            lock.withLockUnchecked { state in
                state.engine = eng
                state.player = node
                state.format = fmt
                state.tokens = [configToken, interruptionToken]
            }
            engine = eng
            player = node
            format = fmt
            usedCached = false
        }

        if !engine.isRunning {
            engine.prepare()
            do {
                try engine.start()
            } catch {
                invalidate(ifEngineMatches: engine)
                if usedCached && retryOnStartFailure {
                    return prepareEngine(retryOnStartFailure: false)
                }
                return nil
            }
        }
        return (player, format)
    }

    private func invalidate(ifEngineMatches target: AVAudioEngine?) {
        let removed = lock.withLockUnchecked { state -> PlaybackState? in
            if let target, let current = state.engine, current !== target {
                return nil
            }
            guard state.engine != nil || !state.tokens.isEmpty else { return nil }
            let snapshot = state
            state = PlaybackState()
            return snapshot
        }
        guard let removed else { return }
        for token in removed.tokens {
            NotificationCenter.default.removeObserver(token)
        }
        let player = removed.player
        let engine = removed.engine
        queue.async {
            player?.stop()
            engine?.stop()
        }
    }
}
