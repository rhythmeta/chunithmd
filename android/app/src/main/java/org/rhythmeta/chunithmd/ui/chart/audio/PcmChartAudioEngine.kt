package org.rhythmeta.chunithmd.ui.chart.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import kotlin.math.roundToLong
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.chart.PreviewChart
import org.rhythmeta.chunithmd.shared.chart.ChartSound

/**
 * PCM music + SFX engine.
 *
 * One [AudioTrack] carries the whole mix: the decoded music stream and every SFX voice are rendered
 * by [ChartMixer] on a dedicated audio thread, so both share the same output latency and SFX start
 * on the exact sample frame of their event. The chart clock is extrapolated from
 * [AudioTrack.getTimestamp], so the visible chart follows the audible mix instead of a separate
 * media clock.
 *
 * The UI thread only publishes commands (play/pause/seek/settings) and reads [chartPositionMs];
 * it never touches voices or buffers.
 */
class PcmChartAudioEngine(context: Context) {
    private val appContext = context.applicationContext
    private val framesPerBuffer = FRAMES_PER_BUFFER

    private val sampleRate = ChartSfxSampleBank.ASSET_RATE

    private val mutableState = MutableStateFlow<ChartAudioState>(ChartAudioState.Idle)
    val state: StateFlow<ChartAudioState> = mutableState.asStateFlow()

    @Volatile
    var isReady: Boolean = false
        private set

    @Volatile
    var isPlaying: Boolean = false
        private set

    @Volatile
    private var clock = ChartAudioClock(48_000)
    private val commands = ConcurrentLinkedQueue<Command>()
    private val wakeLock = Object()

    private var mixer: ChartMixer? = null
    private var source: ChartTrackSource? = null
    private var sampleBank: ChartSfxSampleBank? = null
    private var track: AudioTrack? = null
    private var mixThread: Thread? = null

    @Volatile
    private var running = false
    @Volatile
    private var mixPlaying = false
    @Volatile
    private var trackFrameBase = 0L
    @Volatile
    private var playheadBase = 0L

    @Volatile
    private var latestSeekGeneration = 0L
    @Volatile
    private var requestedSeekPositionMs = 0.0
    @Volatile
    private var requestedSeekToken = 0L
    @Volatile
    private var appliedSeekToken = 0L
    @Volatile
    private var pendingSpeed = 1f
    @Volatile
    private var appliedSpeed = 1f
    private var submittedFrames = 0L
    private var speedBase = 0L

    @Volatile
    private var musicVolume = 1f
    @Volatile
    private var sfxVolume = 1f
    @Volatile
    private var sfxEnabled = true

    private var chart: PreviewChart? = null
    @Volatile
    private var chartDurationMs = 0.0

    @Volatile
    private var prepareGeneration = 0L
    private var preparedKey: String? = null
    private var timestampCounter = 0
    private var writeFailureCount = 0

    /** Prepares a cached track file (decoded in memory while playback starts). */
    suspend fun prepare(file: File, key: String): Boolean =
        prepare(ChartPcmFileTrack(file), key)

    /**
     * Prepares a track source (cached file or network stream) and starts the mix thread once a
     * short lead is decoded. Returns false when the track cannot be played; the chart then runs
     * silently instead of blocking the preview.
     */
    suspend fun prepare(trackSource: ChartTrackSource, key: String): Boolean {
        if (preparedKey == key && isReady) return true
        if (isReady || mixer != null) {
            withContext(Dispatchers.IO) { releaseInternal() }
        }
        val generation = ++prepareGeneration
        mutableState.value = ChartAudioState.Preparing
        val startedAt = SystemClock.uptimeMillis()
        var createdTrack: AudioTrack? = null
        var createdMixer: ChartMixer? = null
        var createdTrackSource: ChartTrackSource? = null
        var bankDeferred: Deferred<ChartSfxSampleBank>? = null
        return try {
            // Decode the bundled FLAC cues into the persistent PCM cache alongside the song
            // download/decode; it is joined only once the track has a usable preroll.
            bankDeferred = CoroutineScope(kotlin.coroutines.coroutineContext).async(Dispatchers.IO) {
                ChartSfxSampleBank.load(appContext, ChartSfxSampleBank.ASSET_RATE)
            }
            createdTrackSource = trackSource
            trackSource.start()
            val ready = withContext(Dispatchers.IO) { trackSource.awaitReady() }
            if (!ready || generation != prepareGeneration) {
                trackSource.close()
                return false
            }
            val bank = bankDeferred.await()
            if (generation != prepareGeneration) {
                trackSource.close()
                return false
            }
            val createdMixerLocal = ChartMixer(trackSource.sampleRate, bank)
            createdMixerLocal.setMusicSource(trackSource)
            createdMixerLocal.musicVolume = musicVolume
            createdMixerLocal.sfxVolume = sfxVolume
            createdMixerLocal.sfxEnabled = sfxEnabled
            val createdTrackLocal = createAudioTrack(sampleRate)
            createdTrack = createdTrackLocal
            createdMixer = createdMixerLocal
            if (generation != prepareGeneration) {
                runCatching { createdTrackLocal.release() }
                createdMixerLocal.release()
                trackSource.close()
                createdTrack = null
                createdMixer = null
                return false
            }
            mixer = createdMixerLocal
            source = trackSource
            sampleBank = bank
            track = createdTrackLocal
            startThread(createdMixerLocal, createdTrackLocal)
            preparedKey = key
            isReady = true
            applyConfigurationToMixer()
            mutableState.value = ChartAudioState.Ready(trackSource.durationMillis)
            Log.i(TAG, "ready in ${SystemClock.uptimeMillis() - startedAt}ms (streaming decode)")
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(TAG, "PCM preparation failed; the chart will play silently", error)
            if (generation == prepareGeneration) {
                releaseInternal()
                mutableState.value = ChartAudioState.Failed(error.message ?: "PCM preparation failed")
            }
            false
        } finally {
            bankDeferred?.cancel()
            if (createdTrack != null && track !== createdTrack) runCatching { createdTrack.release() }
            if (createdMixer != null && mixer !== createdMixer) createdMixer.release()
            if (source !== createdTrackSource) createdTrackSource?.close()
        }
    }

    /** Publishes the chart whose SFX events are baked into the music PCM. */
    fun configure(chart: PreviewChart, durationMs: Double) {
        this.chart = chart
        this.chartDurationMs = durationMs
        applyConfigurationToMixer()
    }

    fun play() {
        if (!isReady) return
        enqueue(Command(Type.PLAY))
    }

    fun pause() {
        if (!isReady) return
        enqueue(Command(Type.PAUSE))
    }

    /** Seeks the unified music+SFX timeline to a chart position. */
    fun seekTo(chartTimeMs: Double, playAfterSeek: Boolean = false) {
        if (!isReady) return
        latestSeekGeneration++
        requestedSeekPositionMs = chartTimeMs.coerceIn(
            0.0,
            if (chartDurationMs > 0) chartDurationMs else Double.MAX_VALUE,
        )
        requestedSeekToken = latestSeekGeneration
        enqueue(
            Command(
                type = Type.SEEK,
                longValue = (requestedSeekPositionMs * sampleRate / 1000).roundToLong(),
                generation = latestSeekGeneration,
                flag = playAfterSeek,
            ),
        )
    }

    /** Live download statistics while the track is still streaming, or null when cached. */
    fun downloadProgress(): TrackDownloadProgress? = source?.downloadProgress

    /** Audible chart position in milliseconds, extrapolated from the last AudioTrack timestamp. */
    fun chartPositionMs(): Double {
        if (!isReady) return 0.0
        if (requestedSeekToken > appliedSeekToken) return requestedSeekPositionMs
        val frame = clock.positionFrameAt(System.nanoTime()).toLong().coerceAtLeast(0L)
        return (frame * 1000.0 / sampleRate).coerceIn(
            0.0,
            if (chartDurationMs > 0) chartDurationMs else Double.MAX_VALUE,
        )
    }

    fun setMusicVolume(value: Float) {
        musicVolume = value.coerceIn(0f, 1f)
    }

    fun setSfxVolume(value: Float) {
        sfxVolume = value.coerceIn(0f, 1f)
    }

    fun setSfxEnabled(enabled: Boolean) {
        sfxEnabled = enabled
    }

    fun setPlaybackSpeed(value: Float) {
        val clamped = value.coerceIn(0.1f, 3f)
        if (clamped == pendingSpeed) return
        pendingSpeed = clamped
        enqueue(Command(Type.SPEED))
    }

    fun stopSfx() {
        enqueue(Command(Type.STOP_VOICES))
    }

    data class EngineStats(
        val eventsDue: Long,
        val eventsMixed: Long,
        val eventsMuted: Long,
        val eventsWithoutSamples: Long,
        val maxVoices: Int,
        val underruns: Int,
        val trackState: Int,
        val speed: Float,
        val starvedBuffers: Long,
    )

    fun stats(): EngineStats {
        val currentMixer = mixer ?: return EngineStats(0, 0, 0, 0, 0, -1, -1, appliedSpeed, 0)
        val stats = currentMixer.stats
        val currentTrack = track
        return EngineStats(
            eventsDue = stats.eventsDue,
            eventsMixed = stats.eventsMixed,
            eventsMuted = stats.eventsMuted,
            eventsWithoutSamples = stats.eventsWithoutSamples,
            maxVoices = stats.maxVoices,
            underruns = runCatching { currentTrack?.underrunCount ?: -1 }.getOrDefault(-1),
            trackState = runCatching { currentTrack?.state ?: -1 }.getOrDefault(-1),
            speed = appliedSpeed,
            starvedBuffers = stats.starvedBuffers,
        )
    }

    fun release() {
        releaseInternal()
    }

    private fun applyConfigurationToMixer() {
        if (!isReady) return
        val current = chart ?: return
        val events = current.sounds
        enqueue(Command(Type.SET_EVENTS, events = events))
    }

    private fun enqueue(command: Command) {
        commands.add(command)
        synchronized(wakeLock) { wakeLock.notifyAll() }
    }

    private fun createAudioTrack(rate: Int): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        require(minBytes > 0) { "AudioTrack min buffer unavailable ($minBytes)" }
        val bufferBytes = maxOf(minBytes, framesPerBuffer * 2 * 2 * 4)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    }

    private fun startThread(mixer: ChartMixer, track: AudioTrack) {
        trackFrameBase = 0L
        speedBase = 0L
        submittedFrames = 0L
        playheadBase = 0L
        appliedSpeed = 1f
        running = true
        clock = ChartAudioClock(sampleRate)
        clock.reset(0.0, System.nanoTime(), playing = false)
        mixThread = Thread({ mixLoop(mixer, track) }, "ChartAudioMix").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun mixLoop(mixer: ChartMixer, track: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val buffer = ShortArray(framesPerBuffer * 2)
        var draining = false
        while (running) {
            drainCommands(mixer, track)
            if (!running) break
            if (!mixPlaying && !mixer.hasTail) {
                if (draining) {
                    // A streaming track drains its queue on stop and resets its playback head.
                    runCatching { track.stop() }
                    trackFrameBase = mixer.currentFrame
                    submittedFrames = 0L
                    speedBase = 0L
                    playheadBase = 0L
                    draining = false
                }
                waitForWork()
                continue
            }
            mixer.musicVolume = musicVolume
            mixer.sfxVolume = sfxVolume
            mixer.sfxEnabled = sfxEnabled
            draining = true
            if (mixPlaying) mixer.render(buffer, framesPerBuffer)
            else mixer.renderTail(buffer, framesPerBuffer)
            var written = 0
            while (written < buffer.size && running) {
                val count = runCatching {
                    track.write(buffer, written, buffer.size - written)
                }.getOrDefault(-1)
                if (count <= 0) break
                written += count
            }
            submittedFrames += written / 2
            if (written < buffer.size && running) {
                writeFailureCount++
                if (writeFailureCount <= 5) {
                    Log.w(
                        TAG,
                        "AudioTrack write incomplete: wrote=$written/${buffer.size} " +
                            "state=${track.state} playState=${track.playState}",
                    )
                }
            } else {
                writeFailureCount = 0
            }
            if (!mixPlaying) {
                trackFrameBase = mixer.currentFrame
                speedBase = submittedFrames
                continue
            }
            timestampCounter++
            if (timestampCounter >= TIMESTAMP_POLL_BUFFERS) {
                timestampCounter = 0
                pollTimestamp(track)
            }
        }
    }

    private fun pollTimestamp(track: AudioTrack) {
        val timestamp = AudioTimestamp()
        if (!runCatching { track.getTimestamp(timestamp) }.getOrDefault(false)) return
        // Some backends (and test shadows) report a timestamp with a zero nanoTime; rejecting it
        // keeps the monotonic clock extrapolating instead of snapping to a huge elapsed time.
        if (timestamp.nanoTime <= 0L) return
        val delta = (timestamp.framePosition - playheadBase) and 0xFFFF_FFFFL
        // Frames already queued at the previous rate still carry its old clock mapping.
        if (delta < speedBase) return
        val frame = trackFrameBase + ((delta - speedBase) * appliedSpeed.toDouble()).roundToLong()
        val mixedFrame = mixer?.currentFrame ?: return
        val tolerance = sampleRate / 2
        if (frame > mixedFrame + tolerance || frame < mixedFrame - tolerance) return
        clock.onTimestamp(frame, timestamp.nanoTime)
    }

    private fun waitForWork() {
        synchronized(wakeLock) { runCatching { wakeLock.wait(20) } }
    }

    private fun drainCommands(mixer: ChartMixer, track: AudioTrack) {
        while (true) {
            val command = commands.poll() ?: return
            when (command.type) {
                Type.PLAY -> {
                    if (!mixPlaying) {
                        runCatching { track.play() }.onFailure {
                            Log.w(TAG, "AudioTrack.play failed", it)
                        }
                        mixPlaying = true
                        isPlaying = true
                        clock.setPlaying(true, System.nanoTime())
                        mixer.restoreAtCurrentFrame()
                        syncPlaybackSpeed(mixer)
                    }
                }
                Type.PAUSE -> {
                    mixer.pause()
                    mixPlaying = false
                    isPlaying = false
                    clock.setPlaying(false, System.nanoTime())
                }
                Type.SEEK -> {
                    if (command.generation != latestSeekGeneration) continue
                    val wasPlaying = mixPlaying
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                    playheadBase = runCatching { track.playbackHeadPosition.toLong() }.getOrDefault(0L)
                    mixer.seekToFrame(command.longValue)
                    if (!wasPlaying && !command.flag) mixer.restoreAtCurrentFrame()
                    trackFrameBase = command.longValue
                    clock.reset(
                        command.longValue.toDouble(),
                        System.nanoTime(),
                        playing = wasPlaying || command.flag,
                    )
                    submittedFrames = 0L
                    speedBase = 0L
                    if (command.flag || wasPlaying) {
                        runCatching { track.play() }
                        mixPlaying = true
                        isPlaying = true
                        syncPlaybackSpeed(mixer)
                    } else {
                        mixPlaying = false
                        isPlaying = false
                    }
                    appliedSeekToken = command.generation
                    Log.i(
                        TAG,
                        "seek applied frame=${command.longValue} playheadBase=$playheadBase playing=$mixPlaying",
                    )
                }
                Type.SPEED -> syncPlaybackSpeed(mixer)
                Type.SET_EVENTS -> command.events?.let(mixer::setEvents)
                Type.STOP_VOICES -> mixer.pause()
            }
        }
    }

    private fun syncPlaybackSpeed(mixer: ChartMixer) {
        val target = pendingSpeed
        if (target == appliedSpeed) return
        trackFrameBase = mixer.currentFrame
        speedBase = submittedFrames
        appliedSpeed = target
        mixer.setSpeed(target.toDouble())
        clock.setSpeed(target, System.nanoTime())
    }

    private fun releaseInternal() {
        running = false
        synchronized(wakeLock) { wakeLock.notifyAll() }
        mixThread?.let { thread -> runCatching { thread.join(1_000) } }
        mixThread = null
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
        mixer?.release()
        mixer = null
        source = null
        sampleBank = null
        commands.clear()
        isReady = false
        isPlaying = false
        mixPlaying = false
        mutableState.value = ChartAudioState.Idle
        preparedKey = null
    }

    private enum class Type { PLAY, PAUSE, SEEK, SPEED, SET_EVENTS, STOP_VOICES }

    private class Command(
        val type: Type,
        val longValue: Long = 0L,
        val events: List<ChartSound>? = null,
        val generation: Long = 0L,
        val flag: Boolean = false,
    )

    private companion object {
        const val FRAMES_PER_BUFFER = 256
        private const val TIMESTAMP_POLL_BUFFERS = 8
        private const val TAG = "PcmChartAudioEngine"
    }
}
