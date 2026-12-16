import Foundation
import Observation

private final class TaskCancelBag: @unchecked Sendable {
    private let lock = NSLock()
    private var tasks: [Task<Void, Never>] = []

    func insert(_ task: Task<Void, Never>) {
        lock.lock()
        tasks.append(task)
        lock.unlock()
    }

    func cancelAll() {
        lock.lock()
        let current = tasks
        tasks.removeAll()
        lock.unlock()
        for task in current {
            task.cancel()
        }
    }

    deinit {
        cancelAll()
    }
}

/// Bridges a Kotlin `StateFlow` (exported via SKIE as an `AsyncSequence`) and optional
/// `Flow` effects into SwiftUI's `@Observable` reactivity on the main actor.
@Observable
@MainActor
public final class StoreObserver<State> {
    public private(set) var state: State

    @ObservationIgnored
    private let cancelBag = TaskCancelBag()

    public init<StateStream: AsyncSequence & Sendable>(
        initialState: State,
        states: StateStream
    ) where StateStream.Element == State {
        self.state = initialState
        startStateObservation(states)
    }

    public init<StateStream: AsyncSequence & Sendable, EffectStream: AsyncSequence & Sendable>(
        initialState: State,
        states: StateStream,
        effects: EffectStream,
        onEffect: @escaping @MainActor (EffectStream.Element) -> Void
    ) where StateStream.Element == State {
        self.state = initialState
        startStateObservation(states)
        startEffectObservation(effects, onEffect: onEffect)
    }

    /// Stops active stream subscriptions immediately; also invoked automatically on deallocation.
    public func stop() {
        cancelBag.cancelAll()
    }

    private func startStateObservation<StateStream: AsyncSequence & Sendable>(_ states: StateStream)
    where StateStream.Element == State {
        let task = Task { @MainActor [weak self] in
            do {
                for try await next in states {
                    if Task.isCancelled { break }
                    self?.state = next
                }
            } catch {
                // Kotlin StateFlow termination/cancellation ends observation cleanly.
            }
        }
        cancelBag.insert(task)
    }

    private func startEffectObservation<EffectStream: AsyncSequence & Sendable>(
        _ effects: EffectStream,
        onEffect: @escaping @MainActor (EffectStream.Element) -> Void
    ) {
        let task = Task { @MainActor in
            do {
                for try await effect in effects {
                    if Task.isCancelled { break }
                    onEffect(effect)
                }
            } catch {
                // Kotlin Flow termination/cancellation ends effect collection cleanly.
            }
        }
        cancelBag.insert(task)
    }
}
