import SwiftUI
import UIKit

@MainActor
private enum IdleTimerGuard {
    private static var refCount = 0

    static func acquire() {
        refCount += 1
        UIApplication.shared.isIdleTimerDisabled = true
    }

    static func release() {
        refCount = max(0, refCount - 1)
        UIApplication.shared.isIdleTimerDisabled = refCount > 0
    }
}

/// Prevents the system display from dimming or sleeping while `active` is true.
/// Reference-counted so dismissing a modal/sheet never clobbers an underlying screen's keep-awake state.
public struct KeepScreenOnModifier: ViewModifier {
    private let active: Bool
    @State private var isHolding = false

    public init(active: Bool = true) {
        self.active = active
    }

    public func body(content: Content) -> some View {
        content
            .onAppear {
                update(active)
            }
            .onChange(of: active) { _, newValue in
                update(newValue)
            }
            .onDisappear {
                update(false)
            }
    }

    @MainActor
    private func update(_ shouldHold: Bool) {
        guard shouldHold != isHolding else { return }
        isHolding = shouldHold
        if shouldHold {
            IdleTimerGuard.acquire()
        } else {
            IdleTimerGuard.release()
        }
    }
}

/// Overrides the active `UIWindowScene.screen.brightness` while visible and restores the user's
/// original brightness on backgrounding, termination, or disappearance.
public struct BrightnessOverrideModifier: ViewModifier {
    private let level: Double?

    @State private var savedBrightness: CGFloat?

    public init(level: Double?) {
        self.level = level
    }

    public func body(content: Content) -> some View {
        content
            .onAppear { apply(level) }
            .onChange(of: level) { _, newValue in apply(newValue) }
            .onDisappear { restore() }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in
                restore()
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.willTerminateNotification)) { _ in
                restore()
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                apply(level)
            }
    }

    @MainActor
    private func activeScreen() -> UIScreen? {
        var fallback: UIScreen?
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            if fallback == nil { fallback = windowScene.screen }
            if windowScene.activationState == .foregroundActive {
                return windowScene.screen
            }
        }
        return fallback
    }

    @MainActor
    private func apply(_ target: Double?) {
        guard let target else {
            restore()
            return
        }
        guard let screen = activeScreen() else { return }
        if savedBrightness == nil {
            savedBrightness = screen.brightness
        }
        screen.brightness = CGFloat(min(max(target, 0.0), 1.0))
    }

    @MainActor
    private func restore() {
        guard let previous = savedBrightness else { return }
        activeScreen()?.brightness = previous
        savedBrightness = nil
    }
}

/// Constrains content to a comfortable readable column width on iPad / regular-width screens.
public struct ReadableWidthModifier: ViewModifier {
    private let maxWidth: CGFloat
    private let alignment: Alignment

    public init(maxWidth: CGFloat = 680, alignment: Alignment = .center) {
        self.maxWidth = maxWidth
        self.alignment = alignment
    }

    public func body(content: Content) -> some View {
        content
            .frame(maxWidth: maxWidth, alignment: alignment)
            .frame(maxWidth: .infinity, alignment: alignment)
    }
}

public extension View {
    func keepScreenOn(_ active: Bool = true) -> some View {
        modifier(KeepScreenOnModifier(active: active))
    }

    func brightnessOverride(_ level: Double?) -> some View {
        modifier(BrightnessOverrideModifier(level: level))
    }

    func readableWidth(maxWidth: CGFloat = 680, alignment: Alignment = .center) -> some View {
        modifier(ReadableWidthModifier(maxWidth: maxWidth, alignment: alignment))
    }

    /// Enforces Apple HIG's 44×44 pt minimum tap target size and full rectangular hit-testing area.
    func plainMinTouchTarget(_ minSize: CGFloat = 44) -> some View {
        frame(minWidth: minSize, minHeight: minSize)
            .contentShape(Rectangle())
    }
}
