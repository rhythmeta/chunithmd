package org.rhythmeta.chunithmd.ui.chart.audio

/**
 * Reference release envelope (Web Audio `releaseCurve`): progress 0..1 to curve value 0..1.
 * Type 0 is linear; types 1..4 are the reference's shaped curves.
 */
internal fun releaseProgress(type: Int, control: Float, amount: Float): Float {
    val x = control.coerceIn(0f, 1f)
    val a = amount.coerceIn(0f, 2f)
    return when (type) {
        0 -> x
        1 -> if (a > 1) {
            val x2 = x * x
            ((a - 1) * x2 + (2 - a)) * x2
        } else {
            (x * a + (1 - a)) * x
        }
        2 -> if (a > 1) {
            val y = (2 - x) * x
            ((1 - y) * a + y) * y
        } else {
            ((1 - x) * a + 1) * x
        }
        3 -> if (a <= 1) {
            ((3 - (x + x)) * (x * a) + (1 - a)) * x
        } else {
            val k = 8 - a * 6
            val y = if (x <= 0.5f) x else 1 - x
            val z = (k * (0.5f - y) + 2) * (y * y)
            if (x <= 0.5f) z else 1 - z
        }
        else -> if (a <= 1) {
            if (x > 0.5f) (x + x - 3) * (x * a) + a + x else (a + 1 - a * 2 * x) * x
        } else {
            val y = (x - 1) * (x * 4)
            val z = y * a
            val w = y * 0.5f
            if (x <= 0.5f) (y - z - a) * w else 1 - (y - a - z) * w
        }
    }
}

/**
 * Fixed-capacity SFX voice pool aligned with the reference cue player.
 *
 * A voice carries the reference release envelope, optional start delay, loop region and channel
 * group. [prepareGroup] implements the reference group/category limits: either stop every older
 * voice of the group (limit 0) or stop the oldest until fewer than [limit] remain.
 */
internal class VoicePool(
    private val maxVoices: Int,
    private val reserve: Int,
    private val evictFadeFrames: Int,
) {
    private val capacity = maxVoices + reserve
    private val samples = arrayOfNulls<ShortArray>(capacity)
    private val sampleChannels = IntArray(capacity)
    private val sampleLoopStart = IntArray(capacity)
    private val sampleLoopEnd = IntArray(capacity)
    private val samplePosition = IntArray(capacity)
    private val startFrame = LongArray(capacity)
    private val sequence = LongArray(capacity)
    private val endFrame = LongArray(capacity)
    private val looping = BooleanArray(capacity)
    private val delayFrames = IntArray(capacity)
    private val group = IntArray(capacity) { -1 }
    private val releaseFrames = IntArray(capacity)
    private val releaseCurve = IntArray(capacity)
    private val releaseAmount = FloatArray(capacity) { 1f }
    private val fadeLeft = IntArray(capacity)
    private val fadeTotal = IntArray(capacity)
    private val fadeDelay = IntArray(capacity)
    private val fadeCurve = IntArray(capacity)
    private val fadeAmount = FloatArray(capacity) { 1f }
    private val active = BooleanArray(capacity)
    private val bufferOffset = IntArray(capacity)

    private var activeCount = 0
    private var nextSequence = 0L
    private var evictionCount = 0
    private var hardStopCount = 0
    private var peakVoices = 0

    val audibleVoices: Int get() = activeCount
    val evictions: Int get() = evictionCount
    val hardStops: Int get() = hardStopCount
    val peak: Int get() = peakVoices

    fun start(
        sample: SfxSample,
        frame: Long,
        offsetInBuffer: Int,
        isLooping: Boolean,
        stopFrame: Long,
        releaseFrames: Int,
        releaseCurve: Int = 0,
        releaseAmount: Float = 1f,
        delayFrames: Int = 0,
        groupId: Int = -1,
        startSampleFrame: Int = 0,
    ): Boolean {
        if (activeCount >= maxVoices) evictOldestActive(offsetInBuffer)
        var slot = freeSlot()
        if (slot < 0) {
            val evicted = evictOldestActive(offsetInBuffer)
            if (evicted) slot = freeSlot()
        }
        if (slot < 0) {
            hardStopOldestFading()
            slot = freeSlot()
        }
        if (slot < 0) {
            hardStopOldestActive()
            slot = freeSlot()
        }
        if (slot < 0) return false

        val channels = sample.channels.coerceIn(1, 2)
        val frameCount = sample.samples.size / channels
        val hasLoop = isLooping && sample.loopEndFrame > sample.loopStartFrame
        val loopStart = if (hasLoop) sample.loopStartFrame.coerceIn(0, frameCount) else 0
        val loopEnd = if (hasLoop) sample.loopEndFrame.coerceIn(loopStart + 1, frameCount) else frameCount
        var position = startSampleFrame.coerceAtLeast(0)
        if (hasLoop && position >= loopEnd) {
            position = loopStart + ((position - loopStart) % (loopEnd - loopStart))
        }
        if (!hasLoop && position >= frameCount) return false

        samples[slot] = sample.samples
        sampleChannels[slot] = channels
        sampleLoopStart[slot] = loopStart * channels
        sampleLoopEnd[slot] = loopEnd * channels
        samplePosition[slot] = position * channels
        startFrame[slot] = frame
        sequence[slot] = nextSequence++
        endFrame[slot] = stopFrame
        looping[slot] = isLooping
        this.delayFrames[slot] = delayFrames.coerceAtLeast(0)
        group[slot] = groupId
        this.releaseFrames[slot] = releaseFrames.coerceAtLeast(1)
        this.releaseCurve[slot] = releaseCurve
        this.releaseAmount[slot] = releaseAmount
        fadeLeft[slot] = 0
        fadeTotal[slot] = 0
        fadeDelay[slot] = 0
        bufferOffset[slot] = offsetInBuffer
        active[slot] = true
        activeCount++
        if (activeCount > peakVoices) peakVoices = activeCount
        return true
    }

    /**
     * Enforces a cue group before starting a new voice. With [limit] 0 every non-releasing voice
     * in the group is stopped; otherwise the oldest are stopped until fewer than [limit] remain.
     */
    fun prepareGroup(groupId: Int, limit: Int, delaySamples: Int) {
        if (groupId < 0) return
        while (true) {
            var count = 0
            var oldest = -1
            for (index in 0 until capacity) {
                if (!active[index] || group[index] != groupId) continue
                count++
                if (oldest < 0 || sequence[index] < sequence[oldest]) oldest = index
            }
            if (count == 0) return
            if (limit > 0 && count < limit) return
            stopVoice(oldest, delaySamples)
        }
    }

    private fun stopVoice(index: Int, delaySamples: Int) {
        if (!active[index]) return
        if (fadeTotal[index] != 0) return
        beginFade(index, releaseFrames[index], delaySamples, releaseCurve[index], releaseAmount[index])
    }

    private fun beginFade(index: Int, frames: Int, delaySamples: Int, curve: Int, amount: Float) {
        if (!active[index]) return
        if (frames <= 0) {
            hardStop(index)
            return
        }
        fadeTotal[index] = frames
        fadeLeft[index] = frames
        fadeDelay[index] = delaySamples.coerceAtLeast(0)
        fadeCurve[index] = curve
        fadeAmount[index] = amount
        group[index] = -1
    }

    /** Starts release envelopes for voices whose scheduled stop frame falls inside this buffer. */
    fun updateEnds(bufferStartFrame: Long, frames: Int) {
        val bufferEnd = bufferStartFrame + frames
        for (index in 0 until capacity) {
            if (!active[index]) continue
            val end = endFrame[index]
            if (end < 0L || end >= bufferEnd || fadeTotal[index] != 0) continue
            val delay = (end - bufferStartFrame).coerceAtLeast(0L).toInt()
            beginFade(index, releaseFrames[index], delay, releaseCurve[index], releaseAmount[index])
        }
    }

    fun stopAll() {
        for (index in 0 until capacity) {
            active[index] = false
            samples[index] = null
            fadeLeft[index] = 0
            fadeTotal[index] = 0
            fadeDelay[index] = 0
            delayFrames[index] = 0
            group[index] = -1
            bufferOffset[index] = 0
        }
        activeCount = 0
    }

    fun render(
        mix: FloatArray,
        frames: Int,
        bufferStartFrame: Long,
        volume: Float,
        voiceBaseGain: Float,
    ) {
        for (index in 0 until capacity) {
            if (!active[index]) continue
            val sample = samples[index] ?: continue
            val channels = sampleChannels[index]
            val gain = voiceBaseGain * volume
            var position = samplePosition[index]
            var sampleIndex = bufferOffset[index].coerceIn(0, frames)
            bufferOffset[index] = 0
            if (delayFrames[index] > 0) {
                val skip = minOf(delayFrames[index], frames - sampleIndex)
                delayFrames[index] -= skip
                sampleIndex += skip
                if (sampleIndex >= frames) continue
            }
            val loopStart = sampleLoopStart[index]
            val loopEnd = sampleLoopEnd[index]
            while (sampleIndex < frames) {
                var envelope = 1f
                if (fadeTotal[index] > 0) {
                    if (fadeDelay[index] > 0) {
                        fadeDelay[index]--
                    } else {
                        val denominator = (fadeTotal[index] - 1).coerceAtLeast(1)
                        val elapsed = fadeTotal[index] - fadeLeft[index]
                        envelope = 1f - releaseProgress(
                            fadeCurve[index],
                            elapsed.toFloat() / denominator,
                            fadeAmount[index],
                        )
                        fadeLeft[index]--
                    }
                }
                val scale = gain * envelope / 32768f
                val left = sample[position]
                val right = if (channels == 2) sample[position + 1] else left
                mix[sampleIndex * 2] += left * scale
                mix[sampleIndex * 2 + 1] += right * scale
                if (fadeTotal[index] > 0 && fadeDelay[index] == 0 && fadeLeft[index] <= 0) {
                    deactivate(index)
                    break
                }
                position += channels
                if (looping[index]) {
                    if (position >= loopEnd) {
                        val span = (loopEnd - loopStart).coerceAtLeast(channels)
                        position = loopStart + ((position - loopStart) % span)
                    }
                } else if (position >= sample.size) {
                    deactivate(index)
                    break
                }
                sampleIndex++
            }
            if (active[index]) samplePosition[index] = position
        }
    }

    private fun deactivate(index: Int) {
        if (!active[index]) return
        active[index] = false
        samples[index] = null
        fadeLeft[index] = 0
        fadeTotal[index] = 0
        fadeDelay[index] = 0
        delayFrames[index] = 0
        group[index] = -1
        bufferOffset[index] = 0
        activeCount--
    }

    private fun freeSlot(): Int {
        for (index in 0 until capacity) if (!active[index]) return index
        return -1
    }

    private fun evictOldestActive(delaySamples: Int = 0): Boolean {
        var oldest = -1
        for (index in 0 until capacity) {
            if (!active[index] || fadeTotal[index] != 0) continue
            if (oldest < 0 || sequence[index] < sequence[oldest]) oldest = index
        }
        if (oldest < 0) return false
        beginFade(oldest, evictFadeFrames, delaySamples, 0, 1f)
        evictionCount++
        return true
    }

    private fun hardStopOldestFading() {
        var oldest = -1
        for (index in 0 until capacity) {
            if (!active[index] || fadeTotal[index] == 0) continue
            if (oldest < 0 || sequence[index] < sequence[oldest]) oldest = index
        }
        if (oldest >= 0) {
            hardStopCount++
            deactivate(oldest)
        }
    }

    private fun hardStopOldestActive() {
        var oldest = -1
        for (index in 0 until capacity) {
            if (!active[index]) continue
            if (oldest < 0 || sequence[index] < sequence[oldest]) oldest = index
        }
        if (oldest >= 0) {
            hardStopCount++
            deactivate(oldest)
        }
    }

    private fun hardStop(index: Int) {
        hardStopCount++
        deactivate(index)
    }
}
