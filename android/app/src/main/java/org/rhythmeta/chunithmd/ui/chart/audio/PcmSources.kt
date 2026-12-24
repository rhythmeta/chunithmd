package org.rhythmeta.chunithmd.ui.chart.audio

/**
 * One decoded cue sample. [samples] is interleaved signed 16-bit PCM at the
 * bank's sample rate; [channels] is 1 (mono) or 2 (stereo). When
 * [loopEndFrame] > [loopStartFrame], a looping voice wraps inside that sample
 * range exactly like the reference Web Audio buffer source.
 */
data class SfxSample(
    val samples: ShortArray,
    val channels: Int = 1,
    val loopStartFrame: Int = 0,
    val loopEndFrame: Int = 0,
)

/** SFX samples at the mixer's sample rate. Implemented by the Android asset loader. */
interface SfxSampleBank {
    val sampleRate: Int

    /** Samples for [kind], or null when the asset is missing. */
    fun sample(kind: ChartSfxKind): SfxSample?
}

/** Read-only random access to decoded music PCM. Frames are interleaved stereo 16-bit. */
interface PcmFrameSource {
    val frameCount: Long

    /** False while a background decoder may still deliver frames. */
    val isComplete: Boolean get() = true

    /** Reads up to [frames] frames starting at [startFrame]; returns the frames actually written. */
    fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int): Int

    fun close() = Unit
}

/** Live download statistics of a track that is still being fetched. */
data class TrackDownloadProgress(
    val receivedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
) {
    /** 0..100; 0 when the total size is unknown. */
    val percent: Int
        get() = if (totalBytes <= 0L) 0 else ((receivedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
}

/**
 * Music track that can be prepared asynchronously (from a cached file or straight off the network)
 * and then read by the mixer while it is still being decoded.
 */
interface ChartTrackSource : PcmFrameSource {
    val sampleRate: Int
    val durationMillis: Int
    val error: Throwable?

    /** One past the last frame currently decodable. */
    val decodedFrames: Long get() = frameCount

    /** Starts the background decode/download. Idempotent. */
    fun start()

    /** Suspends until the format is known and a short preroll is decoded. */
    suspend fun awaitReady(): Boolean

    /** Download statistics while the track is still arriving, or null for a cached file. */
    val downloadProgress: TrackDownloadProgress? get() = null
}

/** In-memory source used by pure JVM tests. */
class MemoryPcmFrameSource(private val samples: ShortArray) : PcmFrameSource {
    override val frameCount: Long = (samples.size / 2).toLong()

    override fun readFrames(
        startFrame: Long,
        out: ShortArray,
        outOffset: Int,
        frames: Int,
    ): Int {
        if (startFrame >= frameCount || frames <= 0) return 0
        val available = minOf(frames.toLong(), frameCount - startFrame).toInt()
        val sourceIndex = (startFrame * 2).toInt()
        System.arraycopy(samples, sourceIndex, out, outOffset, available * 2)
        return available
    }
}
