package org.rhythmeta.chunithmd.shared

import kotlinx.serialization.Serializable

enum class ScoreQueryDisplayMode { Grid, List }

enum class ScoreQuerySortMode { Rating, Score, Level }

@Serializable
data class ScoreQueryFilterSettings(
    val difficulties: Set<String> = emptySet(),
    val ranks: Set<String> = emptySet(),
    val fullCombos: Set<String> = emptySet(),
    val fullChains: Set<String> = emptySet(),
    val clears: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val versions: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
    val minLevel: Double = 1.0,
    val maxLevel: Double = 16.0,
) {
    val hasLevelRange: Boolean get() = minLevel > 1.0 || maxLevel < 16.0

    val isEmpty: Boolean
        get() = difficulties.isEmpty() && ranks.isEmpty() && fullCombos.isEmpty() &&
            fullChains.isEmpty() && clears.isEmpty() && categories.isEmpty() && versions.isEmpty() && types.isEmpty()
}

data class ScoreQueryEntry(
    val sheetKey: String,
    val songId: String,
    val title: String,
    val artist: String,
    val aliases: List<String>,
    val imageName: String,
    val difficulty: String,
    val type: String,
    val level: Double,
    val score: Int,
    val rank: String,
    val rating: Double,
    val clear: String?,
    val fullCombo: String?,
    val fullChain: String?,
    val category: String = "",
    val version: String? = null,
) {
    val hasRating: Boolean get() = normalizeScoreQueryChartType(type) != "we"
}

data class ScoreQueryStats(
    val chartCount: Int = 0,
    val songCount: Int = 0,
    val sssPlusCount: Int = 0,
    val sssCount: Int = 0,
    val fcCount: Int = 0,
    val ajCount: Int = 0,
    val ajcCount: Int = 0,
    val platinumFullChainCount: Int = 0,
    val goldFullChainCount: Int = 0,
    val rainbowFullChainCount: Int = 0,
) {
    val fullChainCount: Int get() = rainbowFullChainCount + platinumFullChainCount + goldFullChainCount
}

data class ScoreQueryResponse(
    val entries: List<ScoreQueryEntry> = emptyList(),
    val stats: ScoreQueryStats = ScoreQueryStats(),
)

/** Builds one query row per played chart using the best score recorded for it. */
fun buildScoreQueryResponse(
    bundle: CatalogBundle,
    records: Iterable<ScoreRecord>,
    activeServer: ProfileServer,
): ScoreQueryResponse {
    val bestRecords = records.groupBy(ScoreRecord::sheetKey).mapValues { (_, values) ->
        values.maxWithOrNull(compareBy<ScoreRecord> { it.score }.thenBy { it.playedAt })!!
    }
    val region = activeServer.wireValue
    val entries = bundle.catalog.songs.flatMap { song ->
        song.sheets.mapNotNull { sheet ->
            if (sheet.type.contains("utage", true) || !song.isSheetPlayableIn(sheet, region)) return@mapNotNull null
            val record = bestRecords[song.sheetKey(sheet)] ?: return@mapNotNull null
            val constant = if (activeServer == ProfileServer.Cn) {
                song.regionOverrides["cn"]?.charts?.get("${sheet.type}:${sheet.difficulty}")?.levelValue
                    ?: sheet.internalLevelValue ?: sheet.levelValue
            } else {
                sheet.internalLevelValue ?: sheet.levelValue
            } ?: return@mapNotNull null
            val rating = if (normalizeScoreQueryChartType(sheet.type) == "we") 0.0
                else calculateSingleRating(constant, record.score)
            ScoreQueryEntry(
                sheetKey = song.sheetKey(sheet),
                songId = song.songId,
                title = CatalogSongFormatter.displayTitle(song),
                artist = song.artist,
                aliases = bundle.aliases[song.songId].orEmpty(),
                imageName = song.imageName,
                difficulty = sheet.difficulty,
                type = sheet.type,
                level = constant,
                score = record.score,
                rank = ChunithmScoreRules.rank(record.score),
                rating = rating,
                clear = record.clear,
                fullCombo = canonicalFullCombo(record.fullCombo),
                fullChain = canonicalFullChain(record.fullChain),
                category = song.category,
                version = song.version,
            )
        }
    }.sortedWith(compareByDescending<ScoreQueryEntry> { it.rating }.thenBy { it.title }.thenBy { it.sheetKey })
    return ScoreQueryResponse(entries, calculateScoreQueryStats(entries))
}

fun filterAndSortScoreQueryEntries(
    entries: List<ScoreQueryEntry>,
    searchText: String,
    settings: ScoreQueryFilterSettings,
    sortMode: ScoreQuerySortMode,
    ascending: Boolean,
): List<ScoreQueryEntry> {
    val query = normalizeScoreQuerySearch(searchText)
    val filtered = entries.filter { entry ->
        val type = normalizeScoreQueryChartType(entry.type)
        val difficulty = if (type == "we") "world's end" else entry.difficulty.lowercase()
        (query.isEmpty() || sequenceOf(entry.title, entry.artist, entry.songId)
            .plus(entry.aliases.asSequence())
            .any { normalizeScoreQuerySearch(it).contains(query) }) &&
            (settings.difficulties.isEmpty() || (difficulty in settings.difficulties &&
                (!settings.hasLevelRange || type == "we" ||
                    entry.level in settings.minLevel..settings.maxLevel))) &&
            (settings.categories.isEmpty() || entry.category in settings.categories) &&
            (settings.versions.isEmpty() || entry.version in settings.versions) &&
            (settings.types.isEmpty() || type in settings.types) &&
            (settings.ranks.isEmpty() || entry.rank in settings.ranks) &&
            (settings.fullCombos.isEmpty() || displayFullCombo(entry.fullCombo) in settings.fullCombos) &&
            (settings.fullChains.isEmpty() || displayFullChain(entry.fullChain) in settings.fullChains) &&
            (settings.clears.isEmpty() || ClearType.displayName(entry.clear) in settings.clears)
    }
    val primary = when (sortMode) {
        ScoreQuerySortMode.Rating -> compareBy<ScoreQueryEntry> { it.rating }
        ScoreQuerySortMode.Score -> compareBy { it.score }
        ScoreQuerySortMode.Level -> compareBy { it.level }
    }
    val directed = if (ascending) primary else primary.reversed()
    return filtered.sortedWith(directed.thenBy { it.title }.thenBy { it.sheetKey })
}

fun normalizeScoreQueryChartType(type: String): String = when (val normalized = type.trim().lowercase()) {
    "standard" -> "std"
    else -> normalized
}

fun displayFullCombo(value: String?): String? = when (normalizeStatus(value)) {
    "fc", "fc+", "fullcombo", "fullcombo+" -> FullComboType.FullCombo.displayName
    "aj", "ap", "alljustice" -> FullComboType.AllJustice.displayName
    "ajc", "ap+", "alljusticecritical" -> FullComboType.AllJusticeCritical.displayName
    else -> null
}

fun displayFullChain(value: String?): String? = FullChainType.fromStatus(value)?.displayName

private fun canonicalFullCombo(value: String?): String? = when (displayFullCombo(value)) {
    "FC" -> "fc"
    "AJ" -> "aj"
    "AJC" -> "ajc"
    else -> null
}

private fun canonicalFullChain(value: String?): String? = when (FullChainType.fromStatus(value)) {
    FullChainType.FullChain3 -> FullChainType.FullChain3.wireValue
    FullChainType.FullChain -> "fs"
    FullChainType.FullChain2 -> "fdx"
    null -> null
}

private fun calculateScoreQueryStats(entries: List<ScoreQueryEntry>): ScoreQueryStats = ScoreQueryStats(
    chartCount = entries.size,
    songCount = entries.map(ScoreQueryEntry::songId).distinct().size,
    sssPlusCount = entries.count { it.rank == "SSS+" },
    sssCount = entries.count { it.rank == "SSS" },
    fcCount = entries.count { displayFullCombo(it.fullCombo) == "FC" },
    ajCount = entries.count { displayFullCombo(it.fullCombo) == "AJ" },
    ajcCount = entries.count { displayFullCombo(it.fullCombo) == "AJC" },
    platinumFullChainCount = entries.count { FullChainType.fromStatus(it.fullChain) == FullChainType.FullChain },
    goldFullChainCount = entries.count { FullChainType.fromStatus(it.fullChain) == FullChainType.FullChain2 },
    rainbowFullChainCount = entries.count { FullChainType.fromStatus(it.fullChain) == FullChainType.FullChain3 },
)

internal fun normalizeStatus(value: String?): String = value.orEmpty()
    .trim()
    .lowercase()
    .replace(" ", "")
    .replace("_", "")
    .replace("-", "")

private fun normalizeScoreQuerySearch(value: String): String =
    SearchTextNormalizer.normalize(value).trim().replace(Regex("\\s+"), " ")
