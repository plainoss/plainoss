import SwiftUI

/// Material 3 adaptive window width breakpoints (`< 600 pt`, `600..<840 pt`, `>= 840 pt`).
public enum WindowWidthClass: Sendable, Equatable {
    case compact
    case medium
    case expanded

    public static func from(width: CGFloat) -> WindowWidthClass {
        if width.isNaN || width < 600 {
            return .compact
        } else if width < 840 {
            return .medium
        } else {
            return .expanded
        }
    }
}

private struct WindowWidthClassKey: EnvironmentKey {
    static let defaultValue: WindowWidthClass = .compact
}

public extension EnvironmentValues {
    /// Current Material 3 adaptive width breakpoint (`compact`, `medium`, or `expanded`).
    var windowWidthClass: WindowWidthClass {
        get { self[WindowWidthClassKey.self] }
        set { self[WindowWidthClassKey.self] = newValue }
    }
}

/// Measures container width via `onGeometryChange` without altering layout sizing and
/// publishes the resolved `WindowWidthClass` to `\.windowWidthClass`.
public struct AdaptiveWindowWidthModifier: ViewModifier {
    @State private var widthClass: WindowWidthClass = .compact

    public init() {}

    public func body(content: Content) -> some View {
        content
            .onGeometryChange(for: WindowWidthClass.self) { proxy in
                WindowWidthClass.from(width: proxy.size.width)
            } action: { newValue in
                if widthClass != newValue {
                    widthClass = newValue
                }
            }
            .environment(\.windowWidthClass, widthClass)
    }
}

/// Container view that measures its own width via `onGeometryChange` without altering layout
/// sizing, passes the resolved `WindowWidthClass` to its builder, and publishes `\.windowWidthClass`.
public struct AdaptiveWindowWidthContainer<Content: View>: View {
    private let content: (WindowWidthClass) -> Content
    @State private var widthClass: WindowWidthClass = .compact

    public init(@ViewBuilder content: @escaping (WindowWidthClass) -> Content) {
        self.content = content
    }

    public var body: some View {
        content(widthClass)
            .onGeometryChange(for: WindowWidthClass.self) { proxy in
                WindowWidthClass.from(width: proxy.size.width)
            } action: { newValue in
                if widthClass != newValue {
                    widthClass = newValue
                }
            }
            .environment(\.windowWidthClass, widthClass)
    }
}

public extension View {
    /// Measures this view's width via `onGeometryChange` without altering layout sizing and
    /// publishes `WindowWidthClass` to `\.windowWidthClass`.
    func adaptiveWindowWidthClass() -> some View {
        modifier(AdaptiveWindowWidthModifier())
    }
}
