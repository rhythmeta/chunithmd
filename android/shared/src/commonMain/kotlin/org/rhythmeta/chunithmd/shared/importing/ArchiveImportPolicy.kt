package org.rhythmeta.chunithmd.shared.importing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import org.rhythmeta.chunithmd.shared.*
import org.rhythmeta.chunithmd.shared.chart.ChartPreviewRepository
import org.rhythmeta.chunithmd.shared.chart.PreviewIndex
import kotlin.time.Instant

class ArchivePayload internal constructor(internal val fetched: Int, internal val scores: List<ImportedScore>)
class InvalidArchive : Exception()

object ArchiveImportPolicy {
    // Ignore account data, inventory and other unrelated sections without building a JSON tree for them.
    @Serializable
    private data class Export(
        val gameId: String? = null,
        val userPlaylogList: JsonArray? = null,
        val userMusicDetailList: JsonArray? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun decode(text: String): ArchivePayload = withContext(Dispatchers.Default) {
        val export = try {
            json.decodeFromString<Export>(text.removePrefix("\uFEFF"))
        } catch (_: IllegalArgumentException) {
            throw InvalidArchive()
        }
        val plays = export.userPlaylogList.orEmpty()
        val best = export.userMusicDetailList.orEmpty()
        if (export.gameId != null && export.gameId != "SDHD" || plays.isEmpty() && best.isEmpty()) throw InvalidArchive()

        val index = ChartPreviewRepository.songIndex()
        // Apply dated plays first so an already represented best never creates an extra play.
        val scores = buildList {
            plays.mapNotNullTo(this) { (it as? JsonObject)?.score(index, snapshot = false) }
            best.mapNotNullTo(this) { (it as? JsonObject)?.score(index, snapshot = true) }
        }
        ArchivePayload(plays.size + best.size, scores)
    }

    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.score(index: PreviewIndex, snapshot: Boolean): ImportedScore? {
        val track = index.byId[int("musicId") ?: return null] ?: return null
        val difficulty = int("level")?.takeIf { it in 0..5 } ?: return null
        val score = int(if (snapshot) "scoreMax" else "score")?.takeIf(ChunithmScoreRules::isValid) ?: return null
        val title = if (difficulty == 5 && !track.kanji.isNullOrBlank()) "[${track.kanji}]${track.title}" else track.title
        val playedAt = if (snapshot) null else {
            val date = string("userPlayDate") ?: return null
            // Chusan exports cabinet time in JST without an offset. Respect explicit offsets when present.
            val instant = Instant.parseOrNull(date) ?: Instant.parseOrNull(date + "+09:00") ?: return null
            instant.toEpochMilliseconds().takeIf { it > 0 } ?: return null
        }
        val clear = if (snapshot) when (int("isSuccess")) {
            0 -> ClearType.Failed
            1 -> ClearType.Clear
            2 -> ClearType.Hard
            3 -> ClearType.Brave
            4 -> ClearType.Absolute
            5, 6 -> ClearType.Catastrophy
            else -> null
        } else when (flag("isClear")) {
            true -> ClearType.Clear
            false -> ClearType.Failed
            null -> null
        }
        val combo = when {
            score == 1_010_000 -> FullComboType.AllJusticeCritical
            flag("isAllJustice") == true -> FullComboType.AllJustice
            flag("isFullCombo") == true -> FullComboType.FullCombo
            else -> null
        }
        val chain = when (int(if (snapshot) "fullChain" else "fullChainKind")) {
            1 -> FullChainType.FullChain
            2 -> FullChainType.FullChain2
            3 -> FullChainType.FullChain3
            else -> null
        }
        return ImportedScore(title, difficulty, score, clear?.wireValue, combo?.wireValue, chain?.wireValue, playedAt)
    }

    fun plan(payload: ArchivePayload, catalog: CatalogBundle, profileId: String, existing: List<ScoreRecord>,
        importedAt: Long): ScoreBatchPlan =
        ScoreBatchPlanner.plan("archive", payload.fetched, payload.scores, catalog, profileId, existing, importedAt)
}
