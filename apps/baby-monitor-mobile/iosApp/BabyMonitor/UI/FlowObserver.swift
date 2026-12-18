import Foundation

@MainActor
final class FlowObserver<T>: ObservableObject {
    @Published var value: T
    private var task: Task<Void, Never>?

    init(initial: T) {
        self.value = initial
    }

    func bind(_ collect: @escaping @Sendable () async -> Void) {
        task?.cancel()
        task = Task {
            await collect()
        }
    }

    deinit {
        task?.cancel()
    }
}
