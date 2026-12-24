package org.rhythmeta.chunithmd.ui.chart.audio

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Decodes a krtl Ogg Vorbis track while it is still downloading. Network bytes
 * are handed to [VorbisPcmDecoder], which appends PCM into [PcmChunkBuffer]
 * immediately; playback starts after a short preroll instead of waiting for the
 * whole file. The shared downloader still writes the verified cache copy.
 */
class ChartStreamingVorbisTrack(
    private val onDownload: suspend (ChunkSink) -> Unit,
) : ChartTrackSource {
    interface ChunkSink {
        fun onTotalBytes(totalBytes: Long)
        fun onChunk(bytes: ByteArray, offset: Int, length: Int)
    }

    private val buffer = PcmChunkBuffer()
    private val lock = Object()
    private val speedSamples = ArrayDeque<Pair<Long, Long>>()
    private val speedLock = Any()

    @Volatile
    private var closed = false
    @Volatile
    private var failure: Throwable? = null
    @Volatile
    private var downloadDone = false
    @Volatile
    private var complete = false
    @Volatile
    private var receivedBytes = 0L
    @Volatile
    private var totalBytes = -1L
    @Volatile
    override var sampleRate: Int = 0
        private set
    @Volatile
    private var channels: Int = 2

    private var downloadJob: Job? = null

    private val decoder = VorbisPcmDecoder(buffer, { !closed }) { rate, count ->
        sampleRate = rate
        channels = count
        synchronized(lock) { lock.notifyAll() }
    }

    override val frameCount: Long get() = buffer.availableFrames()

    override val durationMillis: Int
        get() {
            val rate = sampleRate
            return if (rate <= 0) 0 else (frameCount * 1000 / rate).toInt()
        }

    override val error: Throwable? get() = failure
    override val isComplete: Boolean get() = complete
    override val decodedFrames: Long get() = buffer.availableFrames()

    override val downloadProgress: TrackDownloadProgress?
        get() {
            if (downloadDone) return null
            val received = receivedBytes
            val speed = synchronized(speedLock) {
                val now = android.os.SystemClock.elapsedRealtime()
                speedSamples.addLast(now to received)
                while (speedSamples.size > 2 && now - speedSamples.first().first > SPEED_WINDOW_MS) {
                    speedSamples.removeFirst()
                }
                val first = speedSamples.firstOrNull()
                if (first == null) 0L else {
                    val elapsed = now - first.first
                    if (elapsed <= 0L) 0L else (received - first.second) * 1_000 / elapsed
                }
            }
            return TrackDownloadProgress(received, if (totalBytes > 0L) totalBytes else 0L, speed.coerceAtLeast(0L))
        }

    override fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int): Int =
        buffer.readFrames(startFrame, out, outOffset, frames)

    override fun start() {
        if (closed || downloadJob != null) return
        downloadJob = CoroutineScope(Dispatchers.IO).launch { downloadLoop() }
    }

    override suspend fun awaitReady(): Boolean = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (true) {
            ensureActive()
            if (closed || failure != null) return@withContext false
            val rate = sampleRate
            if (rate > 0 && buffer.availableFrames() >= rate.toLong() * PREROLL_MS / 1_000) {
                return@withContext true
            }
            if (complete) return@withContext buffer.availableFrames() > 0
            if (System.currentTimeMillis() >= deadline) {
                // A slow network may not deliver a full preroll in time; start with what is decoded.
                return@withContext buffer.availableFrames() > 0
            }
            synchronized(lock) { runCatching { lock.wait(10) } }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }

    override fun close() {
        if (closed) return
        closed = true
        downloadJob?.cancel()
        buffer.clear()
        synchronized(lock) { lock.notifyAll() }
    }

    private suspend fun downloadLoop() {
        val sink = object : ChunkSink {
            override fun onTotalBytes(total: Long) {
                totalBytes = total
                synchronized(lock) { lock.notifyAll() }
            }

            override fun onChunk(bytes: ByteArray, offset: Int, length: Int) {
                if (closed) throw CancellationException("Chart stream closed")
                receivedBytes += length
                decoder.consume(bytes, offset, length)
                synchronized(lock) { lock.notifyAll() }
            }
        }
        try {
            onDownload(sink)
            downloadDone = true
            complete = true
            synchronized(lock) { lock.notifyAll() }
        } catch (error: Throwable) {
            if (!closed && failure == null) {
                failure = error
                Log.w(TAG, "stream download/decode failed", error)
            }
        } finally {
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private companion object {
        private const val TAG = "ChartStreamingVorbis"
        private const val READY_TIMEOUT_MS = 8_000L
        private const val PREROLL_MS = 400L
        private const val SPEED_WINDOW_MS = 1_000L
    }
}
