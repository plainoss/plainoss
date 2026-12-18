import PlainOssUI
import SwiftUI

struct TunerSegmentedControl<Option: Hashable>: View {
    let title: String?
    let options: [(Option, String)]
    let selection: Option
    let onSelect: (Option) -> Void

    @Environment(\.tunerColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var accessibilityReduceMotion
    @Environment(\.plainReduceMotion) private var plainReduceMotion
    @Namespace private var pillNamespace

    init(
        title: String? = nil,
        options: [(Option, String)],
        selection: Option,
        onSelect: @escaping (Option) -> Void
    ) {
        self.title = title
        self.options = options
        self.selection = selection
        self.onSelect = onSelect
    }

    private var reduceMotion: Bool {
        accessibilityReduceMotion || plainReduceMotion
    }

    var body: some View {
        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { _, item in
                let (option, label) = item
                let isSelected = (option == selection)

                Button {
                    if !isSelected {
                        onSelect(option)
                    }
                } label: {
                    Text(label)
                        .font(.system(size: 14, weight: isSelected ? .semibold : .medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.72)
                        .foregroundStyle(
                            isSelected
                                ? (colors.isDark ? colors.onSurface : colors.tuned)
                                : colors.onSurface.opacity(0.7)
                        )
                        .padding(.horizontal, 6)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background {
                            if isSelected {
                                RoundedRectangle(cornerRadius: 9, style: .continuous)
                                    .fill(colors.isDark ? colors.surface2 : colors.tuned.opacity(0.14))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 9, style: .continuous)
                                            .strokeBorder(
                                                colors.tuned.opacity(colors.isDark ? 0.55 : 0.7),
                                                lineWidth: 1
                                            )
                                    )
                                    .matchedGeometryEffect(id: "selection", in: pillNamespace)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? [.isSelected] : [])
            }
        }
        .padding(3)
        .plainGlassSurface(cornerRadius: 12, fallbackFill: colors.surface)
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(colors.isDark ? colors.track.opacity(0.35) : colors.track.opacity(0.45), lineWidth: 1)
        )
        .animation(reduceMotion ? nil : .spring(response: 0.22, dampingFraction: 0.85), value: selection)
        .accessibilityElement(children: .contain)
        .modifier(OptionalAccessibilityLabelModifier(label: title))
    }
}

private struct OptionalAccessibilityLabelModifier: ViewModifier {
    let label: String?

    func body(content: Content) -> some View {
        if let label {
            content.accessibilityLabel(label)
        } else {
            content
        }
    }
}
