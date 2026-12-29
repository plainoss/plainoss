import SwiftUI

/// Wrapping horizontal `Layout` for chips, action rows, and localized button labels.
/// Respects SwiftUI's automatic RTL coordinate mirroring when `layoutDirection == .rightToLeft`.
public struct FlowHStack: Layout {
    public var spacing: CGFloat
    public var rowSpacing: CGFloat
    public var horizontalAlignment: HorizontalAlignment

    public init(
        spacing: CGFloat = 8,
        rowSpacing: CGFloat = 8,
        horizontalAlignment: HorizontalAlignment = .leading
    ) {
        self.spacing = spacing
        self.rowSpacing = rowSpacing
        self.horizontalAlignment = horizontalAlignment
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard !subviews.isEmpty else { return .zero }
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
        return CGSize(width: maxW.isFinite ? min(usedW, maxW) : usedW, height: y + rowH)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard !subviews.isEmpty else { return }
        let childProposal = ProposedViewSize(width: bounds.width.isFinite ? bounds.width : nil, height: nil)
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
