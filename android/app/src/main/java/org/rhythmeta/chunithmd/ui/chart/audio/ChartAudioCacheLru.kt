package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File

/**
 * Bounds `filesDir/chart-audio` to at most [MAX_TRACKS] downloaded songs, mirroring maimaid's
 * chart-audio LRU policy. Only OGG files (and their temporary `.part` siblings) live here; decoded
 * PCM stays in memory.
 *
 * Eviction works on song groups: every file whose name starts with the audio id — `<id>.ogg`,
 * `<id>.ogg.part` and any leftovers from older layouts — is deleted together, so a re-download can
 * never mix files from two generations of the same song.
 */
object ChartAudioCacheLru {
    const val MAX_TRACKS = 5

    /**
     * Deletes the least recently used song groups until at most [maxTracks] remain.
     * [keepKeys] (audio ids) are never deleted; pass the track being prepared now.
     */
    fun prune(
        directory: File,
        keepKeys: Set<String> = emptySet(),
        maxTracks: Int = MAX_TRACKS,
    ) {
        if (maxTracks <= 0) return
        val files = directory.listFiles()?.filter { it.isFile } ?: return
        val groups = LinkedHashMap<String, MutableList<File>>()
        for (file in files) {
            val key = groupKey(file.name) ?: continue
            groups.getOrPut(key) { mutableListOf() }.add(file)
        }
        if (groups.size <= maxTracks) return
        val keep = keepKeys.map { it.lowercase() }.toSet()
        val ordered = groups.entries.sortedBy { entry ->
            entry.value.maxOf { it.lastModified() }
        }
        var remaining = ordered.size
        for ((key, groupFiles) in ordered) {
            if (remaining <= maxTracks) break
            if (key in keep) continue
            groupFiles.forEach { it.delete() }
            remaining--
        }
    }

    /** Deletes file types cached by older versions; audio is only cached as OGG now. */
    fun purgeLegacyFiles(directory: File): Int {
        val files = directory.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (!name.endsWith(".pcm") && !name.endsWith(".meta")) continue
            if (file.delete()) removed++
        }
        return removed
    }

    private fun groupKey(name: String): String? {
        // Every cache file starts with the numeric audio id followed by '.', so the first segment
        // is the song identity. Files without a prefix (e.g. dot-files) are ignored.
        val key = name.substringBefore('.').lowercase()
        return key.takeIf { it.isNotEmpty() }
    }
}
