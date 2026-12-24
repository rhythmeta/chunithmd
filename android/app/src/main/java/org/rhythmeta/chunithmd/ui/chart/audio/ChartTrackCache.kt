package org.rhythmeta.chunithmd.ui.chart.audio

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.chart.ChartPreviewRepository

/**
 * Persistent on-disk cache for krtl chart audio, aligned with maimaid's `ChartTrackCache`.
 *
 * Only the downloaded OGG is cached, at `filesDir/chart-audio/<audioId>.ogg`; decoded PCM stays in
 * memory. The directory holds at most [ChartAudioCacheLru.MAX_TRACKS] songs; touching or adding a
 * track evicts the least recently used group, while the track being prepared is always protected.
 */
object ChartTrackCache {
    private const val AUDIO_PREFIX = "audio/"
    private const val OGG_EXTENSION = ".ogg"
    private const val LEGACY_DIRECTORY = "chart-audio"

    fun cacheDirectory(context: Context): File =
        File(context.applicationContext.filesDir, LEGACY_DIRECTORY).apply { mkdirs() }

    /** `audio/2999.ogg` -> `2999`; also the LRU group key and flat cache file stem. */
    fun audioId(audioPath: String): String {
        val name = audioPath.removePrefix(AUDIO_PREFIX)
        val id = name.removeSuffix(OGG_EXTENSION)
        require(AUDIO_PREFIX + id + OGG_EXTENSION == audioPath && id.matches(Regex("""\d+"""))) {
            "Unsupported audio path: $audioPath"
        }
        return id
    }

    fun cacheFileName(audioPath: String): String = "${audioId(audioPath)}$OGG_EXTENSION"

    fun cachedFile(context: Context, audioPath: String): File? {
        val file = File(cacheDirectory(context), cacheFileName(audioPath))
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    /** Marks a cached song as recently used, cleans leftovers, and enforces the five-song cap. */
    fun touch(context: Context, audioPath: String): File? {
        val file = cachedFile(context, audioPath) ?: return null
        val directory = cacheDirectory(context)
        file.setLastModified(System.currentTimeMillis())
        withDirectoryLock(directory) {
            ChartAudioCacheLru.purgeLegacyFiles(directory)
            ChartAudioCacheLru.prune(directory, keepKeys = setOf(audioId(audioPath)))
        }
        return file
    }

    /** Removes a corrupt/incomplete cached song together with any temporary siblings. */
    fun evict(context: Context, audioPath: String) {
        val directory = cacheDirectory(context)
        val id = audioId(audioPath)
        withDirectoryLock(directory) {
            directory.listFiles()
                ?.filter { it.isFile && it.name.substringBefore('.').lowercase() == id }
                ?.forEach { it.delete() }
            ChartAudioCacheLru.prune(directory)
        }
    }

    /**
     * Downloads [audioPath] straight into the persistent cache and forwards every chunk so the
     * decoder can start immediately. The verified file keeps the usual `<audioId>.ogg` name.
     */
    suspend fun stream(
        context: Context,
        audioPath: String,
        onTotalBytes: (Long) -> Unit,
        onChunk: (ByteArray, Int, Int) -> Unit,
    ): File {
        val directory = cacheDirectory(context)
        val fileName = cacheFileName(audioPath)
        val destination = File(directory, fileName)
        ChartPreviewRepository.streamAudio(
            audioPath = audioPath,
            cacheDirectory = directory.absolutePath,
            cacheFileName = fileName,
            onTotalBytes = onTotalBytes,
            onChunk = onChunk,
        )
        return withContext(Dispatchers.IO) {
            destination.setLastModified(System.currentTimeMillis())
            withDirectoryLock(directory) {
                ChartAudioCacheLru.purgeLegacyFiles(directory)
                ChartAudioCacheLru.prune(directory, keepKeys = setOf(audioId(audioPath)))
            }
            destination
        }
    }

    /** Removes the pre-maimaid-parity cache in cacheDir; persistent filesDir cache replaces it. */
    fun cleanupLegacyDirectory(context: Context) {
        val legacy = File(context.applicationContext.cacheDir, LEGACY_DIRECTORY)
        if (legacy.exists()) legacy.deleteRecursively()
    }

    private val directoryLock = Any()

    private inline fun <T> withDirectoryLock(directory: File, block: () -> T): T =
        synchronized(directoryLock) { block() }
}
