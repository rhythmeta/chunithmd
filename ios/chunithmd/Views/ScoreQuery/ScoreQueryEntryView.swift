import Shared
import SwiftUI

/// One score-query cover tile in the zoomable photo grid.
struct ScoreQueryEntryView: View {
    let entry: ScoreQueryEntry
    let song: CatalogSongViewData?
    var cornerRadius = 6.0
    var compact = false
    @Environment(CatalogStore.self) private var catalog
    @Environment(SongNavigation.self) private var navigation
    @State private var identity = UUID()

    var body: some View {
        Button {
            if let song { navigation.open(song, sheetID: entry.type + ":" + entry.difficulty, sourceID: identity) }
        } label: {
            tile
        }
        .buttonStyle(.plain).disabled(song == nil)
        .modifier(SongTransitionSource(id: identity))
        .accessibilityIdentifier("score-query-tile-" + entry.sheetKey)
        .accessibilityLabel("\(entry.title), \(entry.difficulty.uppercased()), \(entry.score.formatted()), \(entry.rank), \(clear ?? ""), \(combo ?? ""), \(chain ?? ""), \(ratingText)")
    }

    private var ratingText: String {
        entry.hasRating ? entry.rating.formatted(.number.precision(.fractionLength(2))) : ""
    }

    private var tint: AnyShapeStyle { difficultyStyle(entry.difficulty, type: entry.type) }
    private var clear: String? { ClearType.companion.displayName(value: entry.clear).map { tr($0) } }
    private var combo: String? { ScoreQueryCalculatorKt.displayFullCombo(value: entry.fullCombo).map { tr($0) } }
    private var chain: String? { ScoreQueryCalculatorKt.displayFullChain(value: entry.fullChain).map { tr($0) } }

    private var badges: [GridScoreBadge.Label] {
        var labels = [GridScoreBadge.Label(id: 0, text: entry.rank, tint: scoreRankColor(entry.rank))]
        if let combo { labels.append(.init(id: 1, text: combo, tint: scoreQueryComboColor(entry.fullCombo))) }
        if let chain { labels.append(.init(id: 2, text: chain, tint: scoreQueryChainColor(entry.fullChain))) }
        return labels
    }

    /// The badge sits inside the cover frame and the difficulty border paints over it, so the frame stays unbroken.
    private var tile: some View {
        JacketImage(url: catalog.jacketURL(for: entry.imageName))
            .aspectRatio(1, contentMode: .fit)
            .clipShape(.rect(cornerRadius: cornerRadius))
            .overlay { GridScoreBadge(labels: badges, compact: compact, cornerRadius: cornerRadius) }
            .overlay { RoundedRectangle(cornerRadius: cornerRadius).strokeBorder(tint, lineWidth: 2) }
    }
}
