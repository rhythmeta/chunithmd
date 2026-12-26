package org.rhythmeta.chunithmd.shared.importing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.encodeUtf8
import org.rhythmeta.chunithmd.shared.*

data class ImportedScore(val title: String, val difficulty: Int, val score: Int, val clear: String?, val fullCombo: String?, val fullChain: String?, val playedAt: Long?)
data class ScoreBatchPlan(val records: List<ScoreRecord>, val result: ScoreImportResult)

internal object ScoreBatchPlanner {
    fun plan(source: String, fetched: Int, scores: List<ImportedScore>, catalog: CatalogBundle,
        profileId: String, existing: List<ScoreRecord>, importedAt: Long): ScoreBatchPlan {
        val matcher = ImportChartMatcher(catalog)
        val histories = existing.filter { it.profileId == profileId }.groupBy { it.sheetKey }
            .mapValues { it.value.toMutableList() }.toMutableMap()
        val fingerprints = existing.filter { it.profileId == profileId }.mapTo(mutableSetOf()) { fingerprint(it) }
        val ids = existing.mapTo(mutableSetOf()) { it.id }
        val additions = mutableListOf<ScoreRecord>()
        var matched = 0
        for ((title, difficulty, score, clear, fullCombo, fullChain, playedAt) in scores) {
            val (song, sheet) = matcher.match(title, difficulty) ?: continue
            matched++
            val sheetKey = song.sheetKey(sheet)
            val history = histories.getOrPut(sheetKey) { mutableListOf() }
            val best = if (playedAt == null) history.bestScoreSummary() else null
            // Undated snapshots only add improvements. Dated plays also preserve history.
            if (playedAt == null && best != null && score <= best.score &&
                !stronger(ClearType.fromWire(clear)?.ordinal, ClearType.fromWire(best.clear)?.ordinal) &&
                !stronger(FullComboType.fromWire(fullCombo)?.ordinal, FullComboType.fromWire(best.fullCombo)?.ordinal) &&
                !stronger(FullChainType.fromWire(fullChain)?.ordinal, FullChainType.fromWire(best.fullChain)?.ordinal)) continue
            val hash = JsonArray(listOf(source, profileId, sheetKey, playedAt?.toString().orEmpty(),
                score.toString(), clear.orEmpty(), fullCombo.orEmpty(), fullChain.orEmpty()).map(::JsonPrimitive))
                .toString().encodeUtf8().sha256().hex()
            val id = "${hash.take(8)}-${hash.substring(8, 12)}-8${hash.substring(13, 16)}-8${hash.substring(17, 20)}-${hash.substring(20, 32)}"
            val record = ScoreRecord(id, profileId, song.songId, sheetKey,
                score, ChunithmScoreRules.rank(score),
                playedAt ?: importedAt,
                clear,
                fullCombo,
                fullChain
            )
            if (!ids.add(id) || !fingerprints.add(fingerprint(record))) continue
            additions += record
            history += record
        }
        return ScoreBatchPlan(additions, ScoreImportResult(fetched, additions.size, fetched - matched))
    }

    private fun stronger(new: Int?, old: Int?) = new != null && (old == null || new < old)
    private fun fingerprint(record: ScoreRecord) = listOf(record.sheetKey, record.playedAt, record.score,
        ClearType.fromWire(record.clear)?.wireValue, FullComboType.fromWire(record.fullCombo)?.wireValue,
        FullChainType.fromWire(record.fullChain)?.wireValue)
}
