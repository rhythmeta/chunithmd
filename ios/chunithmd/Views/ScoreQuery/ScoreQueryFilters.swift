import Shared

/// Native form state; matching and sorting are performed by the shared query.
struct ScoreQueryFilters: Equatable {
    var difficulties: Set<String> = []
    var ranks: Set<String> = []
    var fullCombos: Set<String> = []
    var fullChains: Set<String> = []
    var clears: Set<String> = []

    var categories: Set<String> = []
    var versions: Set<String> = []
    var types: Set<String> = []
    var minLevel = 1.0
    var maxLevel = 16.0

    init() {}

    init(_ shared: ScoreQueryFilterSettings) {
        difficulties = shared.difficulties
        ranks = shared.ranks
        fullCombos = shared.fullCombos
        fullChains = shared.fullChains
        clears = shared.clears
        categories = shared.categories
        versions = shared.versions
        types = shared.types
        minLevel = shared.minLevel
        maxLevel = shared.maxLevel
    }

    var shared: ScoreQueryFilterSettings {
        ScoreQueryFilterSettings(
            difficulties: difficulties,
            ranks: ranks,
            fullCombos: fullCombos,
            fullChains: fullChains,
            clears: clears,
            categories: categories,
            versions: versions,
            types: types,
            minLevel: minLevel,
            maxLevel: maxLevel
        )
    }
}
