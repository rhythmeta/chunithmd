package org.rhythmeta.chunithmd.shared

import kotlinx.coroutines.flow.Flow

enum class ClearType(
    val wireValue: String,
    val displayName: String,
) {
    Catastrophy("catastrophy", "CATASTROPHY"),
    Absolute("absolute", "ABSOLUTE"),
    Brave("brave", "BRAVE"),
    Hard("hard", "HARD"),
    Clear("clear", "CLEAR"),
    Failed("failed", "FAILED"),
    ;

    companion object {
        fun fromWire(value: String?): ClearType? = entries.firstOrNull { it.wireValue.equals(value?.trim(), true) }
        fun displayName(value: String?): String? = fromWire(value)?.displayName
            ?: value?.trim()?.takeIf(String::isNotEmpty)?.uppercase()
    }
}

enum class FullComboType(
    val wireValue: String,
    val displayName: String,
) {
    AllJusticeCritical("alljusticecritical", "AJC"),
    AllJustice("alljustice", "AJ"),
    FullCombo("fullcombo", "FC"),
    ;

    companion object {
        fun fromWire(value: String?): FullComboType? = entries.firstOrNull { it.wireValue.equals(value, true) }
        fun displayName(value: String?): String? = displayFullCombo(value)
            ?: value?.trim()?.takeIf(String::isNotEmpty)?.uppercase()
    }
}

enum class FullChainType(
    val wireValue: String,
    val displayName: String,
) {
    FullChain3("fullchain3", "彩 FC"),
    FullChain("fullchain", "铂 FC"),
    FullChain2("fullchain2", "金 FC"),
    ;

    companion object {
        fun fromWire(value: String?): FullChainType? = entries.firstOrNull { it.wireValue.equals(value, true) }
        fun fromStatus(value: String?): FullChainType? = when (normalizeStatus(value)) {
            "fullchain3", "彩fullchain", "彩fc", "虹fullchain", "虹fc" -> FullChain3
            "fs", "fs+", "fullchain", "铂fullchain", "铂fc" -> FullChain
            "fdx", "fdx+", "fullchain2", "fullchainplus2", "金fullchain", "金fc" -> FullChain2
            else -> null
        }
        fun displayName(value: String?): String? = fromStatus(value)?.displayName
            ?: value?.trim()?.takeIf(String::isNotEmpty)?.uppercase()
    }
}

data class ScoreRecord(
    val id: String,
    val profileId: String,
    val songId: String,
    val sheetKey: String,
    val score: Int,
    val rank: String,
    val playedAt: Long,
    val clear: String? = null,
    val fullCombo: String? = null,
    val fullChain: String? = null,
)

interface ScoreStore {
    fun observeSongRecords(songId: String): Flow<List<ScoreRecord>>
    fun observeCurrentProfileRecords(): Flow<List<ScoreRecord>>
    suspend fun save(
        songId: String,
        sheetKey: String,
        score: Int,
        clear: ClearType? = null,
        fullCombo: FullComboType? = null,
        fullChain: FullChainType? = null,
    ): ScoreRecord
    suspend fun delete(id: String)
}

enum class ScoreHistorySort { Time, Score }

fun Iterable<ScoreRecord>.bestScore(): ScoreRecord? = maxWithOrNull(compareBy<ScoreRecord> { it.score }.thenBy { it.playedAt })

/** Personal bests for one profile and chart, which may come from different plays. */
data class BestScoreSummary(
    val score: Int,
    val clear: String?,
    val fullCombo: String?,
    val fullChain: String?,
) {
    val rank: String get() = ChunithmScoreRules.rank(score)
}

fun Iterable<ScoreRecord>.bestScoreSummary(): BestScoreSummary? {
    val records = toList()
    val highestScore = records.bestScore() ?: return null
    // Enum order is strongest first: CATASTROPHY -> FAILED, AJC -> FC, rainbow -> gold.
    val clear = ClearType.entries.firstOrNull { status ->
        records.any { it.clear?.trim().equals(status.wireValue, ignoreCase = true) }
    }
    val combo = FullComboType.entries.firstOrNull { status ->
        records.any { displayFullCombo(it.fullCombo) == status.displayName }
    }
    val chain = records.bestFullChain()
    return BestScoreSummary(
        score = highestScore.score,
        clear = clear?.wireValue ?: highestScore.clear?.takeIf(String::isNotBlank),
        fullCombo = combo?.wireValue ?: highestScore.fullCombo,
        fullChain = chain?.wireValue ?: highestScore.fullChain,
    )
}

internal fun Iterable<ScoreRecord>.bestFullChain(): FullChainType? = asSequence()
    .mapNotNull { FullChainType.fromStatus(it.fullChain) }
    .minByOrNull { it.ordinal }

fun Iterable<ScoreRecord>.sortForHistory(sort: ScoreHistorySort): List<ScoreRecord> = when (sort) {
    ScoreHistorySort.Time -> sortedByDescending(ScoreRecord::playedAt)
    ScoreHistorySort.Score -> sortedWith(compareByDescending<ScoreRecord> { it.score }.thenByDescending { it.playedAt })
}

fun List<ScoreRecord>.page(page: Int, pageSize: Int): List<ScoreRecord> {
    if (pageSize <= 0) return emptyList()
    val safePage = page.coerceAtLeast(1)
    return drop((safePage - 1) * pageSize).take(pageSize)
}

fun List<ScoreRecord>.bestRecordsBySheet(): Map<String, ScoreRecord> =
    groupBy(ScoreRecord::sheetKey).mapValues { (_, records) -> records.maxBy(ScoreRecord::score) }

fun CatalogSong.sheetKey(sheet: CatalogSheet): String = "$songId:${sheet.type}:${sheet.difficulty}"

fun CatalogSong.progressSheets(region: String = "jp"): List<CatalogSheet> {
    // Prefer the local chart for duplicate slots, but always show the difficulty.
    val available = sheets.sortedByDescending { isSheetPlayableIn(it, region) }
    val preferred = available.filter { it.type.equals("std", true) || it.type.equals("standard", true) }
    val worldsEnd = available.filter { it.type.equals("we", true) }
    return (preferred + worldsEnd).ifEmpty { sheets }
        .distinctBy { if (it.type.equals("we", true)) "we" else it.difficulty.lowercase() }
        .sortedByDescending { chartDifficultyOrder(if (it.type.equals("we", true)) "world's end" else it.difficulty) }
}

private val chartDifficulties = listOf(
    "basic", "advanced", "expert", "master", "ultima", "world's end",
)

internal fun chartDifficultyOrder(value: String): Int = chartDifficulties.indexOfFirst { it.equals(value, true) }

/** Score where the hollow progress ring starts filling; 975,000 is the S rank boundary. */
private const val RING_START_SCORE = 975_000

/** Score where the hollow progress ring is complete and the inner progress dot starts filling. */
private const val RING_END_SCORE = 1_000_000

/** Both stages of the catalog progress dot, each in `0f..1f`. */
data class ChartProgress(val ring: Float, val dot: Float)

/** Fraction of the hollow progress ring filled by [score], from 975,000 to 1,000,000. */
fun scoreRingProgress(score: Int?): Float = score
    ?.minus(RING_START_SCORE)
    ?.coerceIn(0, RING_END_SCORE - RING_START_SCORE)
    ?.div((RING_END_SCORE - RING_START_SCORE).toFloat())
    ?: 0f

/** Inner progress dot fraction filled by [score], from 1,000,000 to 1,010,000. */
fun scoreProgress(score: Int?): Float = score
    ?.minus(RING_END_SCORE)
    ?.coerceIn(0, 10_000)
    ?.div(10_000f)
    ?: 0f

/** Both progress dot stages for a chart's best score. */
fun chartProgress(score: Int?): ChartProgress = ChartProgress(
    ring = scoreRingProgress(score),
    dot = scoreProgress(score),
)
