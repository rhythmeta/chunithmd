import Foundation
import Shared

nonisolated struct CatalogProfileQuery: Equatable, Sendable {
    struct Update: Sendable {
        var allSongs: [CatalogSongViewData]?
        var results: [CatalogSongViewData]?
        var errorMessage: String?
    }

    let search: String
    let sort: String
    let ascending: Bool
    let filters: CatalogFilterState
    let server: String
    let favorites: [String]
    let aliases: [String: [String]]

    func switching(to newServer: String, favorites newFavorites: [String], bundle: CatalogBundle?) -> Update {
        guard let bundle, newServer != server || newFavorites != favorites else { return Update() }
        var update = Update()
        if newServer != server {
            update.allSongs = allSongs(bundle: bundle, server: newServer)
        }
        do {
            update.results = try results(bundle: bundle, server: newServer, favorites: newFavorites)
        } catch {
            update.errorMessage = error.localizedDescription
        }
        return update
    }

    func allSongs(bundle: CatalogBundle, server: String) -> [CatalogSongViewData] {
        let json = NativeCatalogQuery.shared.songs(bundle: bundle, server: server)
        return (try? JSONDecoder().decode([CatalogSongViewData].self, from: Data(json.utf8))) ?? []
    }

    private func aliasesJSON() throws -> String {
        String(decoding: try JSONEncoder().encode(aliases), as: UTF8.self)
    }

    func preparedBundle(_ bundle: CatalogBundle) throws -> CatalogBundle {
        try NativeCatalogQuery.shared.withAliases(bundle: bundle, aliasesJson: aliasesJSON())
    }

    private func requestJSON(server: String, favorites: [String]) throws -> String {
        let request: [String: Any] = [
            "search": search, "sort": sort, "ascending": ascending,
            "categories": filters.categories.sorted(), "versions": filters.versions.sorted(),
            "difficulties": filters.difficulties.sorted(),
            "playableOnly": filters.playableOnly, "hideDeleted": filters.hideDeleted,
            "favoritesOnly": filters.favoritesOnly, "favorites": favorites,
            "minLevel": filters.minLevel, "maxLevel": filters.maxLevel, "server": server,
        ]
        return String(decoding: try JSONSerialization.data(withJSONObject: request), as: UTF8.self)
    }

    func results(prepared: CatalogBundle, allSongs: [CatalogSongViewData]) throws -> [CatalogSongViewData] {
        let json = try NativeCatalogQuery.shared.searchPositions(
            bundle: prepared, requestJson: requestJSON(server: server, favorites: favorites)
        )
        let positions = try JSONDecoder().decode([Int].self, from: Data(json.utf8))
        return try positions.map { position in
            guard allSongs.indices.contains(position) else { throw CocoaError(.coderReadCorrupt) }
            return allSongs[position]
        }
    }

    private func results(bundle: CatalogBundle, server: String, favorites: [String]) throws -> [CatalogSongViewData] {
        let json = try NativeCatalogQuery.shared.search(
            bundle: bundle, requestJson: requestJSON(server: server, favorites: favorites), aliasesJson: aliasesJSON()
        )
        return try JSONDecoder().decode([CatalogSongViewData].self, from: Data(json.utf8))
    }
}
