import Foundation
import Shared

nonisolated struct PersonalProfileSwitch {
    let generation: UInt64
    let stagedSnapshot: URL
    let snapshot: PersonalSnapshot
    let playRecords: [ScoreRecord]
    let chartProgress: [String: ChartProgress]
    let best: [BestTableEntry]
    let rating: Double
    let catalogUpdate: CatalogProfileQuery.Update

    @concurrent
    static func prepare(
        id: String, catalogJSON: String, query: CatalogProfileQuery
    ) async throws -> sending PersonalProfileSwitch {
        let files = RhythmetaSnapshotFiles()
        let generation = files.snapshotGeneration()
        let bundle = catalogJSON.isEmpty ? nil : CatalogJson.shared.decodeBundle(source: catalogJSON)
        let bridge = PersonalDataBridge(files: files)
        let prepared = try bridge.prepareProfileSwitch(id: id, bundle: bundle)
        let snapshot = try JSONDecoder().decode(PersonalSnapshot.self, from: Data(prepared.snapshotJson.utf8))
        let catalogUpdate = query.switching(
            to: snapshot.activeProfile?.server ?? "jp", favorites: snapshot.favoriteSongIds, bundle: bundle
        )
        try Task.checkCancellation()
        return PersonalProfileSwitch(
            generation: generation,
            stagedSnapshot: try files.stageProfileSwitch(prepared.encodedSnapshot),
            snapshot: snapshot,
            playRecords: prepared.playRecords,
            chartProgress: prepared.chartProgress,
            best: prepared.best,
            rating: prepared.rating,
            catalogUpdate: catalogUpdate
        )
    }
}
