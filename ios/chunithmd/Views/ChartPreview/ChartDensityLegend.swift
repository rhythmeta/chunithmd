import SwiftUI

/// Coloured key for the density bars: one dot and name per note family.
///
/// The note-type names stay in English in every locale, matching the Android legend and the
/// reference, so they are drawn verbatim instead of going through the string catalog.
struct ChartDensityLegend: View {
    // Invariant English note-family names, matching the Android legend.
    private static let tapName = "Tap"
    private static let holdName = "Hold"
    private static let slideName = "Slide"
    private static let airName = "Air"
    private static let flickName = "Flick"

    var body: some View {
        ChartDensityLegendFlow(horizontalSpacing: 12, verticalSpacing: 4) {
            ChartDensityLegendItem(color: ChartTimelineColors.tap, label: Self.tapName)
            ChartDensityLegendItem(color: ChartTimelineColors.hold, label: Self.holdName)
            ChartDensityLegendItem(color: ChartTimelineColors.slide, label: Self.slideName)
            ChartDensityLegendItem(color: ChartTimelineColors.air, label: Self.airName)
            ChartDensityLegendItem(color: ChartTimelineColors.flick, label: Self.flickName)
        }
    }
}

/// One dot + name pair of the legend (`8.dp` dot, `4.dp` gap, `footnote1` text on Android).
struct ChartDensityLegendItem: View {
    let color: Color
    let label: String

    var body: some View {
        HStack(spacing: 4) {
            Circle()
                .fill(color)
                .frame(width: 8, height: 8)
                .accessibilityHidden(true)
            Text(verbatim: label)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Wrapping row for the legend, the SwiftUI counterpart of the Compose `FlowRow` the Android
/// legend uses (12 pt between items, 4 pt between rows).
///
/// Items are laid out from the leading edge and wrap once the next one would cross the proposed
/// width, exactly like the Kotlin `FlowRow(fillMaxWidth())`.
struct ChartDensityLegendFlow: Layout {
    var horizontalSpacing: CGFloat
    var verticalSpacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let rows = rows(subviews: subviews, maxWidth: proposal.width ?? .infinity)
        let contentWidth = rows.map(\.width).max() ?? 0
        let height = rows.reduce(0) { $0 + $1.height } + verticalSpacing * CGFloat(max(rows.count - 1, 0))
        // The Android legend is a `FlowRow(fillMaxWidth())`: fill the proposed width and lay the
        // items out from the leading edge.
        return CGSize(width: proposal.width ?? contentWidth, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        var rowOriginY = bounds.minY
        for row in rows(subviews: subviews, maxWidth: bounds.width) {
            var itemOriginX = bounds.minX
            for index in row.indices {
                let size = subviews[index].sizeThatFits(.unspecified)
                subviews[index].place(
                    at: CGPoint(x: itemOriginX, y: rowOriginY),
                    anchor: .topLeading,
                    proposal: ProposedViewSize(size)
                )
                itemOriginX += size.width + horizontalSpacing
            }
            rowOriginY += row.height + verticalSpacing
        }
    }

    private struct Row {
        var indices: [Int] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func rows(subviews: Subviews, maxWidth: CGFloat) -> [Row] {
        var rows: [Row] = []
        var current = Row()
        for index in 0..<subviews.count {
            let size = subviews[index].sizeThatFits(.unspecified)
            let spacing = current.indices.isEmpty ? 0 : horizontalSpacing
            let widthIfPlaced = current.width + spacing + size.width
            if !current.indices.isEmpty, widthIfPlaced > maxWidth {
                rows.append(current)
                current = Row(indices: [index], width: size.width, height: size.height)
            } else {
                current.indices.append(index)
                current.width = widthIfPlaced
                current.height = max(current.height, size.height)
            }
        }
        if !current.indices.isEmpty { rows.append(current) }
        return rows
    }
}
