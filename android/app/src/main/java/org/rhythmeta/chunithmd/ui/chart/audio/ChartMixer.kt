package org.rhythmeta.chunithmd.ui.chart.audio

import kotlin.math.abs

/**
 * Pure, sample-accurate mixer for one decoded music stream plus the chart's SFX voices.
 *
 * The gain staging follows the reference Web Audio graph: every cue voice is summed at its full
 * `PLAYER_GAIN = 1` (times the SFX master volume) with no normalization by the number of sounding
 * voices, and the final mix is hard-clipped to full scale at the output instead of being compressed
 * by a soft limiter. Release envelopes, channel groups, loop regions and combo-delay variants come
 * from the reference cue table, so dense sections keep the reference balance and decay.
 */
class ChartMixer(
    private val sampleRate: Int,
    private val bank: SfxSampleBank,
    maxVoices: Int = DEFAULT_MAX_VOICES,
    reserve: Int = DEFAULT_FADE_RESERVE,
    evictFadeMs: Double = DEFAULT_EVICT_FADE_MS,
    maxFramesPerBuffer: Int = DEFAULT_MAX_FRAMES_PER_BUFFER,
) {
    private val voicePool = VoicePool(
        maxVoices = maxVoices.coerceAtLeast(1),
        reserve = reserve.coerceAtLeast(2),
        evictFadeFrames = (evictFadeMs * sampleRate / 1000.0).toInt().coerceAtLeast(1),
    )
    private val maxFrames = maxFramesPerBuffer.coerceAtLeast(64)
    private val musicBuffer = ShortArray(maxFrames * 2)
    private val mixBuffer = FloatArray(maxFrames * 2)

    private var musicSource: PcmFrameSource? = null
    private var events: List<ChartMixEvent> = emptyList()
    private var eventCursor = 0

    var currentFrame: Long = 0L
        private set

    var musicVolume: Float = 1f
    var sfxVolume: Float = 1f
    var sfxEnabled: Boolean = true

    val stats = Stats()

    class Stats {
        var eventsDue: Long = 0
        var eventsMixed: Long = 0
        var eventsMuted: Long = 0
        var eventsWithoutSamples: Long = 0
        var maxFrameError: Int = 0
        var maxVoices: Int = 0
        var voiceEvictions: Long = 0
        var voiceHardStops: Long = 0
        var starvedBuffers: Long = 0
    }

    fun setMusicSource(source: PcmFrameSource?) {
        musicSource = source
    }

    fun setEvents(newEvents: List<ChartMixEvent>) {
        events = newEvents.sortedBy { it.frame }
        reanchorCursor()
        restoreLoops()
    }

    fun seekToFrame(frame: Long) {
        currentFrame = frame.coerceAtLeast(0L)
        voicePool.stopAll()
        reanchorCursor()
        restoreLoops()
    }

    fun stopAllVoices() {
        voicePool.stopAll()
    }

    /** Re-anchors after a pause: restores a sustained loop covering the current frame. */
    fun restoreAtCurrentFrame() {
        restoreLoops()
    }

    /** Renders [frames] stereo frames into [out] and advances the timeline. */
    fun render(out: ShortArray, frames: Int): Long {
        require(frames in 1..maxFrames) { "frames=$frames outside 1..$maxFrames" }
        require(out.size >= frames * 2) { "output buffer too small" }
        val bufferStart = currentFrame

        mixBuffer.fill(0f, 0, frames * 2)
        voicePool.updateEnds(bufferStart, frames)
        triggerEvents(bufferStart, frames)

        // Reference cue voices are summed at full gain: no 1/sqrt(voices) normalization.
        voicePool.render(mixBuffer, frames, bufferStart, sfxVolume, voiceBaseGain = 1f)
        addMusic(bufferStart, frames)
        writeOutput(out, frames)

        currentFrame += frames
        if (voicePool.audibleVoices > stats.maxVoices) stats.maxVoices = voicePool.audibleVoices
        stats.voiceEvictions = voicePool.evictions.toLong()
        stats.voiceHardStops = voicePool.hardStops.toLong()
        return bufferStart
    }

    fun release() {
        voicePool.stopAll()
        musicSource?.close()
        musicSource = null
    }

    private fun triggerEvents(bufferStart: Long, frames: Int) {
        val bufferEnd = bufferStart + frames
        while (eventCursor < events.size && events[eventCursor].frame < bufferEnd) {
            val event = events[eventCursor]
            eventCursor++
            stats.eventsDue++
            if (!sfxEnabled) {
                stats.eventsMuted++
                continue
            }
            val offset = (event.frame - bufferStart).coerceIn(0L, (frames - 1).toLong()).toInt()
            val error = (bufferStart + offset) - event.frame
            if (abs(error) > abs(stats.maxFrameError)) stats.maxFrameError = error.toInt()

            // Reference cue groups: stop older members before any voice of this cue starts.
            val groups = LinkedHashMap<Int, Int>()
            for (kindIndex in event.kinds) {
                val kind = ChartSfxKind.entries.getOrNull(kindIndex) ?: continue
                if (kind.group >= 0) groups.putIfAbsent(kind.group, kind.groupLimit)
            }
            for ((groupId, limit) in groups) voicePool.prepareGroup(groupId, limit, offset)

            var started = false
            for (index in event.kinds.indices) {
                val kind = ChartSfxKind.entries.getOrNull(event.kinds[index]) ?: continue
                val sample = bank.sample(kind) ?: run {
                    stats.eventsWithoutSamples++
                    continue
                }
                val end = event.ends.getOrElse(index) { -1L }
                val delayFrames = event.delaysMs.getOrElse(index) { 0 } * sampleRate / 1000
                // Reference: a cue whose stop lands before its (possibly delayed) onset is skipped.
                if (end >= 0L && event.frame + delayFrames >= end) continue
                val releaseFrames = maxOf(kind.releaseMs, MIN_RELEASE_MS) * sampleRate / 1000
                started = voicePool.start(
                    sample = sample,
                    frame = event.frame,
                    offsetInBuffer = offset,
                    isLooping = kind.looping,
                    stopFrame = end,
                    releaseFrames = releaseFrames,
                    releaseCurve = kind.releaseCurve,
                    releaseAmount = kind.releaseAmount,
                    delayFrames = delayFrames,
                    groupId = kind.group,
                ) || started
            }
            if (started) stats.eventsMixed++
        }
    }

    private fun addMusic(bufferStart: Long, frames: Int) {
        val source = musicSource ?: return
        val read = source.readFrames(bufferStart, musicBuffer, 0, frames)
        if (read <= 0) {
            if (!source.isComplete) stats.starvedBuffers++
            return
        }
        val volume = musicVolume
        if (volume == 0f) return
        var index = 0
        while (index < read * 2) {
            mixBuffer[index] += musicBuffer[index] / 32768f * volume
            index++
        }
    }

    private fun writeOutput(out: ShortArray, frames: Int) {
        var index = 0
        while (index < frames * 2) {
            // The reference graph clips at the destination; do not compress with a soft limiter.
            val value = mixBuffer[index].coerceIn(-1f, 1f)
            out[index] = (value * 32768f).toInt().coerceIn(-32768, 32767).toShort()
            index++
        }
    }

    private fun reanchorCursor() {
        eventCursor = lowerBound(currentFrame)
    }

    /** Restores sustained loops when play resumes or a seek lands inside them. */
    private fun restoreLoops() {
        for (event in events) {
            // An event exactly at the current frame is triggered normally by the cursor; only
            // loops whose onset is already behind the playhead need restoring.
            if (event.frame >= currentFrame) break
            for (index in event.kinds.indices) {
                val kind = ChartSfxKind.entries.getOrNull(event.kinds[index]) ?: continue
                val end = event.ends.getOrElse(index) { -1L }
                if (!kind.looping || end <= currentFrame) continue
                val sample = bank.sample(kind) ?: continue
                val channels = sample.channels.coerceIn(1, 2)
                val frames = sample.samples.size / channels
                val elapsed = (currentFrame - event.frame).toInt()
                val hasLoop = sample.loopEndFrame > sample.loopStartFrame
                val offset = if (hasLoop) {
                    val start = sample.loopStartFrame
                    val endFrame = sample.loopEndFrame.coerceAtMost(frames)
                    if (elapsed < endFrame) elapsed else start + ((elapsed - start) % (endFrame - start).coerceAtLeast(1))
                } else {
                    elapsed % frames.coerceAtLeast(1)
                }
                val releaseFrames = maxOf(kind.releaseMs, MIN_RELEASE_MS) * sampleRate / 1000
                voicePool.start(
                    sample = sample,
                    frame = currentFrame,
                    offsetInBuffer = 0,
                    isLooping = true,
                    stopFrame = end,
                    releaseFrames = releaseFrames,
                    releaseCurve = kind.releaseCurve,
                    releaseAmount = kind.releaseAmount,
                    delayFrames = 0,
                    groupId = -1,
                    startSampleFrame = offset,
                )
            }
        }
    }

    private fun lowerBound(frame: Long): Int {
        var low = 0
        var high = events.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (events[mid].frame < frame) low = mid + 1 else high = mid
        }
        return low
    }

    companion object {
        const val DEFAULT_MAX_VOICES = 64
        const val DEFAULT_FADE_RESERVE = 16
        const val DEFAULT_EVICT_FADE_MS = 8.0
        const val DEFAULT_MAX_FRAMES_PER_BUFFER = 2048
        private const val MIN_RELEASE_MS = 5
    }
}
