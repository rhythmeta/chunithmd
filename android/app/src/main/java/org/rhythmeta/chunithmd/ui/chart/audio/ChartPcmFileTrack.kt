package org.rhythmeta.chunithmd.ui.chart.audio

import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Decodes a cached Ogg Vorbis track from disk into memory on a background
 * thread and exposes the growing PCM buffer to the mixer.
 */
class ChartPcmFileTrack(private val source: File) : ChartTrackSource {
    private val buffer = PcmChunkBuffer()
    private val lock = Object()

    @Volatile
    private var closed = false
    @Volatile
    private var failure: Throwable? = null
    @Volatile
    private var complete = false
    @Volatile
    override var sampleRate: Int = 0
        private set
    private var thread: Thread? = null

    private val decoder = VorbisPcmDecoder(buffer, { !closed }) { rate, _ ->
        sampleRate = rate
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

    override fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int): Int =
        buffer.readFrames(startFrame, out, outOffset, frames)

    override fun start() {
        if (closed || thread != null) return
        thread = Thread({ decodeLoop() }, "ChartPcmFileDecode").apply {
            priority = Thread.NORM_PRIORITY
            isDaemon = true
            start()
        }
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
            if (System.currentTimeMillis() >= deadline) return@withContext buffer.availableFrames() > 0
            synchronized(lock) { runCatching { lock.wait(10) } }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }

    override fun close() {
        closed = true
        buffer.clear()
        thread?.let { worker ->
            if (worker !== Thread.currentThread()) runCatching { worker.join(500) }
        }
        thread = null
        synchronized(lock) { lock.notifyAll() }
    }

    private fun decodeLoop() {
        try {
            source.inputStream().use { input ->
                val chunk = ByteArray(64 * 1024)
                while (!closed) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    if (count > 0) {
                        decoder.consume(chunk, 0, count)
                        synchronized(lock) { lock.notifyAll() }
                    }
                }
            }
            if (!closed) complete = true
        } catch (error: Throwable) {
            if (!closed) {
                failure = error
                Log.w(TAG, "decode failed for ${source.name}", error)
            }
        } finally {
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private companion object {
        private const val TAG = "ChartPcmFileTrack"
        private const val READY_TIMEOUT_MS = 5_000L
        private const val PREROLL_MS = 400L
    }
}
