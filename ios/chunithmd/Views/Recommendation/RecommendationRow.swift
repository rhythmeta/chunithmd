import Shared
import SwiftUI

struct RecommendationRow: View {
    let entry: RecommendationResult
    @Environment(CatalogStore.self) private var catalog
    @Environment(SongNavigation.self) private var navigation
    @Environment(\.colorScheme) private var colorScheme
    @State private var identity = UUID()

    private var gainText: String {
        let digits = entry.potentialGain < 0.01 ? 2...5 : 2...2
        return "+" + entry.potentialGain.formatted(.number.precision(.fractionLength(digits)))
    }

    var body: some View {
        let song = catalog.allSongs.first { $0.id == entry.song.songId }
        let tint = difficultyStyle(entry.sheet.difficulty, type: entry.sheet.type)
        Button {
            if let song {
                navigation.open(song, sheetID: entry.sheet.type + ":" + entry.sheet.difficulty, sourceID: identity)
            }
        } label: {
            ScoreEntryRowLabel(
                title: CatalogSongFormatter.shared.displayTitle(song: entry.song),
                jacket: catalog.jacketURL(for: entry.song.imageName),
                tint: tint,
                rank: entry.currentScore.map { ChunithmScoreRules.shared.rank(score: $0.int32Value) },
                score: entry.currentScore?.int32Value,
                missingScoreLabel: tr("未游玩")
            ) {
                ScoreTintBadge(text: tr("目标 {0}", entry.targetRank),
                               tint: AnyShapeStyle(scoreRankColor(entry.targetRank)),
                               font: .system(size: 9, weight: .bold))
            } value: {
                Text(gainText)
                    .font(.system(.headline, design: .rounded, weight: .black))
                    .foregroundStyle(ratingTierStyle(entry.potentialRating))
                    .brightness(colorScheme == .light ? -0.2 : 0)
                Text(tr("定数 {0}", entry.constant.formatted(.number.precision(.fractionLength(1)))))
                    .font(.caption2).foregroundStyle(.secondary)
            }
        }
        .buttonStyle(.plain).disabled(song == nil)
        .accessibilityIdentifier("recommendation-row-" + entry.chartId)
        .modifier(SongTransitionSource(id: identity))
    }
}
