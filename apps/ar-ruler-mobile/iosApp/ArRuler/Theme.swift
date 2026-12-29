import SwiftUI
import PlainOssUI

public enum RulerTheme {
    /// Deep forest ink background (#101512)
    public static let ink = Color(red: 0x10 / 255.0, green: 0x15 / 255.0, blue: 0x12 / 255.0)
    /// Elevated panel surface (#1A231E)
    public static let panel = Color(red: 0x1A / 255.0, green: 0x23 / 255.0, blue: 0x1E / 255.0)
    /// Secondary container surface (#263029)
    public static let surfaceContainer = Color(red: 0x26 / 255.0, green: 0x30 / 255.0, blue: 0x29 / 255.0)
    /// Primary accent lime (#D3F88B)
    public static let lime = Color(red: 0xD3 / 255.0, green: 0xF8 / 255.0, blue: 0x8B / 255.0)
    /// Muted foreground (#B2BDB5)
    public static let muted = Color(red: 0xB2 / 255.0, green: 0xBD / 255.0, blue: 0xB5 / 255.0)
    /// High-contrast primary text (#F4F7F1)
    public static let onSurface = Color(red: 0xF4 / 255.0, green: 0xF7 / 255.0, blue: 0xF1 / 255.0)
    /// Outline divider (#4C5B50)
    public static let outline = Color(red: 0x4C / 255.0, green: 0x5B / 255.0, blue: 0x50 / 255.0)
    /// Primary container (#33472A)
    public static let primaryContainer = Color(red: 0x33 / 255.0, green: 0x47 / 255.0, blue: 0x2A / 255.0)
}

private struct RulerGlassSurfaceModifier: ViewModifier {
    let cornerRadius: CGFloat
    let tint: Color
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        if reduceTransparency {
            content
                .background(RulerTheme.panel, in: shape)
                .overlay(shape.strokeBorder(RulerTheme.outline.opacity(0.45), lineWidth: 1))
        } else if #available(iOS 26, *) {
            content
                .background(tint, in: shape)
                .glassEffect(.regular.tint(tint.opacity(0.28)), in: shape)
        } else {
            content
                .background(tint, in: shape)
                .overlay(shape.strokeBorder(Color.white.opacity(0.08), lineWidth: 1))
        }
    }
}

private struct RulerGlassCapsuleModifier: ViewModifier {
    let tint: Color
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func body(content: Content) -> some View {
        if reduceTransparency {
            content
                .background(RulerTheme.panel, in: Capsule())
                .overlay(Capsule().strokeBorder(RulerTheme.outline.opacity(0.45), lineWidth: 1))
        } else if #available(iOS 26, *) {
            content
                .background(tint, in: Capsule())
                .glassEffect(.regular.tint(tint.opacity(0.25)), in: Capsule())
        } else {
            content
                .background(tint, in: Capsule())
                .overlay(Capsule().strokeBorder(Color.white.opacity(0.08), lineWidth: 1))
        }
    }
}

extension View {
    /// Applies Liquid Glass chrome on iOS 26+, falling back cleanly to translucent material on iOS 17–25
    /// and opaque high-contrast panels when Reduce Transparency is enabled.
    public func rulerGlassSurface(cornerRadius: CGFloat = 24, tint: Color = RulerTheme.panel.opacity(0.82)) -> some View {
        modifier(RulerGlassSurfaceModifier(cornerRadius: cornerRadius, tint: tint))
    }

    public func rulerGlassCapsule(tint: Color = RulerTheme.panel.opacity(0.88)) -> some View {
        modifier(RulerGlassCapsuleModifier(tint: tint))
    }
}
