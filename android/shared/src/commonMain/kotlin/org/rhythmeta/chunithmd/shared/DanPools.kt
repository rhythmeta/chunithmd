package org.rhythmeta.chunithmd.shared

/** Resolve only the selected class. A new release without a historical chart table uses live JP sheets. */
fun CatalogBundle.danPools(version: String, courses: List<DanCourse>): Map<String, DanPool> {
    val definitions = dan ?: return emptyMap()
    val ids = courses.flatMap { it.tracks }.mapNotNull { it.poolId }.distinct()
    if (ids.isEmpty()) return emptyMap()
    val candidates by lazy { catalog.danCharts(version) }
    val byLevel by lazy { candidates.groupBy { it.level } }
    val byId by lazy { candidates.associateBy { (it.songId ?: it.title) to it.difficulty } }
    return buildMap {
        for (id in ids) {
            val pool = definitions.pools[id] ?: continue
            val rule = pool.rule
            if (rule == null) {
                // The first published bundle predates rules and contains only the original snapshots.
                put(id, pool)
                continue
            }
            val charts = if (rule.songIds.isEmpty()) {
                rule.levels.flatMap { byLevel[it].orEmpty() }
                    .filter { rule.difficulty == null || it.difficulty == rule.difficulty }
                    .sortedWith(compareBy({ it.title }, { it.difficulty }))
            } else {
                val difficulty = rule.difficulty ?: "MASTER"
                rule.songIds.mapNotNull { songId ->
                    val chart = byId[songId to difficulty]
                    val level = rule.levelOverrides[songId] ?: chart?.level ?: return@mapNotNull null
                    (chart ?: DanTrack(songId, difficulty)).copy(level = level, constant = rule.constants[songId])
                }
            }
            put(id, pool.copy(charts = charts))
        }
    }
}

private fun Catalog.danCharts(version: String): List<DanTrack> {
    val index = danVersions.indexOf(version)
    val historical = index >= 0
    // Look up the most recent change in release order, not JSON key order.
    fun levelAt(changes: Map<String, String>): String? {
        for (i in index downTo 0) {
            changes[danVersions[i]]?.let { return it.ifEmpty { null } }
        }
        return null
    }
    return buildList {
        for (song in songs) {
            for (sheet in song.sheets) {
                if (!sheet.type.equals("std", true) && !sheet.type.equals("standard", true)) continue
                val level = if (historical) levelAt(sheet.danLevels) ?: continue else {
                    if (!song.isSheetPlayableIn(sheet, "jp")) continue
                    sheet.level
                }
                add(DanTrack(song.title, sheet.difficulty.uppercase(), level, songId = song.songId))
            }
        }
        if (historical) for (chart in danArchive) {
            val level = levelAt(chart.danLevels) ?: continue
            add(DanTrack(chart.title, chart.difficulty, level))
        }
    }
}
