import Shared
import SwiftUI

/// A score-query result inside the native inset-grouped list, laid out like `BestTableRow`.
struct ScoreQueryRow: View {
    let entry: ScoreQueryEntry
    let song: CatalogSongViewData?
    @Environment(CatalogStore.self) private var catalog
    @Environment(SongNavigation.self) private var navigation
    @Environment(\.colorScheme) private var colorScheme
    @State private var identity = UUID()

    /// Status badges share the score line's font size so every row lines up.
    private static let badgeFont = Font.system(size: 9, weight: .bold)

    private var tint: AnyShapeStyle { difficultyStyle(entry.difficulty, type: entry.type) }
    private var clear: String? { ClearType.companion.displayName(value: entry.clear).map { tr($0) } }
    private var combo: String? { ScoreQueryCalculatorKt.displayFullCombo(value: entry.fullCombo).map { tr($0) } }
    private var chain: String? { ScoreQueryCalculatorKt.displayFullChain(value: entry.fullChain).map { tr($0) } }

    var body: some View {
        Button {
            if let song { navigation.open(song, sheetID: entry.type + ":" + entry.difficulty, sourceID: identity) }
        } label: {
            ScoreEntryRowLabel(title: entry.title, jacket: catalog.jacketURL(for: entry.imageName),
                               tint: tint, rank: entry.rank, score: entry.score) {
                if clear != nil || combo != nil || chain != nil {
                    ViewThatFits(in: .horizontal) {
                        statusBadges
                        ScrollView(.horizontal) { statusBadges }.scrollIndicators(.hidden)
                    }
                }
            } value: {
                if entry.hasRating {
                    Text(entry.rating, format: .number.precision(.fractionLength(2)))
                        .font(.system(.headline, design: .rounded, weight: .black))
                        .foregroundStyle(ratingTierStyle(entry.rating))
                        .brightness(colorScheme == .light ? -0.2 : 0)
                    Text(tr("定数 {0}", entry.level.formatted(.number.precision(.fractionLength(1)))))
                        .font(.caption2).foregroundStyle(.secondary)
                } else {
                    Text(tr("WORLD'S END")).font(.caption2).foregroundStyle(.secondary)
                }
            }
        }
        .buttonStyle(.plain).disabled(song == nil)
        .modifier(SongTransitionSource(id: identity))
        .accessibilityIdentifier("score-query-row-" + entry.sheetKey)
        .accessibilityLabel("\(entry.title), \(entry.difficulty.uppercased()), \(entry.score.formatted()), \(entry.rank), \(clear ?? ""), \(combo ?? ""), \(chain ?? ""), \(ratingText)")
    }

    private var statusBadges: some View {
        HStack(spacing: 4) {
            if let clear { ScoreTintBadge(text: clear, tint: AnyShapeStyle(scoreQueryClearColor(entry.clear)), font: Self.badgeFont) }
            if let combo { ScoreTintBadge(text: combo, tint: AnyShapeStyle(scoreQueryComboColor(entry.fullCombo)), font: Self.badgeFont) }
            if let chain { ScoreTintBadge(text: chain, tint: AnyShapeStyle(scoreQueryChainColor(entry.fullChain)), font: Self.badgeFont) }
        }
    }

    private var ratingText: String {
        entry.hasRating ? entry.rating.formatted(.number.precision(.fractionLength(2))) : ""
    }
}
