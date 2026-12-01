package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.localization.AppLanguage
import org.rhythmeta.chunithmd.shared.localization.AppStrings
import org.rhythmeta.chunithmd.shared.localization.tr
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConstantTablePosterTest {
    @Test
    fun posterStatsCountRanksComboChainAndDifficulties() {
        val entries = listOf(
            entry("a", 15.0, score = 1_010_000, rank = "SSS+", combo = "AJC", chain = "金 FC", difficulty = "master"),
            entry("b", 15.0, score = 1_000_000, rank = "SS", combo = "FC", chain = "铂 FC", difficulty = "ultima"),
            entry("c", 15.0),
        )

        val stats = constantTablePosterStats(entries)
        assertEquals(3, stats.chartCount)
        assertEquals(3, stats.songCount)
        assertEquals(2, stats.playedCount)
        assertEquals(1, stats.rankBuckets.first { it.label == "SSS+" }.count)
        assertEquals(1, stats.rankBuckets.first { it.label == "SS" }.count)
        assertEquals(0, stats.rankBuckets.first { it.label == "SS+" }.count)
        assertEquals(1, stats.comboBuckets.first { it.label == "AJC" }.count)
        assertEquals(0, stats.comboBuckets.first { it.label == "AJ" }.count)
        assertEquals(1, stats.comboBuckets.first { it.label == "FC" }.count)
        assertEquals(1, stats.chainBuckets.first { it.label == "金 FC" }.count)
        assertEquals(1, stats.chainBuckets.first { it.label == "铂 FC" }.count)
        assertEquals(2, stats.difficultyBuckets.first { it.label == "MASTER" }.count)
        assertEquals(1, stats.difficultyBuckets.first { it.label == "ULTIMA" }.count)
    }

    @Test
    fun posterSectionsSortByScoreAndKeepUnplayedLast() {
        val low = entry("low", 15.0, score = 1_000_000, rank = "SS")
        val high = entry("high", 15.0, score = 1_010_000, rank = "SSS+")
        val none = entry("none", 15.0)
        val section = ConstantTableSection("15.0", listOf(low, none, high))

        val scored = constantTablePosterSections(listOf(section), includeScores = true).single()
        assertEquals(listOf("high", "low", "none"), scored.entries.map { it.sheetKey })

        val constants = constantTablePosterSections(listOf(section), includeScores = false).single()
        assertEquals(listOf("low", "none", "high"), constants.entries.map { it.sheetKey })
    }

    @Test
    fun posterFiltersExposeLabelsAndValues() {
        val previous = AppStrings.language
        try {
            AppStrings.language = AppLanguage.SimplifiedChinese
            val parts = constantTablePosterFilters(
                CatalogFilters(
                    categories = setOf("ORIGINAL"),
                    versions = setOf("Mate"),
                    favoritesOnly = true,
                ),
            )
            assertEquals(listOf(tr("收藏"), tr("分类"), tr("版本")), parts.map { it.label })
            assertEquals(listOf("", "ORIGINAL", "Mate"), parts.map { it.value })
            assertEquals("：", constantTablePosterFilterSeparator())

            AppStrings.language = AppLanguage.English
            assertEquals(": ", constantTablePosterFilterSeparator())
        } finally {
            AppStrings.language = previous
        }
    }

    @Test
    fun emptyFiltersProduceNoSummary() {
        val parts = constantTablePosterFilters(CatalogFilters())
        assertTrue(parts.isEmpty())
    }

    private fun entry(
        key: String,
        constant: Double,
        score: Int? = null,
        rank: String? = null,
        combo: String = "",
        chain: String = "",
        difficulty: String = "master",
    ) = ConstantTableEntry(
        sheetKey = key,
        songId = key,
        title = key,
        imageName = "$key.png",
        difficulty = difficulty,
        type = "std",
        constant = constant,
        score = score,
        rank = rank,
        fullCombo = combo.takeIf { it.isNotEmpty() },
        fullChain = chain.takeIf { it.isNotEmpty() },
    )
}
