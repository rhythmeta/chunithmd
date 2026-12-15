package org.rhythmeta.chunithmd.shared.importing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.encodeUtf8
import org.rhythmeta.chunithmd.shared.*

class WahlapException(val code: String) : Exception(code)
data class WahlapScore(val title: String, val difficulty: Int, val score: Int,
    val clear: String?, val fullCombo: String?, val fullChain: String?)
data class WahlapPayload(val fetched: Int, val scores: List<WahlapScore>)
data class WahlapImportPlan(val records: List<ScoreRecord>, val result: ScoreImportResult)

/**
 * Wahlap (华立) serves CN best scores as HTML pages, one per difficulty, without
 * play timestamps. Parsing is intentionally small: each chart is a
 * `musiclist_box` block holding a title, an optional high-score element, and
 * lamp icons named after the wire values used by the score model.
 */
object WahlapImportPolicy {
    val PAGE_NAMES = listOf("basic", "advanced", "expert", "master", "ultima", "worldsEnd")

    fun isEligible(server: ProfileServer?) = server == ProfileServer.Cn

    fun decode(pages: Map<String, String>): WahlapPayload {
        val scores = PAGE_NAMES.flatMapIndexed { difficulty, name ->
            val page = pages[name] ?: throw WahlapException("invalid_response")
            decodePage(page, difficulty)
        }
        return WahlapPayload(scores.size, scores)
    }

    fun plan(payload: WahlapPayload, catalog: CatalogBundle, profileId: String,
        existing: List<ScoreRecord>, importedAt: Long): WahlapImportPlan {
        if (catalog.catalog.songs.isEmpty()) throw WahlapException("catalog_empty")
        val matcher = ImportChartMatcher(catalog)
        val histories = existing.filter { it.profileId == profileId }.groupBy { it.sheetKey }
            .mapValues { it.value.toMutableList() }.toMutableMap()
        val fingerprints = existing.filter { it.profileId == profileId }.mapTo(mutableSetOf()) { fingerprint(it) }
        val ids = existing.mapTo(mutableSetOf()) { it.id }
        val additions = mutableListOf<ScoreRecord>()
        var matched = 0
        val skippedTitles = mutableListOf<String>()
        for ((title, difficulty, score, clear, fullCombo, fullChain) in payload.scores) {
            val (song, sheet) = matcher.match(title, difficulty) ?: run {
                skippedTitles += "$title [${PAGE_NAMES[difficulty]}]"
                continue
            }
            matched++
            val sheetKey = song.sheetKey(sheet)
            val history = histories.getOrPut(sheetKey) { mutableListOf() }
            val best = history.bestScoreSummary()
            // Undated snapshots only add improvements, like the Lxns snapshot import.
            if (best != null && score <= best.score &&
                !stronger(ClearType.fromWire(clear)?.ordinal, ClearType.fromWire(best.clear)?.ordinal) &&
                !stronger(FullComboType.fromWire(fullCombo)?.ordinal, FullComboType.fromWire(best.fullCombo)?.ordinal) &&
                !stronger(FullChainType.fromWire(fullChain)?.ordinal, FullChainType.fromWire(best.fullChain)?.ordinal)) continue
            val hash = JsonArray(listOf("wahlap", profileId, sheetKey,
                score.toString(), clear.orEmpty(), fullCombo.orEmpty(), fullChain.orEmpty()).map(::JsonPrimitive))
                .toString().encodeUtf8().sha256().hex()
            val id = "${hash.take(8)}-${hash.substring(8, 12)}-8${hash.substring(13, 16)}-8${hash.substring(17, 20)}-${hash.substring(20, 32)}"
            val record = ScoreRecord(id, profileId, song.songId, sheetKey,
                score, ChunithmScoreRules.rank(score), importedAt, clear, fullCombo, fullChain)
            if (!ids.add(id) || !fingerprints.add(fingerprint(record))) continue
            additions += record
            history += record
        }
        return WahlapImportPlan(additions, ScoreImportResult(payload.fetched, additions.size, payload.fetched - matched, skippedTitles))
    }

    private fun decodePage(page: String, difficulty: Int): List<WahlapScore> {
        val starts = boxStart.findAll(page).map { it.range.first }.toList()
        // A real difficulty page always lists charts, played or not. Anything else
        // (login wall, maintenance notice) is not a score page.
        if (starts.isEmpty()) throw WahlapException("invalid_response")
        return starts.mapIndexedNotNull { index, start ->
            // Each chart sits in its own form; stop there so page chrome after the
            // last chart cannot contribute stray icons.
            val formEnd = page.indexOf("</form>", start).takeIf { it >= 0 } ?: page.length
            val block = page.substring(start, minOf(starts.getOrNull(index + 1) ?: page.length, formEnd))
            val title = titleText(block, difficulty) ?: return@mapIndexedNotNull null
            val score = highScore(block) ?: return@mapIndexedNotNull null
            val icons = iconName.findAll(block).map { it.groupValues[1].lowercase() }.toSet()
            WahlapScore(title, difficulty, score,
                // A played chart with no clear icon never cleared,
                // whatever the best score (e.g. HARD gauge failures
                // can score well above 500,000).
                clear = clearIcons.firstOrNull { it.first in icons }?.second?.wireValue
                    ?: ClearType.Failed.wireValue,
                fullCombo = when {
                    score == ChunithmScoreRules.maximumScore -> FullComboType.AllJusticeCritical.wireValue
                    else -> comboIcons.firstOrNull { it.first in icons }?.second?.wireValue
                },
                fullChain = chainIcons.firstOrNull { it.first in icons }?.second?.wireValue)
        }
    }

    private fun titleText(block: String, difficulty: Int): String? {
        val pattern = if (difficulty == 5) worldsEndTitle else musicTitle
        val inner = pattern.find(block)?.groupValues?.get(1) ?: return null
        return decodeEntities(stripTags(inner)).replace(Regex("\\s+"), " ").trim()
            .takeIf(String::isNotBlank)
    }

    private fun highScore(block: String): Int? {
        val inner = highScoreElement.find(block)?.groupValues?.get(1) ?: return null
        val digits = scoreNumber.find(stripTags(inner))?.value ?: return null
        return digits.replace(",", "").toIntOrNull()?.takeIf(ChunithmScoreRules::isValid)
    }

    private fun stripTags(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>"), " ")
        .replace(Regex("<[^>]*>"), "")

    private fun decodeEntities(text: String): String = entity.replace(text) { match ->
        val body = match.groupValues[1]
        when {
            body.startsWith("#x", true) -> codePoint(body.drop(2).toIntOrNull(16)) ?: match.value
            body.startsWith("#") -> codePoint(body.drop(1).toIntOrNull()) ?: match.value
            else -> namedEntities[body.lowercase()] ?: match.value
        }
    }

    private fun codePoint(code: Int?): String? = when {
        code == null || code !in 1..0x10FFFF || code in 0xD800..0xDFFF -> null
        code <= 0xFFFF -> code.toChar().toString()
        else -> {
            val offset = code - 0x10000
            buildString {
                append((0xD800 + (offset shr 10)).toChar())
                append((0xDC00 + (offset and 0x3FF)).toChar())
            }
        }
    }

    private fun stronger(new: Int?, old: Int?) = new != null && (old == null || new < old)
    private fun fingerprint(record: ScoreRecord) = listOf(record.sheetKey, record.playedAt, record.score,
        ClearType.fromWire(record.clear)?.wireValue, FullComboType.fromWire(record.fullCombo)?.wireValue,
        FullChainType.fromWire(record.fullChain)?.wireValue)

    // Strongest first, matching the enum order of the score model.
    private val clearIcons = listOf(
        "catastrophy" to ClearType.Catastrophy,
        "absolute" to ClearType.Absolute,
        "brave" to ClearType.Brave,
        "hard" to ClearType.Hard,
        "clear" to ClearType.Clear,
        "failed" to ClearType.Failed,
    )
    private val comboIcons = listOf(
        "alljusticecritical" to FullComboType.AllJusticeCritical,
        "alljustice" to FullComboType.AllJustice,
        "fullcombo" to FullComboType.FullCombo,
    )
    private val chainIcons = listOf(
        "fullchain3" to FullChainType.FullChain3,
        "fullchain" to FullChainType.FullChain,
        "fullchain2" to FullChainType.FullChain2,
    )
    private val namedEntities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "copy" to "©", "reg" to "®", "trade" to "™",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "middot" to "·",
        "laquo" to "«", "raquo" to "»", "times" to "×", "divide" to "÷",
        "plusmn" to "±", "deg" to "°", "micro" to "µ", "para" to "¶",
        "sect" to "§", "yen" to "¥", "euro" to "€", "pound" to "£", "cent" to "¢",
    )

    private val boxStart = Regex("""class\s*=\s*"[^"]*\bmusiclist_box\b[^"]*"""")
    private val musicTitle = Regex(
        """class\s*=\s*"[^"]*\bmusic_title\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val worldsEndTitle = Regex(
        """class\s*=\s*"[^"]*\bmusiclist_worldsend_title\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val highScoreElement = Regex(
        """class\s*=\s*"[^"]*\bplay_musicdata_highscore\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val scoreNumber = Regex("""[0-9][0-9,]*""")
    private val iconName = Regex("""icon_([A-Za-z0-9]+)\.png""", RegexOption.IGNORE_CASE)
    private val entity = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]+);""")
}
