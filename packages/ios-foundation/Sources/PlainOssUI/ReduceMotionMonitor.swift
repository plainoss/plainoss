import Foundation
import Observation
import SwiftUI
import UIKit

private final class NotificationObserverBag: @unchecked Sendable {
    private let lock = NSLock()
    private let center: NotificationCenter
    private var token: (any NSObjectProtocol)?

    init(center: NotificationCenter, token: any NSObjectProtocol) {
        self.center = center
        self.token = token
    }

    func invalidate() {
        lock.lock()
        let current = token
        token = nil
        lock.unlock()
        if let current {
            center.removeObserver(current)
        }
    }

    deinit {
        invalidate()
    }
}

/// Reactively tracks `UIAccessibility.isReduceMotionEnabled` by observing
/// `UIAccessibility.reduceMotionStatusDidChangeNotification` on the main actor.
///
/// Use alongside SwiftUI's `@Environment(\.accessibilityReduceMotion)` when views, canvas
/// animations, or `TimelineView` loops also need live UIKit accessibility updates.
@Observable
@MainActor
public final class ReduceMotionMonitor {
    public private(set) var isReduceMotionEnabled: Bool

    @ObservationIgnored
    private let provider: @MainActor () -> Bool

    @ObservationIgnored
    private let observerBag: NotificationObserverBag

    public init(
        notificationCenter: NotificationCenter = .default,
        provider: @escaping @MainActor () -> Bool = { UIAccessibility.isReduceMotionEnabled }
    ) {
        self.provider = provider
        self.isReduceMotionEnabled = provider()
        let box = WeakMonitorBox()
        let token = notificationCenter.addObserver(
            forName: UIAccessibility.reduceMotionStatusDidChangeNotification,
            object: nil,
            queue: nil
        ) { _ in
            if Thread.isMainThread {
                MainActor.assumeIsolated {
                    box.monitor?.refresh()
                }
            } else {
                Task { @MainActor in
                    box.monitor?.refresh()
                }
            }
        }
        self.observerBag = NotificationObserverBag(center: notificationCenter, token: token)
        box.monitor = self
    }

    /// Re-reads the current reduce-motion preference immediately.
    public func refresh() {
        let latest = provider()
        if isReduceMotionEnabled != latest {
            isReduceMotionEnabled = latest
        }
    }

    /// Removes the notification observer immediately; also invoked automatically on deallocation.
    public func stop() {
        observerBag.invalidate()
    }
}

private final class WeakMonitorBox: @unchecked Sendable {
    weak var monitor: ReduceMotionMonitor?
}

private struct PlainReduceMotionOverrideKey: EnvironmentKey {
    static let defaultValue: Bool? = nil
}

private struct PlainReduceMotionKey: EnvironmentKey {
    static let defaultValue: Bool = false
}

public extension EnvironmentValues {
    /// Allows snapshot harnesses and previews to force Reduced Motion deterministically.
    var plainReduceMotionOverride: Bool? {
        get { self[PlainReduceMotionOverrideKey.self] }
        set { self[PlainReduceMotionOverrideKey.self] = newValue }
    }

    /// Live reduced-motion flag populated by `.observeReduceMotion()`.
    var plainReduceMotion: Bool {
        get { self[PlainReduceMotionKey.self] }
        set { self[PlainReduceMotionKey.self] = newValue }
    }
}

/// Bridges both `@Environment(\.accessibilityReduceMotion)` and `ReduceMotionMonitor`
/// (`UIAccessibility.reduceMotionStatusDidChangeNotification`) into `\.plainReduceMotion`.
public struct ObserveReduceMotionModifier: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var systemReduceMotion
    @Environment(\.plainReduceMotionOverride) private var overrideReduceMotion
    @State private var monitor = ReduceMotionMonitor()

    public init() {}

    private var effectiveReduceMotion: Bool {
        overrideReduceMotion ?? (monitor.isReduceMotionEnabled || systemReduceMotion)
    }

    public func body(content: Content) -> some View {
        content
            .environment(\.plainReduceMotion, effectiveReduceMotion)
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                monitor.refresh()
            }
    }
}

public extension View {
    /// Publishes reactive reduced-motion state (combining `@Environment(\.accessibilityReduceMotion)`
    /// and `ReduceMotionMonitor`) to `\.plainReduceMotion`.
    func observeReduceMotion() -> some View {
        modifier(ObserveReduceMotionModifier())
    }
}
