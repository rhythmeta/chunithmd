package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.localization.AppLanguage
import org.rhythmeta.chunithmd.shared.localization.AppStrings
import org.rhythmeta.chunithmd.shared.localization.tr

/** One distribution bucket of the constant-table poster (label and count only; colours are UI). */
data class ConstantTablePosterBucket(
    val label: String,
    val count: Int,
)

/**
 * One item of the poster's filter summary.
 *
 * [label] is already localised (`分类` / `版本` / `收藏`); an empty [value] means a label-only
 * item such as the favourites toggle. Exporters add the locale-appropriate colon themselves so
 * the label and value can keep different weights.
 */
data class ConstantTablePosterFilter(
    val label: String,
    val value: String,
)

/** Everything the constant-table poster's header needs, computed once in shared code. */
data class ConstantTablePosterStats(
    val chartCount: Int,
    val songCount: Int,
    val playedCount: Int,
    /** SSS+ → D, including zero buckets so callers can keep the rank ramp stable. */
    val rankBuckets: List<ConstantTablePosterBucket>,
    val comboBuckets: List<ConstantTablePosterBucket>,
    val chainBuckets: List<ConstantTablePosterBucket>,
    /** BASIC → ULTIMA. */
    val difficultyBuckets: List<ConstantTablePosterBucket>,
)

/**
 * The poster shows scored sections in descending-score order and leaves unplayed charts last.
 * Kotlin's sort is stable, so equal scores keep the calculator's deterministic title order.
 */
fun constantTablePosterSections(
    sections: List<ConstantTableSection>,
    includeScores: Boolean,
): List<ConstantTableSection> {
    if (!includeScores) return sections
    return sections.map { section ->
        section.copy(
            entries = section.entries.sortedWith(
                compareByDescending<ConstantTableEntry> { it.score ?: -1 },
            ),
        )
    }
}

fun constantTablePosterRankBuckets(entries: List<ConstantTableEntry>): List<ConstantTablePosterBucket> {
    val ranks = ChunithmScoreRules.rankThresholds.reversed()
    return ranks.map { threshold ->
        ConstantTablePosterBucket(
            label = threshold.rank,
            count = entries.count { entry -> entry.rank == threshold.rank },
        )
    }
}

fun constantTablePosterComboBuckets(entries: List<ConstantTableEntry>): List<ConstantTablePosterBucket> =
    POSTER_COMBO_LABELS.map { label ->
        ConstantTablePosterBucket(label, entries.count { it.fullCombo == label })
    }

fun constantTablePosterChainBuckets(entries: List<ConstantTableEntry>): List<ConstantTablePosterBucket> =
    POSTER_CHAIN_LABELS.map { label ->
        ConstantTablePosterBucket(label, entries.count { it.fullChain == label })
    }

fun constantTablePosterDifficultyBuckets(entries: List<ConstantTableEntry>): List<ConstantTablePosterBucket> =
    POSTER_DIFFICULTY_LABELS.map { (difficulty, label) ->
        ConstantTablePosterBucket(label, entries.count { it.difficulty.equals(difficulty, ignoreCase = true) })
    }

fun constantTablePosterStats(entries: List<ConstantTableEntry>): ConstantTablePosterStats = ConstantTablePosterStats(
    chartCount = entries.size,
    songCount = entries.map(ConstantTableEntry::songId).distinct().size,
    playedCount = entries.count { it.score != null },
    rankBuckets = constantTablePosterRankBuckets(entries),
    comboBuckets = constantTablePosterComboBuckets(entries),
    chainBuckets = constantTablePosterChainBuckets(entries),
    difficultyBuckets = constantTablePosterDifficultyBuckets(entries),
)

/**
 * The active filter summary in poster order: favourites, categories, versions.
 *
 * The constant table's filter sheet only exposes those three groups, so difficulty/level filters
 * used by other screens never appear here.
 */
fun constantTablePosterFilters(filters: CatalogFilters): List<ConstantTablePosterFilter> = buildList {
    if (filters.favoritesOnly) {
        add(ConstantTablePosterFilter(label = tr("收藏"), value = ""))
    }
    if (filters.playableOnly) {
        add(ConstantTablePosterFilter(label = tr("仅显示可玩歌曲"), value = ""))
    }
    if (filters.hideDeleted) {
        add(ConstantTablePosterFilter(label = tr("隐藏删除曲"), value = ""))
    }
    if (filters.categories.isNotEmpty()) {
        add(
            ConstantTablePosterFilter(
                label = tr("分类"),
                value = filters.categories.sorted().joinToString(POSTER_FILTER_JOINER),
            ),
        )
    }
    if (filters.versions.isNotEmpty()) {
        add(
            ConstantTablePosterFilter(
                label = tr("版本"),
                value = filters.versions.sorted().joinToString(POSTER_FILTER_JOINER),
            ),
        )
    }
}

/** Full-width colon in CJK locales, ASCII colon + space in English. */
fun constantTablePosterFilterSeparator(): String =
    if (AppStrings.language == AppLanguage.English) ": " else "："

private const val POSTER_FILTER_JOINER = " / "

private val POSTER_COMBO_LABELS = listOf("AJC", "AJ", "FC")

private val POSTER_CHAIN_LABELS = FullChainType.entries.asReversed().map(FullChainType::displayName)

private val POSTER_DIFFICULTY_LABELS = listOf(
    "basic" to "BASIC",
    "advanced" to "ADVANCED",
    "expert" to "EXPERT",
    "master" to "MASTER",
    "ultima" to "ULTIMA",
)

/** WE star distribution: ★1 … ★5, including zero buckets so the colour ramp stays stable. */
fun constantTablePosterStarBuckets(entries: List<ConstantTableEntry>): List<ConstantTablePosterBucket> =
    (1..5).map { star -> ConstantTablePosterBucket("★$star", entries.count { it.star == star }) }
