package org.rhythmeta.chunithmd.shared

enum class ScoreQueryDimension(val label: String, val labels: List<String>) {
    Rank("评级", listOf("SSS+", "SSS", "SS+", "SS", "S+", "S")),
    Clear("CLEAR", ClearType.entries.map { it.displayName }),
    Combo("Full Combo", FullComboType.entries.map { it.displayName }),
    Chain("Full Chain", FullChainType.entries.map { it.displayName }),
}

data class ScoreQueryBucket(val label: String, val count: Int, val other: Boolean)
data class ScoreQuerySummary(val chartCount: Int, val buckets: List<ScoreQueryBucket>)

fun calculateScoreQuerySummary(entries: List<ScoreQueryEntry>, dimension: ScoreQueryDimension): ScoreQuerySummary {
    val labels = dimension.labels
    val counts = IntArray(labels.size + 1)
    for (entry in entries) {
        val value = when (dimension) {
            ScoreQueryDimension.Rank -> entry.rank
            ScoreQueryDimension.Clear -> ClearType.displayName(entry.clear)
            ScoreQueryDimension.Combo -> displayFullCombo(entry.fullCombo)
            ScoreQueryDimension.Chain -> displayFullChain(entry.fullChain)
        }
        val index = labels.indexOf(value)
        counts[if (index < 0) labels.size else index]++
    }
    val buckets = counts.mapIndexed { index, count ->
        ScoreQueryBucket(
            label = labels.getOrNull(index) ?: if (dimension == ScoreQueryDimension.Rank) "其他" else "无",
            count = count,
            other = index == labels.size,
        )
    }
    return ScoreQuerySummary(entries.size, buckets)
}

/** Preserve the proportions of larger buckets while giving each visible segment a minimum width. */
fun ScoreQuerySummary.segmentWidths(available: Double, minimum: Double): List<Double> {
    val widths = MutableList(buckets.size) { 0.0 }
    var pool = buckets.indices.filter { buckets[it].count > 0 }
    if (pool.isEmpty() || available <= 0.0) return widths

    val minWidth = minimum.coerceIn(0.0, available / pool.size)
    var remaining = available
    while (pool.isNotEmpty()) {
        val total = pool.sumOf { buckets[it].count }.toDouble()
        val narrow = pool.filter { remaining * buckets[it].count / total < minWidth }
        if (narrow.isEmpty()) {
            pool.forEach { widths[it] = remaining * buckets[it].count / total }
            break
        }
        narrow.forEach { widths[it] = minWidth }
        remaining = (remaining - minWidth * narrow.size).coerceAtLeast(0.0)
        pool = pool - narrow.toSet()
    }
    return widths
}
