import Shared
import SwiftUI

struct ConstantTableTile: View {
    let entry: ConstantTableEntry
    let includesScores: Bool
    let song: CatalogSongViewData?
    @Environment(CatalogStore.self) private var catalog
    @Environment(SongNavigation.self) private var navigation
    @State private var identity = UUID()

    var body: some View {
        Button {
            if let song { navigation.open(song, sheetID: entry.type + ":" + entry.difficulty, sourceID: identity) }
        } label: { jacket }
        .buttonStyle(.plain).disabled(song == nil)
        .modifier(SongTransitionSource(id: identity))
        .accessibilityIdentifier("constant-tile-" + entry.sheetKey)
        .accessibilityLabel(accessibleTitle)
        .accessibilityValue(accessibleScores)
    }

    private var jacket: some View {
        JacketImage(url: catalog.jacketURL(for: entry.imageName))
            .aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 9))
            .overlay {
                if includesScores, let rank = entry.rank {
                    GridScoreBadge(labels: [.init(id: 0, text: rank, tint: scoreRankColor(rank))],
                                   compact: true, cornerRadius: 9)
                }
            }
            .overlay {
                if includesScores, let combo = entry.fullCombo {
                    GridScoreBadge(labels: [.init(id: 1, text: tr(combo), tint: scoreQueryComboColor(combo))],
                                   compact: true, cornerRadius: 9, corner: .bottomLeading)
                }
            }
            .overlay {
                if includesScores, let chain = entry.fullChain {
                    GridScoreBadge(labels: [.init(id: 2, text: tr(chain), tint: scoreQueryChainColor(chain))],
                                   compact: true, cornerRadius: 9, corner: .topTrailing)
                }
            }
            .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(difficultyStyle(entry.difficulty, type: entry.type), lineWidth: 1.5) }
            .overlay(alignment: .topLeading) {
                if entry.type.lowercased() == "we" {
                    Text(entry.difficulty)
                        .font(.system(size: 9, weight: .bold))
                        .foregroundStyle(Color(red: 0.902, green: 0.639, blue: 0.761))
                        .padding(.horizontal, 4).padding(.vertical, 1)
                        .background(Color.black.opacity(0.72), in: .rect(cornerRadius: 3))
                        .padding(4)
                }
            }
    }

    private var accessibleTitle: String {
        [entry.title, entry.difficulty.uppercased(), entry.constant.formatted(.number.precision(.fractionLength(1)))].joined(separator: ", ")
    }

    private var accessibleScores: String {
        guard includesScores else { return "" }
        let labels: [String?] = [entry.rank, entry.fullCombo, entry.fullChain]
        return labels.compactMap { $0 }.map { tr($0) }.joined(separator: ", ")
    }
}
