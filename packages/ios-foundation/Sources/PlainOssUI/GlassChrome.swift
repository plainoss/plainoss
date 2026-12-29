import Darwin
import SwiftUI

private struct PlainReduceTransparencyOverrideKey: EnvironmentKey {
    static let defaultValue: Bool? = nil
}

public extension EnvironmentValues {
    /// Allows snapshot harnesses and previews to force Reduce Transparency deterministically.
    var plainReduceTransparencyOverride: Bool? {
        get { self[PlainReduceTransparencyOverrideKey.self] }
        set { self[PlainReduceTransparencyOverrideKey.self] = newValue }
    }
}

private struct PlainGlassModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    let interactive: Bool
    let tint: Color?
    let fallbackFill: Color

    @Environment(\.accessibilityReduceTransparency) private var systemReduceTransparency
    @Environment(\.plainReduceTransparencyOverride) private var overrideReduceTransparency

    private var processReduceTransparencyOverride: Bool? {
        guard let raw = getenv("PLAINOSS_REDUCE_TRANSPARENCY") else { return nil }
        return String(cString: raw) == "1"
    }

    private var reduceTransparency: Bool {
        overrideReduceTransparency ?? processReduceTransparencyOverride ?? systemReduceTransparency
    }

    func body(content: Content) -> some View {
        if reduceTransparency {
            content
                .background(
                    shape.fill(fallbackFill)
                        .overlay(shape.strokeBorder(Color.primary.opacity(0.18), lineWidth: 1))
                )
        } else if #available(iOS 26, *) {
            let glass = Glass.regular
                .tint(tint)
                .interactive(interactive)
            content.glassEffect(glass, in: shape)
        } else {
            content
                .background(.ultraThinMaterial, in: shape)
                .overlay(shape.strokeBorder(Color.white.opacity(0.22), lineWidth: 0.75))
        }
    }
}

public extension View {
    /// Applies iOS 26 Liquid Glass surface chrome with iOS 17–25 `.ultraThinMaterial` and
    /// high-contrast Reduce Transparency fallbacks.
    func plainGlassSurface(
        cornerRadius: CGFloat = 20,
        interactive: Bool = false,
        tint: Color? = nil,
        fallbackFill: Color = Color(.secondarySystemBackground)
    ) -> some View {
        modifier(
            PlainGlassModifier(
                shape: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous),
                interactive: interactive,
                tint: tint,
                fallbackFill: fallbackFill
            )
        )
    }

    /// Applies capsule-shaped Liquid Glass pill styling with Reduce Transparency and iOS 17–25 fallbacks.
    func plainGlassPill(
        interactive: Bool = false,
        tint: Color? = nil,
        fallbackFill: Color = Color(.secondarySystemBackground)
    ) -> some View {
        modifier(
            PlainGlassModifier(
                shape: Capsule(style: .continuous),
                interactive: interactive,
                tint: tint,
                fallbackFill: fallbackFill
            )
        )
    }

    /// Applies floating bar Liquid Glass styling for toolbars and bottom action docks.
    func plainGlassBar(
        cornerRadius: CGFloat = 24,
        tint: Color? = nil,
        fallbackFill: Color = Color(.systemBackground)
    ) -> some View {
        modifier(
            PlainGlassModifier(
                shape: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous),
                interactive: false,
                tint: tint,
                fallbackFill: fallbackFill
            )
        )
    }
}
