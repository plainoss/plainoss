import PlainOssUI
import SunTrackerCore
import SwiftUI

/// Tappable place chip opening LocationSearchSheet.
struct LocationChipView: View {
    let place: Place
    let onTap: () -> Void
    var tint: Color? = nil
    var contentColor: Color = .primary
    var fallbackFill: Color = Color(.secondarySystemBackground)

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.subheadline)
                VStack(alignment: .leading, spacing: 1) {
                    Text(place.name)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(dynamicTypeSize.isAccessibilitySize ? 0.62 : 0.85)
                    if !place.detail.isEmpty {
                        Text(place.detail)
                            .font(.caption2)
                            .foregroundStyle(contentColor.opacity(0.75))
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.down")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(contentColor.opacity(0.8))
            }
            .foregroundStyle(contentColor)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .frame(minHeight: 44)
            .contentShape(Capsule(style: .continuous))
            .plainGlassPill(interactive: true, tint: tint, fallbackFill: fallbackFill)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(SunStrings.formatted("app_location_chip", place.name, place.detail))
        .accessibilityIdentifier("location_chip")
    }
}

/// Version, credits, and open-source links shown at the bottom of the Sky details card.
struct AboutFooterView: View {
    @Environment(\.openURL) private var openURL

    private static let privacyURL = URL(string: "https://github.com/plainoss/plainoss/blob/main/docs/sun-tracker-privacy.md")!
    private static let sourceURL = URL(string: "https://github.com/plainoss/plainoss/tree/main/apps/sun-tracker-mobile")!
    private static let issuesURL = URL(string: "https://github.com/plainoss/plainoss/issues")!

    private var appName: String {
        (Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String) ?? "Sun Tracker"
    }

    private var versionName: String {
        (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "1.2.0"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Divider()
                .overlay(SunPaletteColors.panelContent.opacity(0.16))
            Text(SunStrings.formatted("about_version", appName, versionName))
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(SunPaletteColors.panelContent)
            Text(SunStrings.localized("about_summary"))
                .font(.caption)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.72))
            Text(SunStrings.localized("about_credits"))
                .font(.caption)
                .foregroundStyle(SunPaletteColors.panelContent.opacity(0.72))

            FlowHStack(spacing: 16, rowSpacing: 0) {
                Button {
                    openURL(Self.privacyURL)
                } label: {
                    Text(SunStrings.localized("about_privacy_policy"))
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                Button {
                    openURL(Self.sourceURL)
                } label: {
                    Text(SunStrings.localized("about_source_code"))
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                Button {
                    openURL(Self.issuesURL)
                } label: {
                    Text(SunStrings.localized("about_report_issue"))
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
            }
            .font(.footnote.weight(.medium))
            .foregroundStyle(SunPaletteColors.amber)
            .padding(.top, 4)
        }
    }
}

/// Lightweight wrapping horizontal layout for legend items, chips, links, and compact readouts.
struct FlowHStack: Layout {
    var spacing: CGFloat = 8
    var rowSpacing: CGFloat = 8
    var horizontalAlignment: HorizontalAlignment = .leading

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW = proposal.width ?? .infinity
        let childProposal = ProposedViewSize(width: maxW.isFinite ? maxW : nil, height: nil)
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowH: CGFloat = 0
        var usedW: CGFloat = 0
        for sub in subviews {
            let sz = sub.sizeThatFits(childProposal)
            if x > 0 && x + sz.width > maxW {
                x = 0
                y += rowH + rowSpacing
                rowH = 0
            }
            usedW = max(usedW, x + sz.width)
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
        return CGSize(width: min(usedW, maxW), height: y + rowH)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let childProposal = ProposedViewSize(width: bounds.width, height: nil)
        var rows: [[(Subviews.Element, CGSize)]] = []
        var current: [(Subviews.Element, CGSize)] = []
        var rowW: CGFloat = 0
        for sub in subviews {
            let sz = sub.sizeThatFits(childProposal)
            if !current.isEmpty && rowW + spacing + sz.width > bounds.width {
                rows.append(current)
                current = [(sub, sz)]
                rowW = sz.width
            } else {
                rowW += (current.isEmpty ? 0 : spacing) + sz.width
                current.append((sub, sz))
            }
        }
        if !current.isEmpty { rows.append(current) }

        var y = bounds.minY
        for row in rows {
            let totalW = row.reduce(CGFloat(0)) { $0 + $1.1.width } + spacing * CGFloat(max(0, row.count - 1))
            let rowH = row.reduce(CGFloat(0)) { max($0, $1.1.height) }
            var x: CGFloat
            switch horizontalAlignment {
            case .center:
                x = bounds.minX + max(0, (bounds.width - totalW) / 2)
            case .trailing:
                x = bounds.maxX - totalW
            default:
                x = bounds.minX
            }
            for (sub, sz) in row {
                sub.place(at: CGPoint(x: x, y: y + (rowH - sz.height) / 2), proposal: ProposedViewSize(sz))
                x += sz.width + spacing
            }
            y += rowH + rowSpacing
        }
    }
}
