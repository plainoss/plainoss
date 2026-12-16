import PlainOssUI
import SwiftUI

/** Root screen container applying the active theme background, adaptive width, and optional scroll. */
struct BmScreen<Content: View>: View {
    @Environment(\.bmColors) private var c
    let alignment: HorizontalAlignment
    let padding: CGFloat
    let scroll: Bool
    let topGlow: Color?
    @ViewBuilder let content: () -> Content

    init(
        alignment: HorizontalAlignment = .leading,
        padding: CGFloat = 20,
        scroll: Bool = true,
        topGlow: Color? = nil,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.alignment = alignment
        self.padding = padding
        self.scroll = scroll
        self.topGlow = topGlow
        self.content = content
    }

    var body: some View {
        ZStack {
            c.bg.ignoresSafeArea()
            if let topGlow {
                LinearGradient(
                    colors: [topGlow.opacity(0.32), .clear, .clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            }
            AdaptiveWindowWidthContainer { widthClass in
                let horizPad: CGFloat = switch widthClass {
                case .compact: padding
                case .medium: max(padding, 32)
                case .expanded: max(padding, 40)
                }
                let maxW: CGFloat = switch widthClass {
                case .compact: .infinity
                case .medium: 640
                case .expanded: 720
                }
                if scroll {
                    GeometryReader { geo in
                        ScrollView(.vertical, showsIndicators: false) {
                            VStack(alignment: alignment, spacing: 14, content: content)
                                .frame(maxWidth: maxW, minHeight: max(0, geo.size.height - 24), alignment: Alignment(horizontal: alignment, vertical: .top))
                                .padding(.horizontal, horizPad)
                                .padding(.vertical, 12)
                                .frame(maxWidth: .infinity)
                        }
                    }
                } else {
                    VStack(alignment: alignment, spacing: 14, content: content)
                        .frame(maxWidth: maxW, maxHeight: .infinity, alignment: Alignment(horizontal: alignment, vertical: .top))
                        .padding(.horizontal, horizPad)
                        .padding(.vertical, 12)
                        .frame(maxWidth: .infinity)
                }
            }
        }
        .foregroundStyle(c.fg)
        .environment(\.colorScheme, .dark)
    }
}

struct BmPrimaryButton: View {
    @Environment(\.bmColors) private var c
    let title: String
    var enabled: Bool = true
    var fill: Color? = nil
    var ink: Color? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .foregroundStyle(ink ?? c.accentInk)
                .frame(maxWidth: .infinity, minHeight: 54)
                .padding(.horizontal, 16)
                .background((fill ?? c.accent).opacity(enabled ? 1 : 0.45), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .disabled(!enabled)
        .buttonStyle(.plain)
    }
}

struct BmSecondaryButton: View {
    @Environment(\.bmColors) private var c
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .foregroundStyle(c.fg)
                .frame(maxWidth: .infinity, minHeight: 52)
                .padding(.horizontal, 16)
                .plainGlassSurface(cornerRadius: 18, interactive: true, fallbackFill: c.surface)
        }
        .buttonStyle(.plain)
    }
}

struct BmRoundIconButton: View {
    @Environment(\.bmColors) private var c
    let systemName: String
    let label: String
    var active: Bool = false
    var tint: Color? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(active ? c.accentInk : (tint ?? c.fg))
                .frame(width: 44, height: 44)
                .plainGlassPill(
                    interactive: true,
                    tint: active ? c.accent : nil,
                    fallbackFill: active ? c.accent : c.surface
                )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

struct BmActionTile: View {
    @Environment(\.bmColors) private var c
    let systemName: String
    let title: String
    var subtitle: String? = nil
    var active: Bool = false
    var disabled: Bool = false
    var tint: Color? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 5) {
                Image(systemName: systemName)
                    .font(.system(size: 20, weight: .semibold))
                Text(title)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.caption2)
                        .opacity(0.8)
                        .lineLimit(1)
                }
            }
            .foregroundStyle(active ? c.accentInk : (disabled ? c.muted.opacity(0.55) : c.fg))
            .frame(maxWidth: .infinity, minHeight: 74)
            .padding(.horizontal, 8)
            .padding(.vertical, 10)
            .plainGlassSurface(
                cornerRadius: 20,
                interactive: !disabled,
                tint: active ? (tint ?? c.accent) : nil,
                fallbackFill: active ? (tint ?? c.accent) : c.surface
            )
        }
        .buttonStyle(.plain)
        .disabled(disabled)
    }
}

struct BmHoldTile: View {
    @Environment(\.bmColors) private var c
    let systemName: String
    let title: String
    let subtitle: String
    let holding: Bool
    var disabled: Bool = false
    let onHoldChanged: (Bool) -> Void

    @State private var pressStartedAt: Date?
    @State private var wasHoldingOnDown = false

    var body: some View {
        VStack(spacing: 5) {
            Image(systemName: systemName)
                .font(.system(size: 20, weight: .semibold))
            Text(title)
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(subtitle)
                .font(.caption2)
                .opacity(0.8)
                .lineLimit(1)
        }
        .foregroundStyle(holding ? c.accentInk : (disabled ? c.muted.opacity(0.55) : c.fg))
        .frame(maxWidth: .infinity, minHeight: 74)
        .padding(.horizontal, 8)
        .padding(.vertical, 10)
        .plainGlassSurface(
            cornerRadius: 20,
            interactive: !disabled,
            tint: holding ? c.accent : nil,
            fallbackFill: holding ? c.accent : c.surface
        )
        .contentShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard !disabled else { return }
                    if pressStartedAt == nil {
                        pressStartedAt = Date()
                        wasHoldingOnDown = holding
                        if !holding { onHoldChanged(true) }
                    }
                }
                .onEnded { _ in
                    let start = pressStartedAt
                    pressStartedAt = nil
                    if wasHoldingOnDown {
                        onHoldChanged(false)
                    } else if let start, Date().timeIntervalSince(start) >= 0.35 {
                        if holding { onHoldChanged(false) }
                    }
                    // Quick tap (< 0.35s) leaves holding active as a tap-to-toggle fallback (WCAG 2.5.7).
                }
        )
        .accessibilityAddTraits(.isButton)
        .accessibilityAction {
            guard !disabled else { return }
            onHoldChanged(!holding)
        }
    }
}

struct BreathingDot: View {
    let color: Color
    var size: CGFloat = 10
    @Environment(\.accessibilityReduceMotion) private var systemReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion
    @State private var pulsing = false

    private var reduceMotion: Bool { systemReduceMotion || plainReduceMotion }

    var body: some View {
        Circle()
            .fill(color)
            .frame(width: size, height: size)
            .opacity(reduceMotion ? 1.0 : (pulsing ? 1.0 : 0.35))
            .scaleEffect(reduceMotion ? 1.0 : (pulsing ? 1.08 : 0.85))
            .onAppear {
                guard !reduceMotion else { return }
                withAnimation(.easeInOut(duration: 1.4).repeatForever(autoreverses: true)) {
                    pulsing = true
                }
            }
    }
}

struct SoundLevelBar: View {
    @Environment(\.bmColors) private var c
    let level: Float
    let color: Color

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule(style: .continuous)
                    .fill(c.surface2)
                Capsule(style: .continuous)
                    .fill(color)
                    .frame(width: max(6, geo.size.width * CGFloat(min(max(level, 0), 1))))
            }
        }
        .frame(height: 8)
    }
}
