package org.rhythmeta.chunithmd.ui.chart.audio

import kotlin.math.ceil
import org.rhythmeta.chunithmd.shared.chart.ChartSound

// Web Audio interpolates a 64-point curve. Only PCM 5 uses the quadratic release.
internal fun releaseGain(progress: Float, curved: Boolean): Float {
    val x = progress.coerceIn(0f, 1f)
    if (!curved) return 1f - x
    val at = x * 63
    val i = at.toInt().coerceAtMost(62)
    val a = (63 - i) / 63f
    val b = (62 - i) / 63f
    return a * a + (b * b - a * a) * (at - i)
}

/** Cue arbitration has already happened in KMP. A releasing sample never steals another voice. */
internal class VoicePool {
    private class Voice {
        lateinit var sample: SfxSample
        var loop = false
        var position = 0
        var start = 0
        var fraction = 0f
        var untilRelease = 0.0
        var release = 0
        var curved = false
    }

    private val slots = ArrayList<Voice>(96).apply { repeat(96) { add(Voice()) } }
    var count = 0
        private set

    fun clear() { count = 0 }

    fun cut() {
        for (i in 0 until count) {
            val v = slots[i]
            if (v.untilRelease <= 0) continue
            v.untilRelease = 0.0
            v.release = 480 // 10 ms on transport changes
            v.curved = false
        }
    }

    fun start(event: ChartSound, sample: SfxSample, offset: Double, stop: Double): Boolean {
        val frames = sample.samples.size / sample.channels
        if (frames == 0) return false
        val loop = event.kind.looping
        val end = if (loop && sample.loopEndFrame > sample.loopStartFrame) sample.loopEndFrame else frames
        // The first output frame at or after the onset can be partway through sample 0.
        val first = ceil(offset).coerceAtLeast(0.0)
        val elapsed = first - offset
        var pos = elapsed.toLong()
        if (pos >= end) {
            if (!loop) return false
            pos = sample.loopStartFrame + (pos - sample.loopStartFrame) % (end - sample.loopStartFrame)
        }
        if (count == slots.size) slots.add(Voice())
        val v = slots[count++]
        v.sample = sample
        v.loop = loop
        v.position = pos.toInt()
        v.start = first.toInt()
        v.fraction = (elapsed - elapsed.toLong()).toFloat()
        v.untilRelease = stop - v.start
        v.release = event.kind.releaseFrames
        v.curved = event.kind.curved
        return true
    }

    fun render(mix: FloatArray, frames: Int) {
        var kept = 0
        for (i in 0 until count) {
            val v = slots[i]
            val sample = v.sample
            val data = sample.samples
            val channels = sample.channels
            val end = if (v.loop && sample.loopEndFrame > sample.loopStartFrame)
                sample.loopEndFrame else data.size / channels
            var pos = v.position
            var remaining = v.untilRelease
            var frame = v.start
            while (frame < frames && pos < end && remaining > -v.release) {
                val gain = if (remaining > 0) 1f else releaseGain(-remaining.toFloat() / v.release, v.curved)
                val index = pos * channels
                val next = when {
                    pos + 1 < end -> index + channels
                    v.loop -> sample.loopStartFrame * channels
                    else -> index
                }
                val left = data[index].toInt()
                val right = data[index + channels - 1].toInt()
                mix[frame * 2] += (left + (data[next] - left) * v.fraction) * gain
                mix[frame * 2 + 1] += (right + (data[next + channels - 1] - right) * v.fraction) * gain
                remaining--
                frame++
                pos++
                if (pos == end && v.loop) pos = sample.loopStartFrame
            }
            if (pos == end || remaining <= -v.release) continue
            v.start = 0
            v.position = pos
            v.untilRelease = remaining
            slots[i] = slots[kept]
            slots[kept++] = v
        }
        count = kept
    }
}
