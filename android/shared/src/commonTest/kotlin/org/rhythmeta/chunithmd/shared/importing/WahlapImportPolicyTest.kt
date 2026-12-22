package org.rhythmeta.chunithmd.shared.importing

import org.rhythmeta.chunithmd.shared.*
import kotlin.test.*

internal fun wahlapBox(title: String, score: String? = null, vararg icons: String, worldsEnd: Boolean = false): String {
val titleClass = if (worldsEnd) "musiclist_worldsend_title" else "music_title"
val highScore = score?.let { """<div class="play_musicdata_highscore">分数：<span class="text_b">$it</span></div>"""}.orEmpty()
val iconHtml = if (icons.isEmpty()) "" else """<div class="play_musicdata_icon clearfix">""" +
icons.joinToString("") { """<img src="https://chunithm.wahlap.com/mobile/images/icon_$it.png" />"""} + "</div>"
return """<form method="post"><div class="w388 musiclist_box bg_master">""" +
"""<div class="$titleClass">$title</div>$highScore$iconHtml</div>""" +
"""<input type="hidden" name="idx" value="1" /></form>"""
}

internal fun wahlapPages(vararg overrides: Pair<String, String>): Map<String, String> {
val pages = WahlapImportPolicy.PAGE_NAMES.associateWith { wahlapBox("Unplayed")}.toMutableMap()
pages.putAll(overrides)
return pages
}

class WahlapImportPolicyTest {
private val profileId = "10000000-0000-4000-8000-000000000001"
private val catalog = CatalogBundle(1, Catalog(songs = listOf(
CatalogSong("local", "Song", sheets = listOf(
CatalogSheet("std", "basic"), CatalogSheet("std", "master"), CatalogSheet("std", "ultima"))),
CatalogSong("we-stop", "Song", sheets = listOf(CatalogSheet("we", ""))),
CatalogSong("we-mad", "Song", sheets = listOf(CatalogSheet("we", ""))),
)))
private fun plan(payload: WahlapPayload, existing: List<ScoreRecord> = emptyList(), time: Long = 10) =
WahlapImportPolicy.plan(payload, catalog, profileId, existing, time)

@Test fun decodesEveryDifficultyWithLampsEntitiesAndWorldsEndTitles() {
val payload = WahlapImportPolicy.decode(wahlapPages(
"basic" to wahlapBox("Tom &amp; Jerry", "975,000", "clear", "fullcombo", "rank_8"),
"advanced" to wahlapBox("Song", "990,000", "hard"),
"expert" to wahlapBox("Song", "1,000,000", "brave", "alljustice", "fullchain2"),
"master" to wahlapBox("Song", "1,009,000", "absolute", "alljusticecritical", "fullchain"),
"ultima" to wahlapBox("Song", "1,010,000", "catastrophy", "fullchain3"),
"worldsEnd" to wahlapBox("Song", "900,000", "clear", worldsEnd = true),
))
assertEquals(6, payload.fetched)
assertEquals(listOf(0, 1, 2, 3, 4, 5), payload.scores.map { it.difficulty})
assertEquals("Tom & Jerry", payload.scores[0].title)
assertEquals(listOf("clear", "hard", "brave", "absolute", "catastrophy", "clear"),
payload.scores.map { it.clear})
assertEquals(listOf("fullcombo", null, "alljustice", "alljusticecritical", "alljusticecritical", null),
payload.scores.map { it.fullCombo})
assertEquals(listOf(null, null, "fullchain2", "fullchain", "fullchain3", null),
payload.scores.map { it.fullChain})
assertEquals(1_009_000, payload.scores[3].score)
}

@Test fun decodesNumericEntitiesAndSkipsUnplayedOrInvalidBlocks() {
val payload = WahlapImportPolicy.decode(wahlapPages(
"master" to listOf(
wahlapBox("A &#8212; B &#x2605; &quot;C&quot;", "1,000,000", "clear"),
wahlapBox("Unplayed"),
wahlapBox("Too High", "1,010,001", "clear"),
wahlapBox(" ", "900,000", "clear"),
wahlapBox("No Number", "---", "clear"),
).joinToString(""),
))
assertEquals(1, payload.fetched)
assertEquals("A — B ★ \"C\"", payload.scores.single().title)
}

@Test fun missingOrForeignPagesNeverProduceAnImport() {
assertEquals("invalid_response", assertFailsWith<WahlapException> {
WahlapImportPolicy.decode(wahlapPages() - "ultima")
}.code)
assertEquals("invalid_response", assertFailsWith<WahlapException> {
WahlapImportPolicy.decode(wahlapPages("basic" to "<html><body>login</body></html>"))
}.code)
}

@Test fun planMatchesChartsAndSkipsAmbiguousWorldsEnd() {
val payload = WahlapImportPolicy.decode(wahlapPages(
"master" to wahlapBox("Song", "1,009,000", "hard", "alljustice", "fullchain"),
"worldsEnd" to wahlapBox("Song", "900,000", "clear", worldsEnd = true),
"basic" to wahlapBox("Missing", "900,000", "clear"),
))
val result = plan(payload)
assertEquals(ScoreImportResult(3, 1, 2, listOf("Missing [basic]", "Song [worldsEnd]")), result.result)
val record = result.records.single()
assertEquals("local:std:master", record.sheetKey)
assertEquals(10, record.playedAt)
assertEquals("SSS+", record.rank)
}

@Test fun undatedSnapshotsOnlyAddImprovementsAndNeverDuplicate() {
val payload = WahlapPayload(1, listOf(
WahlapScore("Song", 3, 1_009_000, "hard", "alljustice", "fullchain")))
val first = plan(payload)
assertEquals(1, first.records.size)
assertTrue(plan(payload, first.records, 99).records.isEmpty())
// A higher manual score with weaker lamps still gains the snapshot lamps.
val manual = ScoreRecord("manual", profileId, "local", "local:std:master", 1_010_000, "SSS+", 1, "clear")
val merged = plan(payload, listOf(manual))
assertEquals(1, merged.records.size)
val history = listOf(manual) + merged.records
assertEquals("hard", history.bestScoreSummary()?.clear)
assertEquals("fullchain", history.bestScoreSummary()?.fullChain)
assertTrue(plan(payload, history, 100).records.isEmpty())
// Weaker snapshots add nothing.
val weaker = WahlapPayload(1, listOf(
WahlapScore("Song", 3, 990_000, "clear", "fullcombo", "fullchain2")))
assertTrue(plan(weaker, history).records.isEmpty())
// Another profile's records do not suppress the import.
assertEquals(1, plan(payload, first.records.map { it.copy(id = "other-record", profileId = "other") }).records.size)
}

@Test fun emptyCatalogFailsAndOnlyChineseProfilesAreEligible() {
val payload = WahlapPayload(0, emptyList())
assertEquals("catalog_empty", assertFailsWith<WahlapException> {
WahlapImportPolicy.plan(payload, CatalogBundle(1, Catalog(songs = emptyList())), profileId, emptyList(), 10)
}.code)
assertTrue(WahlapImportPolicy.isEligible(ProfileServer.Cn))
assertFalse(WahlapImportPolicy.isEligible(ProfileServer.Jp))
assertFalse(WahlapImportPolicy.isEligible(ProfileServer.Intl))
assertFalse(WahlapImportPolicy.isEligible(null))
}
}
