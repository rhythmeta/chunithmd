import Foundation
import Observation
import Shared

@MainActor @Observable
final class PersonalStore {
    let bridge = PersonalDataBridge(files: RhythmetaSnapshotFiles())
    private(set) var snapshot = PersonalSnapshot()
    private(set) var playRecords: [ScoreRecord] = []
    private(set) var chartProgress: [String: ChartProgress] = [:]
    private(set) var best: [BestTableEntry] = []
    private(set) var overPower: OverPowerReport?
    private(set) var rating = 0.0
    private(set) var revision = 0
    private(set) var isSwitchingProfile = false
    var error: String?

    func reload(catalog: CatalogStore) {
        do {
            let previous = snapshot.activeProfile
            snapshot = try JSONDecoder().decode(PersonalSnapshot.self, from: Data(try bridge.snapshotJson().utf8))
            if previous?.id != snapshot.activeProfile?.id || previous?.server != snapshot.activeProfile?.server {
                overPower = nil
            }
            playRecords = try bridge.playHistory()
            chartProgress = try bridge.chartProgress()
            if let bundle = catalog.bundle {
                best = try bridge.bestEntries(bundle: bundle)
                rating = try bridge.rating(bundle: bundle).displayedRating
            }
            catalog.server = snapshot.activeProfile?.server ?? "jp"
            catalog.favorites = snapshot.favoriteSongIds
            revision += 1
        } catch { self.error = error.localizedDescription }
    }

    func activateProfile(id: String, catalog: CatalogStore) async throws {
        guard !isSwitchingProfile else { throw CocoaError(.fileWriteUnknown) }
        isSwitchingProfile = true
        defer { isSwitchingProfile = false }

        for _ in 0..<3 {
            try Task.checkCancellation()
            let catalogJSON = catalog.bundleJson
            let query = catalog.profileQuery
            let prepared = try await PersonalProfileSwitch.prepare(id: id, catalogJSON: catalogJSON, query: query)
            defer { try? FileManager.default.removeItem(at: prepared.stagedSnapshot.deletingLastPathComponent()) }
            try Task.checkCancellation()
            guard catalog.bundleJson == catalogJSON, catalog.profileQuery == query else { continue }

            let files = RhythmetaSnapshotFiles()
            guard try files.commitProfileSwitch(prepared.stagedSnapshot, replacing: prepared.generation) else { continue }
            snapshot = prepared.snapshot
            playRecords = prepared.playRecords
            chartProgress = prepared.chartProgress
            best = prepared.best
            rating = prepared.rating
            overPower = nil
            catalog.applyProfileContext(
                server: snapshot.activeProfile?.server ?? "jp",
                favorites: snapshot.favoriteSongIds,
                update: prepared.catalogUpdate
            )
            revision += 1
            return
        }

        throw CocoaError(.fileWriteUnknown)
    }

    func reloadOverPower(bundle: CatalogBundle?) async {
        guard let bundle else { overPower = nil; return }
        let revision = self.revision
        do {
            let report = try await bridge.overPower(bundle: bundle)
            guard !Task.isCancelled, revision == self.revision else { return }
            overPower = report
        } catch {
            guard !Task.isCancelled, revision == self.revision else { return }
            overPower = nil
            self.error = error.localizedDescription
        }
    }

    func perform(catalog: CatalogStore, _ action: () throws -> Void) {
        do { try action(); reload(catalog: catalog) }
        catch { self.error = error.localizedDescription }
    }

    func history(songID: String, sheetID: String, sort: ScoreHistorySort = .time) -> [ScoreRecord] {
        bridge.chartHistory(records: playRecords, songId: songID, sheetId: sheetID, sort: sort)
    }
}
