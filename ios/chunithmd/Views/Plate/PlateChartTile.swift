import Shared
import SwiftUI

struct PlateChartTile: View {
    let entry: PlateChartEntry
    let tint: Color
    let song: CatalogSongViewData?
    @Environment(CatalogStore.self) private var catalog
    @Environment(SongNavigation.self) private var navigation
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiateWithoutColor
    @State private var identity = UUID()

    var body: some View {
        Button {
            if let song { navigation.open(song, sheetID: entry.sheet.type + ":" + entry.sheet.difficulty, sourceID: identity) }
        } label: {
            JacketImage(url: catalog.jacketURL(for: entry.song.imageName))
                .aspectRatio(1, contentMode: .fit)
                .saturation(entry.achieved ? 1 : 0.08)
                .brightness(entry.achieved ? -0.08 : 0)
                .overlay(alignment: .bottom) {
                    if entry.achieved {
                        LinearGradient(colors: [.clear, tint.opacity(0.75)], startPoint: .top, endPoint: .bottom).frame(height: 22)
                    }
                }
                .clipShape(.rect(cornerRadius: 12))
                .overlay {
                    if !entry.achieved && differentiateWithoutColor {
                        Image(systemName: "circle.dashed").font(.title3).foregroundStyle(.white.opacity(0.85)).shadow(radius: 4)
                    }
                }
                .overlay {
                    if let label = entry.achievementLabel {
                        GridScoreBadge(labels: [.init(id: 0, text: tr(label), tint: plateAchievementColor(label))],
                                       compact: true, cornerRadius: 12)
                    }
                }
                .overlay {
                    RoundedRectangle(cornerRadius: 12).strokeBorder(entry.achieved ? tint.opacity(0.7) : Color.primary.opacity(0.08), lineWidth: entry.achieved ? 2 : 1)
                }
        }
        .buttonStyle(.plain).disabled(song == nil)
        .modifier(SongTransitionSource(id: identity))
        .accessibilityIdentifier("plate-tile-" + entry.sheetKey)
        .accessibilityLabel([song?.displayTitle ?? CatalogSongFormatter.shared.displayTitle(song: entry.song), entry.sheet.difficulty.uppercased()].joined(separator: ", "))
        .accessibilityValue([entry.achieved ? tr("已完成") : tr("未完成"), entry.achievementLabel.map { tr($0) } ?? ""].joined(separator: " "))
    }
}
