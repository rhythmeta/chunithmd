package org.rhythmeta.chunithmd.shared

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.localization.tr

enum class CatalogSort(val wireValue: String) {
    Default("default"),
    Title("title"),
    VersionDate("versionDate"),
    Difficulty("difficulty"),
}

data class CatalogFilters(
    val categories: Set<String> = emptySet(),
    val versions: Set<String> = emptySet(),
    val difficulties: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
    val minLevel: Double = 1.0,
    val maxLevel: Double = 16.0,
    val playableOnly: Boolean = false,
    val hideDeleted: Boolean = false,
    val favoritesOnly: Boolean = false,
)

private val whitespace = Regex("\\s+")
private fun normalize(value: String): String {
    val text = SearchTextNormalizer.normalize(value).trim()
    // Most fields already have single spaces. Avoid a regex replacement for those.
    return if (text.any { it != ' ' && it.isWhitespace() } || "  " in text) text.replace(whitespace, " ") else text
}

internal class CatalogIndex(bundle: CatalogBundle) {
    class Row(val position: Int, val song: CatalogSong) {
        val title by lazy { normalize(song.title) }
    }

    val rows = bundle.catalog.songs.mapIndexed(::Row)
    val byTitle by lazy { rows.sortedWith(compareBy({ it.title }, { it.song.songId })) }
    val songsByTitle by lazy { byTitle.map { it.song } }
    val byId by lazy {
        buildMap {
            for (row in rows) if (row.song.songId !in this) put(row.song.songId, row.song)
        }
    }
    val searchFields by lazy {
        rows.map { row ->
            val song = row.song
            buildList {
                add(row.title)
                val display = CatalogSongFormatter.displayTitle(song)
                if (display != song.title) add(normalize(display))
                add(normalize(song.artist))
                if (song.songId != song.title) add(normalize(song.songId))
                for (alias in bundle.aliases[song.songId].orEmpty()) add(normalize(alias))
            }
        }
    }
}

object CatalogQuery {
    private val noFilters = CatalogFilters()

    suspend fun prepareSearch(bundle: CatalogBundle) {
        withContext(Dispatchers.Default) {
            bundle.queryIndex.searchFields
            Unit
        }
    }

    fun availableCategories(bundle: CatalogBundle): List<String> = bundle.catalog.songs
        .map { it.category }
        .filterNot(::isWorldsEndCategory)
        .distinct()
        .sorted()
    fun availableVersions(bundle: CatalogBundle): List<String> = bundle.catalog.versions.map { it.version }
    fun availableTypes(bundle: CatalogBundle): List<String> =
        bundle.catalog.songs.flatMap { song -> song.sheets.map { it.normalizedType() } }.distinct().sorted()

    fun filterAndSort(
        bundle: CatalogBundle,
        search: String = "",
        sort: CatalogSort = CatalogSort.Default,
        ascending: Boolean = true,
        filters: CatalogFilters = CatalogFilters(),
        playableRegion: String = "jp",
        favoriteSongIds: Set<String> = emptySet(),
    ): List<CatalogSong> {
        if (search.isEmpty() && filters == noFilters) {
            if (sort == CatalogSort.Default) return bundle.catalog.songs.directed(ascending)
            if (sort == CatalogSort.Title) return bundle.queryIndex.songsByTitle.directed(ascending)
        }
        return matchingRows(bundle, search, sort, ascending, filters, playableRegion, favoriteSongIds)
            .map { it.song }
    }

    internal fun matchingRows(
        bundle: CatalogBundle,
        search: String,
        sort: CatalogSort,
        ascending: Boolean,
        filters: CatalogFilters,
        playableRegion: String,
        favoriteSongIds: Set<String>,
    ): List<CatalogIndex.Row> {
        val query = normalize(search)
        val index = bundle.queryIndex
        val fields = if (query.isEmpty()) null else index.searchFields
        val rows = if (sort == CatalogSort.Title) index.byTitle else index.rows
        val selectedCategories = filters.categories.filterNot(::isWorldsEndCategory)
        val filtered = if (filters == noFilters && fields == null) rows else rows.filter { row ->
            val song = row.song
            (fields == null || fields[row.position].any { it.contains(query) }) &&
                (selectedCategories.isEmpty() || song.category in selectedCategories) &&
                (filters.versions.isEmpty() || song.version in filters.versions) &&
                (filters.difficulties.isEmpty() || matchesDifficultyFilter(
                    song = song,
                    selected = filters.difficulties,
                    minLevel = filters.minLevel,
                    maxLevel = filters.maxLevel,
                )) &&
                (filters.types.isEmpty() || song.sheets.any { it.normalizedType() in filters.types }) &&
                (!filters.playableOnly || song.isPlayableIn(playableRegion)) &&
                (!filters.hideDeleted || song.isPlayableInAnyServer()) &&
                (!filters.favoritesOnly || song.songId in favoriteSongIds)
        }
        return when (sort) {
            CatalogSort.Default, CatalogSort.Title -> filtered.directed(ascending)
            CatalogSort.VersionDate -> sortByVersionDate(filtered,
                bundle.catalog.versions.mapIndexed { i, version -> version.version to i }.toMap(), ascending)
            CatalogSort.Difficulty -> sortByDifficulty(filtered, ascending)
        }
    }

    private fun sortByVersionDate(
        songs: List<CatalogIndex.Row>,
        versionOrder: Map<String, Int>,
        ascending: Boolean,
    ): List<CatalogIndex.Row> {
        val (known, unknown) = songs.partition { !it.song.isDeletedInJp() && versionOrder[it.song.version] != null }
        val comparator = compareBy<CatalogIndex.Row>(
            { versionOrder[it.song.version] ?: 0 },
            { it.song.releaseDate.orEmpty() },
            { it.title },
        )
        val orderedKnown = known.sortedWith(comparator).directed(ascending)

        // Missing-version and deleted songs have no reliable release position.
        // Keep that bucket on the old side regardless of the selected direction.
        return if (ascending) unknown + orderedKnown else orderedKnown + unknown
    }

    private fun sortByDifficulty(songs: List<CatalogIndex.Row>, ascending: Boolean): List<CatalogIndex.Row> {
        val result = songs.toMutableList()
        val values = songs.map { it.song.difficultySortValue() }
        val positionsByType = songs.indices.filter { values[it] != null }.groupBy { songs[it].song.isWorldsEnd() }
        for (positions in positionsByType.values) {
            val ordered = if (ascending) positions.sortedBy { values[it] } else positions.sortedByDescending { values[it] }
            positions.forEachIndexed { index, position -> result[position] = songs[ordered[index]] }
        }
        return result
    }

    private fun CatalogSong.difficultySortValue(): Double? {
        if (isDeletedInJp()) return null
        return if (isWorldsEnd()) {
            highestJpWorldsEndStars()?.toDouble()
        } else {
            highestJpStandardLevel()
        }
    }

    private fun matchesDifficultyFilter(
        song: CatalogSong,
        selected: Set<String>,
        minLevel: Double,
        maxLevel: Double,
    ): Boolean {
        return selected.any { difficulty ->
            if (difficulty.equals("world's end", ignoreCase = true)) {
                song.isWorldsEnd()
            } else {
                song.sheets.any { sheet ->
                    sheet.normalizedDifficulty() == difficulty &&
                        sheet.levelValue != null && sheet.levelValue in minLevel..maxLevel
                }
            }
        }
    }

    private fun <T> List<T>.directed(ascending: Boolean): List<T> = if (ascending) this else asReversed()

    fun searchAndFilterJson(
        bundleJson: String,
        search: String,
        sort: String,
        ascending: Boolean,
        categories: List<String>,
        versions: List<String>,
        difficulties: List<String>,
        types: List<String>,
        playableOnly: Boolean,
    ): String = searchAndFilterJson(
        bundleJson = bundleJson,
        search = search,
        sort = sort,
        ascending = ascending,
        categories = categories,
        versions = versions,
        difficulties = difficulties,
        types = types,
        playableOnly = playableOnly,
        hideDeleted = false,
        playableRegion = "jp",
        favoriteSongIds = emptyList(),
        favoritesOnly = false,
    )

    fun searchAndFilterJson(
        bundleJson: String,
        search: String,
        sort: String,
        ascending: Boolean,
        categories: List<String>,
        versions: List<String>,
        difficulties: List<String>,
        types: List<String>,
        playableOnly: Boolean,
        hideDeleted: Boolean,
        playableRegion: String,
        favoriteSongIds: List<String>,
        favoritesOnly: Boolean,
    ): String {
        val bundle = CatalogJson.decodeBundle(bundleJson)
        requireSupportedBundle(bundle)
        val selectedSort = CatalogSort.entries.firstOrNull { it.wireValue == sort } ?: CatalogSort.Default
        val results = filterAndSort(
            bundle = bundle,
            search = search,
            sort = selectedSort,
            ascending = ascending,
            filters = CatalogFilters(
                categories = categories.toSet(),
                versions = versions.toSet(),
                difficulties = difficulties.map(::normalize).toSet(),
                types = types.map(::normalize).toSet(),
                playableOnly = playableOnly,
                hideDeleted = hideDeleted,
                favoritesOnly = favoritesOnly,
            ),
            playableRegion = playableRegion,
            favoriteSongIds = favoriteSongIds.toSet(),
        )
        return CatalogJson.codec.encodeToString(results)
    }
}

fun isWorldsEndCategory(value: String): Boolean = when (value.trim().lowercase()) {
    "we", "world's end", "worlds end" -> true
    else -> false
}

fun requireSupportedBundle(bundle: CatalogBundle) {
    require(bundle.schemaVersion == 1) { tr("Unsupported catalog schema version {0}.", bundle.schemaVersion) }
    require(bundle.catalog.songs.all { it.songId.isNotBlank() && it.title.isNotBlank() }) {
        tr("Catalog contains a song without a stable ID or title.")
    }
}
