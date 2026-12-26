package org.rhythmeta.chunithmd.shared

data class BestTableEntry(
    val chartId: String,
    val songId: String,
    val title: String,
    val category: String,
    val imageName: String,
    val type: String,
    val difficulty: String,
    val constant: Double,
    val score: Int,
    val rank: String,
    val rating: Double,
    val isNew: Boolean,
    val clear: String?,
    val fullCombo: String?,
    val fullChain: String?,
)

data class BestTableShareEntry(
    val title: String,
    val difficulty: String,
    val type: String,
    val score: Int,
    val rank: String,
    val rating: Double,
    val level: String,
    val constant: Double,
    val jacketPath: String?,
    val clear: String?,
    val fullCombo: String?,
    val fullChain: String?,
)

fun CatalogBundle.profileVersion(version: String?): String? =
    version?.takeIf { name -> catalog.versions.any { it.version == name } }

fun standardPlayerRating(entries: List<BestTableEntry>): PlayerRatingSummary =
    calculatePlayerRating(entries.map { RatingChartEntry(it.chartId, it.songId, it.rating, it.isNew) })

fun buildBestTableEntries(
    bundle: CatalogBundle,
    records: Iterable<ScoreRecord>,
    activeServer: ProfileServer,
    selectedVersion: String? = null,
    theoretical: Boolean = false,
): List<BestTableEntry> {
    val bestScores = records.groupBy(ScoreRecord::sheetKey)
        .mapValues { (_, values) -> values.bestScoreSummary() }
    val latestVersion = selectedVersion ?: bundle.latestPlayableVersion(activeServer)
    val selectedVersionIndex = selectedVersion?.let { selected ->
        bundle.catalog.versions.indexOfFirst { it.version.equals(selected, true) }.takeIf { it >= 0 }
    }

    return bundle.catalog.songs.flatMap { song ->
        song.sheets.filter { sheet ->
            // WORLD'S END charts are separate challenge charts and never participate in B50.
            val isWorldsEnd = sheet.type.equals("we", ignoreCase = true) ||
                sheet.difficulty.equals("we", ignoreCase = true) ||
                sheet.difficulty.equals("world's end", ignoreCase = true)
            val songVersionIndex = song.version?.let { songVersion ->
                bundle.catalog.versions.indexOfFirst { it.version.equals(songVersion, true) }
            }
            val releasedBySelectedVersion = selectedVersionIndex == null || songVersionIndex == null || songVersionIndex <= selectedVersionIndex
            !isWorldsEnd && releasedBySelectedVersion && (selectedVersionIndex != null || song.isSheetPlayableIn(sheet, activeServer.wireValue))
        }.mapNotNull { sheet ->
            val key = song.sheetKey(sheet)
            val record = bestScores[key]
            if (record == null && !theoretical) return@mapNotNull null
            val constant = if (activeServer == ProfileServer.Cn) {
                song.regionOverrides["cn"]?.charts?.get("${sheet.type}:${sheet.difficulty}")?.levelValue
                    ?: sheet.internalLevelValue
                    ?: sheet.levelValue
            } else {
                sheet.internalLevelValue ?: sheet.levelValue
            } ?: return@mapNotNull null
            val score = if (theoretical) TheoreticalBestScore else record?.score ?: return@mapNotNull null
            val rating = calculateSingleRating(constant, score)
            if (rating <= 0.0) return@mapNotNull null
            BestTableEntry(
                chartId = key,
                songId = song.songId,
                title = CatalogSongFormatter.displayTitle(song),
                category = song.category,
                imageName = song.imageName,
                type = sheet.type,
                difficulty = sheet.difficulty,
                constant = constant,
                score = score,
                rank = if (theoretical) "SSS+" else record?.rank.orEmpty(),
                rating = rating,
                isNew = latestVersion != null && song.version.equals(latestVersion, true),
                clear = if (theoretical) ClearType.Catastrophy.wireValue else record?.clear,
                fullCombo = if (theoretical) FullComboType.AllJusticeCritical.wireValue else record?.fullCombo,
                fullChain = if (theoretical) FullChainType.FullChain2.wireValue else record?.fullChain,
            )
        }
    }.sortedByDescending(BestTableEntry::rating)
}

/** Applies the Best-table filters before B/N slots are selected. */
fun filterBestTableEntries(
    entries: Iterable<BestTableEntry>,
    difficultyFilter: List<String> = emptyList(),
    categoryFilter: List<String> = emptyList(),
    rankFilter: List<String> = emptyList(),
    clearFilter: List<String> = emptyList(),
    comboFilter: List<String> = emptyList(),
    chainFilter: List<String> = emptyList(),
): List<BestTableEntry> = entries.filter { entry ->
    (difficultyFilter.isEmpty() || entry.difficulty.lowercase() in difficultyFilter) &&
        (categoryFilter.isEmpty() || entry.category in categoryFilter) &&
        (rankFilter.isEmpty() || entry.rank.uppercase() in rankFilter) &&
        (clearFilter.isEmpty() || entry.clear in clearFilter) &&
        (comboFilter.isEmpty() || entry.fullCombo in comboFilter) &&
        (chainFilter.isEmpty() || entry.fullChain in chainFilter)
}

/** Full score a theoretical rating assumes for every chart. */
const val TheoreticalBestScore = 1_010_000

data class RatingTableRow(
    val rank: String,
    val score: Int,
    val rating: Double,
    val delta: Double,
)

fun buildRatingTable(constant: Double): List<RatingTableRow> {
    if (!constant.isFinite() || constant <= 0.0) return emptyList()
    val values = ChunithmScoreRules.rankThresholds.asReversed().map { threshold ->
        threshold to calculateSingleRating(constant, threshold.score)
    }
    return values.mapIndexed { index, (threshold, rating) ->
        RatingTableRow(
            rank = threshold.rank,
            score = threshold.score,
            rating = rating,
            delta = (rating - (values.getOrNull(index + 1)?.second ?: 0.0)).coerceAtLeast(0.0),
        )
    }
}

fun ratingTableCurrentRow(rows: List<RatingTableRow>, score: Int): RatingTableRow? =
    rows.firstOrNull { score >= it.score }

fun ratingTableRowsNear(rows: List<RatingTableRow>, score: Int): List<RatingTableRow> {
    val current = ratingTableCurrentRow(rows, score)?.let(rows::indexOf) ?: return rows
    return rows.subList((current - 2).coerceAtLeast(0), (current + 3).coerceAtMost(rows.size))
}

data class NoteCountBreakdown(
    val label: String,
    val count: Int,
    val weight: Double,
    val fraction: Double,
)

fun CatalogNoteCounts.breakdown(): List<NoteCountBreakdown> {
    val values = listOfNotNull(
        tap?.let { "TAP" to (it to 1.0) },
        hold?.let { "HOLD" to (it to 2.0) },
        slide?.let { "SLIDE" to (it to 3.0) },
        air?.let { "AIR" to (it to 1.0) },
        flick?.let { "FLICK" to (it to 1.0) },
    ).filter { it.second.first > 0 }
    val totalWeight = values.sumOf { it.second.first * it.second.second }
    return values.map { (label, value) ->
        val (count, weight) = value
        NoteCountBreakdown(label, count, weight, if (totalWeight > 0.0) count * weight / totalWeight else 0.0)
    }
}

data class BestTablePreferences(
    val bestCount: Int = DEFAULT_BEST_COUNT,
    val newCount: Int = DEFAULT_NEW_COUNT,
    val selectedVersion: String? = null,
) {
    fun normalized(): BestTablePreferences = copy(
        bestCount = bestCount.coerceIn(MIN_COUNT, MAX_COUNT),
        newCount = newCount.coerceIn(MIN_COUNT, MAX_COUNT),
        selectedVersion = selectedVersion?.trim()?.takeIf(String::isNotEmpty),
    )

    companion object {
        const val DEFAULT_BEST_COUNT = 30
        const val DEFAULT_NEW_COUNT = 20
        const val MIN_COUNT = 1
        const val MAX_COUNT = 99
    }
}

interface BestTablePreferencesStore {
    val preferences: kotlinx.coroutines.flow.Flow<BestTablePreferences>
    suspend fun setCapacity(bestCount: Int, newCount: Int)
}
