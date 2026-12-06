package org.rhythmeta.chunithmd.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class ScoreQueryCalculatorTest {
    @Test
    fun statusLabelsFollowScoreQueryMapping() {
        assertEquals("FC", displayFullCombo("fc+"))
        assertEquals("AJ", displayFullCombo("ap"))
        assertEquals("AJC", displayFullCombo("ap+"))
        assertEquals("铂 FC", displayFullChain("fs+"))
        assertEquals("金 FC", displayFullChain("fdx+"))
    }

    @Test
    fun scoreQueryFilterMatchesCanonicalLabels() {
        val entry = ScoreQueryEntry(
            sheetKey = "song:std:master",
            songId = "song",
            title = "Song",
            artist = "Artist",
            aliases = emptyList(),
            imageName = "song.png",
            difficulty = "master",
            type = "std",
            level = 13.0,
            score = 1_009_000,
            rank = "SSS+",
            rating = 15.15,
            clear = "clear",
            fullCombo = "aj",
            fullChain = "fdx",
        )
        val result = filterAndSortScoreQueryEntries(
            entries = listOf(entry),
            searchText = "song",
            settings = ScoreQueryFilterSettings(
                difficulties = setOf("master"),
                ranks = setOf("SSS+"),
                fullCombos = setOf("AJ"),
                fullChains = setOf("金 FC"),
            ),
            sortMode = ScoreQuerySortMode.Rating,
            ascending = false,
        )
        assertEquals(listOf(entry), result)
    }

    @Test
    fun scoreQueryFilterMatchesClearLabels() {
        fun entry(clear: String) = ScoreQueryEntry(
            sheetKey = "song:$clear",
            songId = "song",
            title = "Song",
            artist = "Artist",
            aliases = emptyList(),
            imageName = "song.png",
            difficulty = "master",
            type = "std",
            level = 13.0,
            score = 1_009_000,
            rank = "SSS+",
            rating = 15.15,
            clear = clear,
            fullCombo = null,
            fullChain = null,
        )
        val hard = entry("hard")
        val failed = entry("failed")
        val result = filterAndSortScoreQueryEntries(
            entries = listOf(hard, failed),
            searchText = "",
            settings = ScoreQueryFilterSettings(clears = setOf("HARD")),
            sortMode = ScoreQuerySortMode.Rating,
            ascending = false,
        )
        assertEquals(listOf(hard), result)
    }

    @Test
    fun scoreQuerySearchMatchesTraditionalAndVariantTitles() {
        val entry = ScoreQueryEntry(
            sheetKey = "song:std:master",
            songId = "song",
            title = "華天月兎",
            artist = "Artist",
            aliases = emptyList(),
            imageName = "song.png",
            difficulty = "master",
            type = "std",
            level = 13.0,
            score = 1_009_000,
            rank = "SSS+",
            rating = 15.15,
            clear = "clear",
            fullCombo = "aj",
            fullChain = "fdx",
        )

        val result = filterAndSortScoreQueryEntries(
            entries = listOf(entry),
            searchText = "华天月兔",
            settings = ScoreQueryFilterSettings(),
            sortMode = ScoreQuerySortMode.Rating,
            ascending = false,
        )
        assertEquals(listOf(entry), result)
    }

    @Test
    fun chartMetadataAndConstantCombineWithStatusAndSearch() {
        val matching = queryEntry()
        val lower = matching.copy(sheetKey = "lower", level = 13.9)
        val unknownVersion = matching.copy(sheetKey = "unknown-version", version = null)
        val anotherCategory = matching.copy(sheetKey = "other", category = "VARIETY")
        val worldsEnd = matching.copy(sheetKey = "we", type = "we", difficulty = "【狂】", level = 103.0)
        val entries = listOf(matching, lower, unknownVersion, anotherCategory, worldsEnd)
        val filters = ScoreQueryFilterSettings(
            versions = setOf("X"),
            categories = setOf("ORIGINAL"),
            types = setOf("std"),
            difficulties = setOf("master"),
            minLevel = 14.0,
            maxLevel = 14.1,
            clears = setOf("HARD"),
        )

        fun query(settings: ScoreQueryFilterSettings) =
            filterAndSortScoreQueryEntries(entries, "alias", settings, ScoreQuerySortMode.Score, false)

        assertEquals(listOf(matching), query(filters))
        assertEquals(setOf(matching, lower), query(filters.copy(difficulties = emptySet())).toSet())
        assertEquals(listOf(worldsEnd), query(filters.copy(types = setOf("we"), difficulties = setOf("world's end"))))
    }

    @Test
    fun distributionUsesFilteredChartsAndCountsUnknownStatuses() {
        val entry = queryEntry()
        val sameSong = entry.copy(sheetKey = "song:std:expert", clear = null)
        val excluded = entry.copy(sheetKey = "other", songId = "other", title = "Other", aliases = emptyList())
        val visible = filterAndSortScoreQueryEntries(
            listOf(entry, sameSong, excluded), "alias", ScoreQueryFilterSettings(), ScoreQuerySortMode.Score, false,
        )

        val clear = calculateScoreQuerySummary(visible, ScoreQueryDimension.Clear)
        assertEquals(2, clear.chartCount)
        assertEquals(1, clear.buckets.single { it.label == "HARD" }.count)
        assertEquals(1, clear.buckets.single { it.other }.count)
        assertEquals(2, calculateScoreQuerySummary(visible, ScoreQueryDimension.Combo).buckets.single { it.label == "AJ" }.count)
        assertEquals(0, calculateScoreQuerySummary(emptyList(), ScoreQueryDimension.Rank).buckets.sumOf { it.count })
    }

    @Test
    fun distributionSegmentsReserveSpaceForSmallBuckets() {
        val summary = ScoreQuerySummary(1_000, listOf(
            ScoreQueryBucket("SSS+", 999, false),
            ScoreQueryBucket("SSS", 1, false),
            ScoreQueryBucket("SS+", 0, false),
        ))
        assertEquals(listOf(92.0, 8.0, 0.0), summary.segmentWidths(100.0, 8.0))
        assertEquals(listOf(3.0, 3.0, 0.0), summary.segmentWidths(6.0, 8.0))
        assertEquals(listOf(0.0, 0.0, 0.0), summary.segmentWidths(0.0, 8.0))
    }

    @Test
    fun summaryPreferencesRoundTripAndOlderBackupsUseDefaults() {
        val saved = ScoreQueryPreferences(
            filters = ScoreQueryFilterSettings(difficulties = setOf("master"), minLevel = 13.5),
            dimension = ScoreQueryDimension.Chain,
        )
        assertEquals(saved, ScoreQuerySettingsBackup.from(ScoreQuerySettingsBackup.settingsOf(saved)))
        assertEquals(ScoreQueryPreferences(), ScoreQuerySettingsBackup.from(emptyList()))
        assertEquals(ScoreQueryFilterSettings(), ScoreQuerySettingsBackup.decodeFilters("{\"minLevel\":17}"))
    }

    private fun queryEntry() = ScoreQueryEntry(
        sheetKey = "song:std:master",
        songId = "song",
        title = "Song",
        artist = "Artist",
        aliases = listOf("Alias"),
        imageName = "jacket.png",
        difficulty = "master",
        type = "standard",
        level = 14.0,
        score = 1_009_000,
        rank = "SSS+",
        rating = 16.15,
        clear = "hard",
        fullCombo = "aj",
        fullChain = null,
        category = "ORIGINAL",
        version = "X",
    )
}
