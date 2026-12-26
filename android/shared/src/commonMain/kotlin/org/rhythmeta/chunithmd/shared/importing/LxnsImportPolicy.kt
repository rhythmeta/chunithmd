package org.rhythmeta.chunithmd.shared.importing

import kotlinx.serialization.json.*
import org.rhythmeta.chunithmd.shared.*
import kotlin.time.Instant

class LxnsException(val code: String) : Exception(code)
typealias LxnsScore = ImportedScore
data class LxnsPayload(val fetched: Int, val scores: List<LxnsScore>)
data class LxnsImportPlan(val records: List<ScoreRecord>, val result: ScoreImportResult)

object LxnsImportPolicy {
    fun decode(response: JsonObject, songList: JsonObject): LxnsPayload {
        if ((response["success"] as? JsonPrimitive)?.booleanOrNull != true) throw LxnsException("invalid_response")
        val rows = response["data"] as? JsonArray ?: throw LxnsException("invalid_response")
        val songs = (songList["songs"] as? JsonArray ?: throw LxnsException("invalid_response"))
            .filterIsInstance<JsonObject>().associateBy { it.int("id") }
        val scores = rows.mapNotNull { value ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val index = row.int("level_index")?.takeIf { it in 0..5 } ?: return@mapNotNull null
            val score = row.int("score")?.takeIf(ChunithmScoreRules::isValid) ?: return@mapNotNull null
            val id = row.int("id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val song = songs[id]
            var title = (song?.string("title") ?: row.string("song_name"))?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (index == 5) {
                val chart = (song?.get("difficulties") as? JsonArray)?.filterIsInstance<JsonObject>()
                    ?.singleOrNull { it.int("difficulty") == 5 }
                chart?.string("kanji")?.takeIf { it.isNotBlank() }?.let { title = "[${it.removeSurrounding("【", "】")}]$title" }
            }
            val clear = row.string("clear")?.takeIf { it.isNotBlank() }?.lowercase()
            val combo = row.string("full_combo")?.takeIf { it.isNotBlank() }?.lowercase()
            val chain = row.string("full_chain")?.takeIf { it.isNotBlank() }?.lowercase()
            if (clear != null && ClearType.fromWire(clear) == null ||
                combo != null && FullComboType.fromWire(combo) == null ||
                chain != null && FullChainType.fromWire(chain) == null) return@mapNotNull null
            val time = row.string("play_time")?.takeIf { it.isNotBlank() }
            val playedAt = time?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
            if (time != null && (playedAt == null || playedAt <= 0)) return@mapNotNull null
            LxnsScore(title, index, score, clear,
                if (score == 1_010_000) FullComboType.AllJusticeCritical.wireValue else combo, chain, playedAt)
        }
        return LxnsPayload(rows.size, scores)
    }

    fun plan(payload: LxnsPayload, catalog: CatalogBundle, profileId: String, existing: List<ScoreRecord>, importedAt: Long): LxnsImportPlan {
        if (catalog.catalog.songs.isEmpty()) throw LxnsException("catalog_empty")
        val plan = ScoreBatchPlanner.plan("lxns", payload.fetched, payload.scores, catalog, profileId, existing, importedAt)
        return LxnsImportPlan(plan.records, plan.result)
    }

    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
}
