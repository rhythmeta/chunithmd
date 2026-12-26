import Shared
import SwiftUI

struct DanDetailView: View {
    let version: String
    let className: String
    @Environment(CatalogStore.self) private var catalog
    @Environment(PersonalStore.self) private var personal
    @Environment(SongNavigation.self) private var navigation
    @State private var courses: [DanCourse] = []
    @State private var pools: [String: DanPool] = [:]
    @State private var index: DanSongIndex?
    @State private var scores: [String: ScoreRecord] = [:]
    @State private var choices: DanChoices?
    @State private var pendingSong: DanSongMatch?
    @State private var source = UUID()

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                Text(version).font(.subheadline.bold()).foregroundStyle(.secondary)
                    .padding(.leading, 4).accessibilityAddTraits(.isHeader)
                if let index {
                    ForEach(courses.indices, id: \.self) { i in
                        let course = courses[i]
                        DanCourseCard(course: course) {
                            ForEach(course.tracks.indices, id: \.self) { slot in
                                row(course.tracks[slot], index: index)
                            }
                        }
                    }
                } else {
                    ContentUnavailableView(tr("段位数据不可用"), systemImage: "medal")
                }
            }
            .padding(.horizontal, 14).padding(.top, 10).padding(.bottom, 24)
        }
        .background(AppTheme.page)
        .navigationTitle(className)
        .navigationBarTitleDisplayMode(.large)
        .task(id: catalog.manifest?.sha256) { loadClass() }
        .task(id: personal.revision) {
            do { scores = try personal.bridge.danBestScores() }
            catch { scores = [:]; personal.error = error.localizedDescription }
        }
        .sheet(item: $choices, onDismiss: openPendingSong) { selection in
            NavigationStack {
                ScrollView {
                    LazyVStack(spacing: 8) {
                        if selection.charts.isEmpty {
                            Text(tr("没有符合条件的谱面")).foregroundStyle(.secondary)
                        } else if let index {
                            ForEach(selection.charts.indices, id: \.self) { i in
                                row(selection.charts[i], index: index)
                            }
                        }
                    }
                    .padding(14)
                }
                .background(AppTheme.page)
                .navigationTitle(selection.title)
                .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.medium, .large])
            .presentationDragIndicator(.visible)
        }
    }

    private func loadClass() {
        guard let bundle = catalog.bundle,
              let group = bundle.dan?.versions.first(where: { $0.name == version })?.classes.first(where: { $0.name == className })
        else { index = nil; return }
        courses = group.courses
        pools = bundle.danPools(version: version, courses: courses)
        index = DanSongIndex(songs: bundle.catalog.songs)
    }

    private func row(_ track: DanTrack, index: DanSongIndex) -> some View {
        let match = index.resolve(track: track)
        let pool = track.poolId.flatMap { pools[$0] }
        let score = match?.sheetKey.flatMap { scores[$0]?.score }
        return DanTrackRow(track: track, match: match, pool: pool, score: score) { id in
            if let pool {
                source = id
                choices = DanChoices(title: pool.poolTitle(), charts: pool.charts)
            } else if let match, !match.variants.isEmpty {
                source = id
                choices = DanChoices(title: track.title, charts: match.variants)
            } else if let match {
                pendingSong = match
                if choices != nil {
                    choices = nil
                } else {
                    source = id
                    openPendingSong()
                }
            }
        }
    }

    private func openPendingSong() {
        defer { pendingSong = nil }
        guard let match = pendingSong,
              let song = catalog.allSongs.first(where: { $0.id == match.song.songId }) else { return }
        let sheet = match.sheetKey.map { String($0.dropFirst(song.id.count + 1)) }
        navigation.open(song, sheetID: sheet, sourceID: source)
    }
}
