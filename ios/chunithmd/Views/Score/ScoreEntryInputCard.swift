import Shared
import SwiftUI

struct ScoreEntryInputCard: View {
    @Binding var scoreText: String
    @Binding var clear: String
    @Binding var combo: String
    @Binding var chain: String
    let rank: String
    @Binding var focus: Bool
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .largeTitle) private var scoreFontSize = 48

    private var row: AnyLayout {
        dynamicTypeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
    }

    var body: some View {
        VStack(spacing: 20) {
            VStack(spacing: 12) {
                Text(tr("分数")).font(.subheadline).foregroundStyle(.secondary)
                ScoreNumberField(text: $scoreText, focused: $focus, placeholder: "0", fontSize: scoreFontSize) { raw in
                    if raw.isEmpty { return "" }
                    guard raw.filter(\.isNumber).count <= 7,
                          let score = ChunithmScoreRules.shared.parseEntryScore(raw: raw) else { return nil }
                    return raw.allSatisfy { $0.isASCII && $0.isNumber } ? raw : score.stringValue
                }
                    .accessibilityLabel(tr("分数"))
                    .accessibilityIdentifier("score-entry-score")
            }
            row {
                Label(rank, systemImage: "trophy.fill")
                    .font(.title3.bold()).fontDesign(.rounded).monospacedDigit()
                    .foregroundStyle(scoreRankColor(rank))
                    .frame(maxWidth: .infinity).frame(minHeight: 44).padding(.horizontal, 12)
                    .background(scoreRankColor(rank).opacity(rank == "—" ? 0.08 : 0.12), in: .capsule)
                    .accessibilityLabel(tr("评价")).accessibilityValue(rank)
                ScoreEntryStatusMenu(title: tr("CLEAR 状态"), symbol: "flag.checkered", tint: .orange,
                    options: ClearType.entries.reversed().map { ($0.wireValue, $0.displayName) }, selection: $clear)
            }
            row {
                ScoreEntryStatusMenu(title: tr("COMBO 状态"), symbol: "target", tint: .green,
                    options: FullComboType.entries.reversed().map { ($0.wireValue, $0.displayName) }, selection: $combo)
                ScoreEntryStatusMenu(title: tr("CHAIN 状态"), symbol: "person.2.fill", tint: .blue,
                    options: FullChainType.entries.reversed().map { ($0.wireValue, tr($0.displayName)) }, selection: $chain)
            }
        }
        .padding(24).background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
    }
}
