import SwiftUI

/// A tinted status panel in a corner of a cover tile. It is clipped to the tile shape, so the
/// difficulty border keeps its rounded outline over it.
struct GridScoreBadge: View {
    enum Corner {
        case topLeading, topTrailing, bottomLeading, bottomTrailing

        var alignment: Alignment {
            switch self {
            case .topLeading: .topLeading
            case .topTrailing: .topTrailing
            case .bottomLeading: .bottomLeading
            case .bottomTrailing: .bottomTrailing
            }
        }

        var isTrailing: Bool { self == .topTrailing || self == .bottomTrailing }
    }

    struct Label: Identifiable {
        let id: Int
        let text: String
        let tint: Color
    }

    let labels: [Label]
    var compact = false
    var cornerRadius: CGFloat = 6
    var corner: Corner = .bottomTrailing

    @Environment(\.colorScheme) private var colorScheme
    @ScaledMetric(relativeTo: .caption2) private var compactFontSize = 7.0
    @ScaledMetric(relativeTo: .caption2) private var regularFontSize = 9.0

    private var fontSize: Double { compact ? compactFontSize : regularFontSize }

    var body: some View {
        if let tint = labels.first?.tint {
            badge(tint: tint)
        }
    }

    private func badge(tint: Color) -> some View {
        let surface = Color(white: colorScheme == .dark ? 0.15 : 0.96)
        return ZStack(alignment: corner.alignment) {
            Color.clear
            FilterFlowLayout(spacing: compact ? 3 : 5, rowSpacing: 2, alignsTrailing: corner.isTrailing, rowAlignment: .firstTextBaseline) {
                ForEach(labels) { label in
                    Text(verbatim: label.text)
                        .foregroundStyle(colorScheme == .dark ? label.tint : label.tint.mix(with: .black, by: 0.38))
                        .lineLimit(1)
                }
            }
            .font(.system(size: fontSize, weight: .bold, design: .rounded))
            .padding(.horizontal, 4)
            .padding(.vertical, 2)
            .background(surface.mix(with: tint, by: 0.13), in: innerShape)
        }
        .clipShape(.rect(cornerRadius: cornerRadius))
        .accessibilityHidden(true)
    }

    /// The tile clips the outer corner, so only the corner facing the cover is rounded here.
    private var innerShape: UnevenRoundedRectangle {
        switch corner {
        case .topLeading: .rect(bottomTrailingRadius: 5)
        case .topTrailing: .rect(bottomLeadingRadius: 5)
        case .bottomLeading: .rect(topTrailingRadius: 5)
        case .bottomTrailing: .rect(topLeadingRadius: 5)
        }
    }
}
