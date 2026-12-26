package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.localization.tr

/** Match by title and chart identity. Levels change between releases. */
class DanSongIndex(songs: List<CatalogSong>) {
    private val byId = songs.associateBy { it.songId }
    private val byTitle = songs.groupBy { key(it.title) }

    fun resolve(track: DanTrack): DanSongMatch? {
        if (track.poolId != null) return null
        if (track.isWorldsEnd) return resolveWorldsEnd(track)
        if (track.songId != null) {
            val song = byId[track.songId] ?: return null
            val sheet = song.sheets.singleOrNull {
                !it.type.equals("we", true) && it.difficulty.equals(track.difficulty, true)
            }
            return DanSongMatch(song, sheet?.let(song::sheetKey))
        }
        val title = track.title
        val candidates = byTitle[key(title)] ?: return null
        val sameType = candidates.filter { song ->
            song.sheets.any { it.type.equals("we", true) == track.isWorldsEnd }
        }
        val exact = sameType.filter { it.title == title }.ifEmpty { sameType }
        val matches = exact.flatMap { song ->
            song.sheets.filter { sheet ->
                (sheet.type.equals("std", true) || sheet.type.equals("standard", true)) &&
                    sheet.difficulty.equals(track.difficulty, true)
            }.map { DanSongMatch(song, song.sheetKey(it)) }
        }
        // A retired chart can still link to the song, but must never inherit another chart's score.
        return matches.singleOrNull() ?: exact.singleOrNull()?.let { DanSongMatch(it, null) }
    }

    private fun resolveWorldsEnd(track: DanTrack): DanSongMatch? {
        val marker = track.level.substringBefore('☆')
        val stars = track.level.substringAfter('☆', "").toIntOrNull()
        val title = track.title.removePrefix("[$marker]").removePrefix("【$marker】").trim()
        val songs = if (track.songId != null) listOfNotNull(byId[track.songId])
            else byTitle[key(title)].orEmpty()
        val matches = songs.mapNotNull { song ->
            val sheet = song.sheets.singleOrNull {
                it.type.equals("we", true) &&
                    key(it.difficulty.trim('【', '】', '[', ']')) == key(marker) &&
                    (stars == null || worldsEndStarCount(it.level) == stars || it.level.toIntOrNull() == stars)
            } ?: return@mapNotNull null
            DanSongMatch(song, song.sheetKey(sheet))
        }
        if (matches.size <= 1) return matches.singleOrNull()
        // Random has six distinct jackets and score keys for the same WE marker and star count.
        // The parent shows a representative jacket, never a score from an arbitrary variant.
        val variants = matches.sortedBy { it.song.songId }
        return DanSongMatch(
            song = variants.first().song,
            sheetKey = null,
            variants = variants.mapIndexed { index, match ->
                track.copy(
                    songId = match.song.songId,
                    displayTitle = tr("{0} · 模式 {1}", match.song.title, index + 1),
                )
            },
        )
    }

    private fun key(title: String) = buildString {
        for (c in title) {
            if (c.isWhitespace()) continue
            when (c) {
                '“', '”' -> append('"')
                in '！'..'～' -> append(c - 0xFEE0)
                else -> append(c)
            }
        }
    }.lowercase()
}

data class DanSongMatch(
    val song: CatalogSong,
    val sheetKey: String?,
    val variants: List<DanTrack> = emptyList(),
)
