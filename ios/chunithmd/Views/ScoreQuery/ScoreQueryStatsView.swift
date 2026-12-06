import Shared
import SwiftUI

struct ScoreQueryStatsView: View {
    let entries: [ScoreQueryEntry]
    @Binding var dimension: ScoreQueryDimension
    /// The list paints the row itself, so its system corner radius is reused instead of a card shape.
    var cardBackground = true

    /// Matches the inset-grouped section shape the list draws around the same card.
    static let cornerRadius: CGFloat = 26

    var body: some View {
        let summary = ScoreQueryDistributionKt.calculateScoreQuerySummary(entries: entries, dimension: dimension)
        VStack(alignment: .leading, spacing: 14) {
            Picker(tr("成绩分布"), selection: $dimension) {
                ForEach([ScoreQueryDimension.rank, .clear, .combo, .chain], id: \.self) { option in
                    Text(tr(option.label)).tag(option)
                }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            Text(tr("共 {0} 条", summary.chartCount.formatted()))
                .font(.footnote)
                .foregroundStyle(.secondary)
            distributionBar(summary)
            ViewThatFits(in: .horizontal) {
                legend(summary)
                ScrollView(.horizontal) { legend(summary) }.scrollIndicators(.hidden)
            }
        }
        .padding(16)
        .background {
            if cardBackground {
                Color(.secondarySystemGroupedBackground).clipShape(.rect(cornerRadius: Self.cornerRadius))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("score-query-stats")
    }

    private func distributionBar(_ summary: ScoreQuerySummary) -> some View {
        GeometryReader { geometry in
            if summary.chartCount == 0 {
                RoundedRectangle(cornerRadius: 4).fill(Color.primary.opacity(0.08))
            } else {
                let visible = summary.buckets.indices.filter { summary.buckets[$0].count > 0 }
                let available = max(0, geometry.size.width - CGFloat(visible.count - 1) * 3)
                let widths = summary.segmentWidths(available: available, minimum: 8)
                HStack(spacing: 3) {
                    ForEach(visible, id: \.self) { index in
                        RoundedRectangle(cornerRadius: 4)
                            .fill(bucketColor(summary.buckets[index]))
                            .frame(width: widths[index].doubleValue)
                    }
                }
            }
        }
        .frame(height: 14)
        .accessibilityHidden(true)
    }

    private func legend(_ summary: ScoreQuerySummary) -> some View {
        HStack(spacing: 4) {
            ForEach(summary.buckets, id: \.label) { bucket in
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 4) {
                        Circle().fill(bucketColor(bucket)).frame(width: 7, height: 7)
                            .accessibilityHidden(true)
                        Text(tr(bucket.label)).font(.caption2).foregroundStyle(.secondary)
                    }
                    Text(bucket.count.formatted()).font(.system(.headline, design: .rounded, weight: .bold))
                }
                .fixedSize(horizontal: true, vertical: false)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func bucketColor(_ bucket: ScoreQueryBucket) -> Color {
        if bucket.other { return .secondary }
        switch dimension {
        case .rank:
            switch bucket.label {
            case "SSS": return argbColor(0xFFFFE766)
            case "SS": return argbColor(0xFFFFD966)
            case "S": return argbColor(0xFFFFB966)
            default: return scoreRankColor(bucket.label)
            }
        case .clear: return scoreQueryClearColor(bucket.label)
        case .combo: return scoreQueryComboColor(bucket.label)
        default: return scoreQueryChainColor(bucket.label)
        }
    }
}
