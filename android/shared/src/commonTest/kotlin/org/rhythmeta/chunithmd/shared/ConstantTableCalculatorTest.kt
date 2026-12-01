package org.rhythmeta.chunithmd.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class ConstantTableCalculatorTest {
    @Test
    fun tableIncludesAllRegularChartsAndBestScoreBadges() {
        val bundle = CatalogBundle(1, Catalog(songs = listOf(CatalogSong("song", "Song", sheets = listOf(
            CatalogSheet("std", "master", internalLevelValue = 14.9, regions = mapOf("jp" to true)),
            CatalogSheet("std", "ultima", internalLevelValue = 15.2, regions = mapOf("jp" to false)),
            CatalogSheet("we", "world's end", levelValue = 5.0, regions = mapOf("jp" to true)),
        )))))
        val records = listOf(
            ScoreRecord("best", "p", "song", "song:std:master", 1_010_000, "SSS+", 1,
                fullCombo = "alljusticecritical", fullChain = "fullchain2"),
            ScoreRecord("later", "p", "song", "song:std:master", 950_000, "AAA", 2),
        )
        val entries = buildConstantTableResponse(bundle, records, ProfileServer.Jp, setOf("song")).entries
        assertEquals(2, entries.size)
        val master = entries.first { it.difficulty == "master" }
        assertEquals(14.9, master.constant)
        assertEquals(1_010_000, master.score)
        assertEquals("SSS+", master.rank)
        assertEquals("AJC", master.fullCombo)
        assertEquals("金 FC", master.fullChain)
        assertEquals(true, master.isFavorite)
        assertEquals(true, master.playableInActiveServer)
        val ultima = entries.first { it.difficulty == "ultima" }
        assertEquals(15.2, ultima.constant)
        assertEquals(false, ultima.playableInActiveServer)
        assertEquals(null, ultima.score)
    }

    @Test
    fun worldsEndEntriesRespectAvailabilityFilters() {
        val bundle = CatalogBundle(1, Catalog(songs = listOf(
            CatalogSong("we", "WE Song", sheets = listOf(
                CatalogSheet("we", "【狂】", level = "☆☆☆☆", levelValue = 104.0, regions = mapOf("jp" to true)),
            )),
            CatalogSong("weIntl", "WE Intl", sheets = listOf(
                CatalogSheet("we", "【嘘】", level = "☆☆☆", levelValue = 103.0, regions = mapOf("intl" to true)),
            )),
            CatalogSong("weDeleted", "WE Deleted", sheets = listOf(
                CatalogSheet("we", "【？】", level = "☆☆", levelValue = 102.0),
            )),
        )))
        val all = buildWeTableResponse(bundle, emptyList(), ProfileServer.Jp)
        assertEquals(3, all.entries.size)
        assertEquals("WE Song", all.entries.first { it.songId == "we" }.title)
        assertEquals("狂", all.entries.first { it.songId == "we" }.difficulty)
        assertEquals(4, all.entries.first { it.songId == "we" }.star)

        assertEquals(
            listOf("we"),
            filterConstantTableEntries(all.entries, CatalogFilters(playableOnly = true)).map { it.songId },
        )
        assertEquals(
            setOf("we", "weIntl"),
            filterConstantTableEntries(all.entries, CatalogFilters(hideDeleted = true)).map { it.songId }.toSet(),
        )
        assertEquals(listOf("★4", "★3", "★2"), weTableSections(all.entries).map { it.constantLabel })
    }

    @Test
    fun filtersPlayableAndDeletedFlags() {
        val entries = listOf(
            entry("playable", "Playable", 14.0, playable = true, available = true),
            entry("unavailable", "Unavailable", 14.0, playable = false, available = true),
            entry("deleted", "Deleted", 14.0, playable = false, available = false),
        )
        assertEquals(
            listOf("playable"),
            filterConstantTableEntries(entries, CatalogFilters(playableOnly = true, hideDeleted = true)).map { it.sheetKey },
        )
        assertEquals(
            listOf("playable"),
            filterConstantTableEntries(entries, CatalogFilters(playableOnly = true)).map { it.sheetKey },
        )
        assertEquals(
            listOf("playable", "unavailable"),
            filterConstantTableEntries(entries, CatalogFilters(hideDeleted = true)).map { it.sheetKey },
        )
        assertEquals(
            listOf("playable", "unavailable", "deleted"),
            filterConstantTableEntries(entries, CatalogFilters()).map { it.sheetKey },
        )
    }

    @Test
    fun baseLevelsAndSectionsMatchMaimaidBuckets() {
        val entries = listOf(
            entry("a", "A", 16.0),
            entry("b", "B", 15.9),
            entry("c", "C", 13.9),
        )

        assertEquals(listOf(15, 13), ConstantTableResponse(entries).availableBaseLevels)
        assertEquals(listOf("16.0", "15.9"), constantTableSections(entries, 15).map { it.constantLabel })
        assertEquals("15~16", constantTableBaseLevelLabel(15))
    }

    @Test
    fun filtersFavoritesCategoriesAndVersions() {
        val entries = listOf(
            entry("favorite", "Favorite", 13.0, category = "maimai", version = "current", favorite = true),
            entry("other", "Other", 13.0, category = "maimai", version = "old"),
        )

        val result = filterConstantTableEntries(
            entries,
            CatalogFilters(
                categories = setOf("maimai"),
                versions = setOf("current"),
                favoritesOnly = true,
            ),
        )
        assertEquals(listOf("favorite"), result.map { it.sheetKey })
    }

    @Test
    fun entriesSortByTitleThenDifficulty() {
        val entries = listOf(
            entry("master", "Same", 14.5, difficulty = "master"),
            entry("expert", "Same", 14.5, difficulty = "expert"),
            entry("alpha", "Alpha", 14.5, difficulty = "expert"),
        )
        assertEquals(listOf("alpha", "master", "expert"), constantTableSections(entries, 14).single().entries.map { it.sheetKey })
    }

    private fun entry(
        key: String,
        title: String,
        constant: Double,
        difficulty: String = "master",
        category: String? = null,
        version: String? = null,
        favorite: Boolean = false,
        playable: Boolean = true,
        available: Boolean = true,
    ) = ConstantTableEntry(
        sheetKey = key,
        songId = key,
        title = title,
        imageName = "$key.png",
        difficulty = difficulty,
        type = "std",
        constant = constant,
        category = category,
        version = version,
        isFavorite = favorite,
        playableInActiveServer = playable,
        availableAnywhere = available,
    )
}
