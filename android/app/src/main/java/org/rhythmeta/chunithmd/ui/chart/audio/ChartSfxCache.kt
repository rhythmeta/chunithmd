package org.rhythmeta.chunithmd.ui.chart.audio

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jflac.FLACDecoder
import org.jflac.PCMProcessor
import org.jflac.metadata.StreamInfo
import org.jflac.util.ByteData

/**
 * Persistent FLAC -> PCM16 cache for the bundled cue samples.
 *
 * The APK ships the original FLAC files under `assets/chart/sfx/<index>.flac`. On the first chart
 * preview the cues are decoded alongside the song into `filesDir/chart-sfx/<index>.pcm`
 * (48 kHz stereo signed 16-bit little-endian) plus a manifest. Later previews validate the
 * manifest/file lengths and load the cached PCM directly without touching FLAC assets again.
 *
 * Conversion writes into a staging directory. Only after every cue decoded successfully is the
 * manifest published atomically, so a cancelled conversion, process kill or corrupt cue never
 * leaves a cache that looks complete. Call [ensure] on an IO dispatcher.
 */
object ChartSfxCache {
    const val CACHE_VERSION = 1
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 2
    const val BITS_PER_SAMPLE = 16
    private const val DIRECTORY = "chart-sfx"
    private const val MANIFEST = "manifest.txt"
    private const val FRAME_BYTES = CHANNELS * (BITS_PER_SAMPLE / 8)
    private const val HEADER = "version=$CACHE_VERSION\nrate=$SAMPLE_RATE\nchannels=$CHANNELS\nbits=$BITS_PER_SAMPLE"
    private val cueIndices: List<Int> = ChartSfxKind.entries.map { it.index }.distinct().sorted()
    private val lock = Any()

    /** Persistent directory under `filesDir`, not evicted with the five-song audio cache. */
    fun directory(context: Context): File =
        File(context.applicationContext.filesDir, DIRECTORY).apply { mkdirs() }

    /**
     * Returns [directory] once every cue is present as valid PCM. A valid cache is reused without
     * opening any FLAC asset. Otherwise all cues are decoded into staging and published together.
     *
     * @param isActive checked between cues and inside every decoded PCM callback; throwing
     *   [kotlinx.coroutines.CancellationException] aborts conversion and cleans staging.
     */
    fun ensure(
        directory: File,
        openAsset: (String) -> InputStream,
        isActive: () -> Boolean = { true },
    ): File = synchronized(lock) {
        if (isValid(directory)) return directory
        val staging = File(directory, ".staging")
        staging.deleteRecursively()
        directory.mkdirs()
        staging.mkdirs()
        try {
            val entries = ArrayList<String>(cueIndices.size)
            for (id in cueIndices) {
                isActive()
                val output = File(staging, "$id.pcm")
                val frames = decodeCue(openAsset("chart/sfx/$id.flac"), output, isActive)
                entries += "$id=$frames"
            }
            isActive()
            // Drop an old invalid cache only after the replacement decoded completely.
            directory.listFiles()?.forEach { if (it.isFile) it.delete() }
            for (id in cueIndices) {
                moveIntoPlace(File(staging, "$id.pcm"), File(directory, "$id.pcm"))
            }
            val manifestTemp = File(directory, "$MANIFEST.part")
            manifestTemp.writeText(buildString {
                append(HEADER).append('\n')
                entries.forEach { append(it).append('\n') }
            })
            moveIntoPlace(manifestTemp, File(directory, MANIFEST))
            staging.deleteRecursively()
            directory
        } catch (error: Throwable) {
            staging.deleteRecursively()
            runCatching { File(directory, "$MANIFEST.part").delete() }
            throw error
        }
    }

    /** True when the manifest matches this cache version and every cached PCM file has its size. */
    fun isValid(directory: File): Boolean {
        val manifest = File(directory, MANIFEST)
        if (!manifest.isFile) return false
        val lines = runCatching { manifest.readLines() }.getOrNull() ?: return false
        if (lines.take(4).joinToString("\n") != HEADER) return false
        val framesById = HashMap<Int, Long>()
        for (line in lines.drop(4)) {
            if (line.isBlank()) continue
            val separator = line.indexOf('=')
            if (separator <= 0) return false
            val id = line.substring(0, separator).toIntOrNull() ?: return false
            val frames = line.substring(separator + 1).toLongOrNull() ?: return false
            if (frames <= 0L || framesById.put(id, frames) != null) return false
        }
        if (framesById.keys != cueIndices.toSet()) return false
        for ((id, frames) in framesById) {
            val file = File(directory, "$id.pcm")
            if (!file.isFile || file.length() != frames * FRAME_BYTES) return false
        }
        return true
    }

    /** Reads one cached cue as little-endian stereo PCM16 samples. */
    internal fun readPcm(directory: File, index: Int): ShortArray {
        val bytes = File(directory, "$index.pcm").readBytes()
        require(bytes.isNotEmpty() && bytes.size % FRAME_BYTES == 0) {
            "Invalid cached cue $index (${bytes.size} bytes)"
        }
        val samples = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return samples
    }

    private fun moveIntoPlace(source: File, target: File) {
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
    }

    /** Decodes one stereo 16-bit FLAC asset and returns its frame count. */
    private fun decodeCue(input: InputStream, output: File, isActive: () -> Boolean): Long {
        val decoder = FLACDecoder(BufferedInputStream(input, 64 * 1024))
        var streamInfo: StreamInfo? = null
        var byteCount = 0L
        BufferedOutputStream(FileOutputStream(output), 64 * 1024).use { out ->
            decoder.addPCMProcessor(object : PCMProcessor {
                override fun processStreamInfo(info: StreamInfo) {
                    streamInfo = info
                }

                override fun processPCM(pcm: ByteData) {
                    isActive()
                    val length = pcm.len
                    if (length <= 0) return
                    out.write(pcm.data, 0, length)
                    byteCount += length
                }
            })
            decoder.decode()
        }
        val info = streamInfo ?: error("FLAC cue has no stream info")
        require(info.sampleRate == SAMPLE_RATE) { "Unexpected cue sample rate ${info.sampleRate}" }
        require(info.channels == CHANNELS) { "Unexpected cue channels ${info.channels}" }
        require(info.bitsPerSample == BITS_PER_SAMPLE) { "Unexpected cue bits ${info.bitsPerSample}" }
        require(decoder.badFrames == 0) { "Corrupt FLAC frames: ${decoder.badFrames}" }
        require(byteCount > 0L && byteCount % FRAME_BYTES == 0L) { "Empty or misaligned cue PCM" }
        return byteCount / FRAME_BYTES
    }
}
