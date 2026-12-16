import SwiftUI
import UIKit

/// Prevents the system display from dimming or sleeping while `active` is true.
public struct KeepScreenOnModifier: ViewModifier {
    private let active: Bool

    public init(active: Bool = true) {
        self.active = active
    }

    public func body(content: Content) -> some View {
        content
            .onAppear {
                UIApplication.shared.isIdleTimerDisabled = active
            }
            .onChange(of: active) { _, newValue in
                UIApplication.shared.isIdleTimerDisabled = newValue
            }
            .onDisappear {
                UIApplication.shared.isIdleTimerDisabled = false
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
}
