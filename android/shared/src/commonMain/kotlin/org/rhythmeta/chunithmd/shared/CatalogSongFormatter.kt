package org.rhythmeta.chunithmd.shared

object CatalogSongFormatter {
    fun displayTitle(song: CatalogSong): String = displayTitle(song.title, song.sheets)

    fun displayTitle(title: String, sheets: List<CatalogSheet>): String =
        titleWithMarkers(title, sheets.filter { it.type.equals("we", ignoreCase = true) }.map { it.difficulty })

    fun titleWithMarkers(title: String, difficulties: List<String>): String {
        val markers = difficulties.asSequence()
            .map { it.trim().removeSurrounding("【", "】").trim() }
            .filter(String::isNotEmpty)
            .distinct()
            .toList()
        if (markers.isEmpty()) return title

        val prefix = markers.joinToString(separator = "][", prefix = "[", postfix = "]")
        return if (title.startsWith(prefix)) title else "$prefix $title"
    }

    fun worldsEndLabel(level: String): String {
        val stars = worldsEndStarCount(level)?.coerceAtMost(5)
            ?: return level.ifBlank { "-" }
        return "★".repeat(stars) + "☆".repeat(5 - stars)
    }
}
