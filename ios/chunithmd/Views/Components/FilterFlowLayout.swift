import SwiftUI

struct FilterFlowLayout: Layout {
    var spacing: CGFloat = 8
    var rowSpacing: CGFloat? = nil
    var alignsTrailing = false
    var rowAlignment: VerticalAlignment = .top

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = computeRows(subviews: subviews, proposal: proposal)
        if rows.isEmpty { return .zero }

        let totalHeight = rows.reduce(0) { $0 + $1.height } + CGFloat(rows.count - 1) * (rowSpacing ?? spacing)
        let maxWidth = rows.reduce(0) { max($0, $1.width) }

        return CGSize(width: maxWidth, height: totalHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let rows = computeRows(subviews: subviews, proposal: proposal)
        var rowOriginY = bounds.minY

        for row in rows {
            var itemOriginX = alignsTrailing ? bounds.maxX - row.width : bounds.minX
            for index in row.range {
                let dimensions = subviews[index].dimensions(in: .unspecified)
                subviews[index].place(
                    at: CGPoint(x: itemOriginX, y: rowOriginY + row.alignmentOffset - dimensions[rowAlignment]),
                    proposal: ProposedViewSize(width: dimensions.width, height: dimensions.height)
                )
                itemOriginX += dimensions.width + spacing
            }
            rowOriginY += row.height + (rowSpacing ?? spacing)
        }
    }

    private struct Row {
        var range: Range<Int>
        var width: CGFloat
        var alignmentOffset: CGFloat
        var heightBelowAlignment: CGFloat

        var height: CGFloat { alignmentOffset + heightBelowAlignment }
    }

    private func computeRows(subviews: Subviews, proposal: ProposedViewSize) -> [Row] {
        var rows: [Row] = []
        let maxWidth = proposal.width ?? .infinity

        var currentX: CGFloat = 0
        var currentRowStart = 0
        var alignmentOffset: CGFloat = 0
        var heightBelowAlignment: CGFloat = 0

        func finishRow(at end: Int) {
            rows.append(Row(range: currentRowStart..<end, width: currentX - spacing,
                            alignmentOffset: alignmentOffset, heightBelowAlignment: heightBelowAlignment))
        }

        for (index, subview) in subviews.enumerated() {
            let dimensions = subview.dimensions(in: .unspecified)

            if currentX + dimensions.width > maxWidth && index > currentRowStart {
                finishRow(at: index)
                currentX = 0
                currentRowStart = index
                alignmentOffset = 0
                heightBelowAlignment = 0
            }

            let offset = dimensions[rowAlignment]
            currentX += dimensions.width + spacing
            alignmentOffset = max(alignmentOffset, offset)
            heightBelowAlignment = max(heightBelowAlignment, dimensions.height - offset)
        }

        if currentRowStart < subviews.count {
            finishRow(at: subviews.count)
        }

        return rows
    }
}
