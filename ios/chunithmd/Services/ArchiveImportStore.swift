import Foundation
import Observation
import Shared

@MainActor @Observable
final class ArchiveImportStore {
    private(set) var file: URL?
    private(set) var state = ScoreImportStore.Provider()
    private var task: Task<Void, Never>?

    func select(_ outcome: Result<[URL], Error>) {
        guard !state.busy else { return }
        do {
            guard let url = try outcome.get().first else { return }
            file = url
            state = .init()
        } catch {
            file = nil
            state = .init(error: tr("请选择有效的 CHUNITHM 存档 JSON 文件。"))
        }
    }

    func cancel() {
        task?.cancel()
        task = nil
        state = .init()
    }

    func start(personal: PersonalStore, catalog: CatalogStore) {
        guard !state.busy, let file, let id = personal.snapshot.activeProfile?.id,
              !catalog.bundleJson.isEmpty else { return }
        let catalogJSON = catalog.bundleJson
        state = .init(busy: true, phase: "Importing")
        task = Task {
            do {
                let prepared = try await Self.prepare(file: file, profileID: id, catalogJSON: catalogJSON)
                defer {
                    if let staged = prepared?.staged {
                        try? FileManager.default.removeItem(at: staged.deletingLastPathComponent())
                    }
                }
                try Task.checkCancellation()
                guard let prepared else {
                    state = .init(error: tr("请选择有效的 CHUNITHM 存档 JSON 文件。"))
                    return
                }
                guard personal.snapshot.activeProfile?.id == id, catalog.bundleJson == catalogJSON else {
                    throw CocoaError(.fileWriteUnknown)
                }
                if let staged = prepared.staged {
                    guard try RhythmetaSnapshotFiles().commitSnapshot(staged, replacing: prepared.generation) else {
                        throw CocoaError(.fileWriteUnknown)
                    }
                    personal.reload(catalog: catalog)
                }
                state = .init(result: prepared.message)
            } catch {
                guard !Task.isCancelled else { return }
                state = .init(error: tr("存档导入失败，请检查文件和网络连接。"))
            }
        }
    }

    private nonisolated struct Prepared: Sendable {
        let generation: UInt64
        let staged: URL?
        let message: String
    }

    @concurrent private static func prepare(file: URL, profileID: String, catalogJSON: String) async throws -> Prepared? {
        let text: String
        do {
            let scoped = file.startAccessingSecurityScopedResource()
            defer { if scoped { file.stopAccessingSecurityScopedResource() } }
            text = try String(contentsOf: file, encoding: .utf8)
        }
        try Task.checkCancellation()
        let files = RhythmetaSnapshotFiles()
        let generation = files.snapshotGeneration()
        let bundle = CatalogJson.shared.decodeBundle(source: catalogJSON)
        let bridge = PersonalDataBridge(files: files)
        guard let imported = try await bridge.prepareArchiveImport(bundle: bundle, profileId: profileID, text: text) else {
            return nil
        }
        try Task.checkCancellation()
        let result = imported.result
        return Prepared(
            generation: generation,
            staged: try imported.encodedSnapshot.map { try files.stageSnapshot($0) },
            message: tr("读取 {0} 条，新增 {1} 条，跳过 {2} 条", result.fetched, result.updated, result.skipped)
        )
    }
}
