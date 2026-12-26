import Shared
import SwiftUI

struct DanTrackRow: View {
    let track: DanTrack
    let match: DanSongMatch?
    let pool: DanPool?
    let score: Int32?
    let onOpen: (UUID) -> Void
    @Environment(CatalogStore.self) private var catalog
    @State private var identity = UUID()

    private var available: Bool { match != nil || pool != nil }

    var body: some View {
        let tint = pool == nil ? difficultyStyle(track.difficulty) : AnyShapeStyle(Color.accentColor)
        let stripe = pool == nil ? difficultyStyle(track.difficulty, vertical: true) : tint
        Button { onOpen(identity) } label: {
            HStack(spacing: 10) {
                Capsule().fill(stripe).frame(width: 4, height: 44)
                jacket
                VStack(alignment: .leading, spacing: 5) {
                    SongDetailText(text: pool?.poolTitle() ?? track.displayTitle ?? track.title,
                                   font: .subheadline.bold(), color: available ? .primary : .secondary,
                                   lineHeight: 20, alignment: .leading)
                    if let pool {
                        Text(pool.poolSummary()).font(.caption).foregroundStyle(tint)
                    } else {
                        HStack(spacing: 5) {
                            Text(track.isWorldsEnd ? track.level : track.difficulty)
                                .font(.caption.bold()).foregroundStyle(tint)
                            if !track.isWorldsEnd {
                                Text("Lv." + track.level + (track.constant.map { " (\($0.doubleValue))" } ?? ""))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .lineLimit(1).minimumScaleFactor(0.8)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                VStack(alignment: .trailing, spacing: 6) {
                    if let score {
                        Text(Int(score).formatted()).font(.caption2.bold().monospacedDigit())
                            .padding(.horizontal, 8).padding(.vertical, 4)
                            .background(tint.opacity(0.12), in: Capsule())
                    } else if pool == nil && match?.variants.isEmpty != false {
                        Text(available ? tr("暂无成绩") : tr("未收录"))
                            .font(.caption2.bold()).foregroundStyle(.secondary)
                    }
                    if available {
                        Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
                    }
                }
            }
            .padding(10).frame(minHeight: 76)
            .background(.quaternary.opacity(0.45), in: .rect(cornerRadius: 15))
            .overlay { RoundedRectangle(cornerRadius: 15).strokeBorder(tint.opacity(0.12)) }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .disabled(!available)
        .modifier(SongTransitionSource(id: identity))
    }

    private var jacket: some View {
        Group {
            if let song = match?.song {
                JacketImage(url: catalog.jacketURL(for: song.imageName))
            } else {
                Rectangle().fill(.quaternary)
                    .overlay { Image(systemName: pool == nil ? "questionmark" : "shuffle").foregroundStyle(.secondary) }
                    .accessibilityHidden(true)
            }
        }
        .frame(width: 50, height: 50)
        .clipShape(.rect(cornerRadius: 12))
    }
}
