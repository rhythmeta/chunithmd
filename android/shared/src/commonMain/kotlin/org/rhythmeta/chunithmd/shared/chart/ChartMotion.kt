package org.rhythmeta.chunithmd.shared.chart

import kotlin.math.max
import kotlin.math.min

internal inline fun <T> List<T>.firstAfter(ms: Float, time: (T) -> Float): Int {
    var low = 0
    var high = size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (time(this[mid]) <= ms) low = mid + 1 else high = mid
    }
    return low
}

// C2S ticks are 1/96 beat. Keep the rounded beat duration and the accumulated
// time at each BPM change separate, including in long songs with fractional BPM.
internal class Timeline(lines: List<C2sRow>) {
    private data class Tempo(val tick: Int, val bpm: Float, val time: Float) {
        fun at(target: Int): Float {
            val beats = (target - tick) * (1f / 96f)
            return time + beats * 60000f / bpm
        }
    }
    private data class Span(val start: Float, val end: Float, val value: Float) {
        var latestEnd = end
    }

    // Ends need not be sorted. A prefix maximum lets us skip only fully expired
    // ranges, preserving the original order of overlapping changes.
    private fun MutableList<Span>.indexSpans() {
        sortBy { it.start }
        for (i in 1 until size) this[i].latestEnd = max(this[i - 1].latestEnd, this[i].end)
    }

    private fun List<Span>.firstCandidate(ms: Float): Int =
        if (isEmpty() || ms < first().latestEnd) 0 else firstAfter(ms) { it.latestEnd }

    private val tempos = mutableListOf<Tempo>()
    private val meters = mutableMapOf(0 to 384)
    // Some charts end their meter list with a zero numerator/denominator (e.g. Melodiniq
    // MASTER's "MET 144 0 4 0"). The reference engine treats it as a terminator: one final
    // measure line is kept at that tick and no further meter-based lines are generated.
    private var meterTerminatorTick: Int? = null
    private val layers = mutableMapOf<Int, MutableList<Span>>()
    private val scrolls = mutableListOf<Span>()

    init {
        for (row in lines.filter { it.name == "BPM" }.sortedBy { it.tick }) {
            val tick = row.tick
            val bpm = row[3].toFloat()
            require(bpm.isFinite() && bpm > 0)
            tempos.add(Tempo(tick, bpm, tempos.lastOrNull()?.at(tick) ?: 0f))
        }
        require(tempos.firstOrNull()?.tick == 0)
        for (row in lines) {
            when (row.name) {
                "MET" -> {
                    if (row.int(3) <= 0 || row.int(4) <= 0) {
                        val tick = row.tick
                        val current = meterTerminatorTick
                        if (current == null || tick < current) meterTerminatorTick = tick
                        continue
                    }
                    meters[row.tick] = (384 * row.int(4) / row.int(3)).coerceAtLeast(1)
                }
                "SFL", "SLP", "STP", "DCM" -> {
                    val from = row.tick
                    val to = from + row.duration(3)
                    val value = if (row.name == "STP") 0f else row[4].toFloat()
                    require(from <= to && value.isFinite())
                    val span = Span(timeAt(from), timeAt(to), value)
                    if (row.name == "DCM") {
                        if (value != 0f) scrolls.add(span)
                    } else {
                        val key = if (row.name == "SLP") row.int(5) else 0
                        layers.getOrPut(key) { mutableListOf() }.add(span)
                    }
                }
            }
        }
        for (spans in layers.values) spans.indexSpans()
        scrolls.indexSpans()
    }

    // A future event can be closer than its audio timestamp implies. Bound the
    // maximum delay by the sum of slowdowns on the slowest channel, even for
    // overlapping stops. Negative scroll disables culling for this chart.
    val delayBound = layers.values.maxOfOrNull { spans ->
        spans.fold(0f) { sum, span -> sum + max(0f, 1f - span.value) * (span.end - span.start) }
    } ?: 0f
    val minimumScroll = min(1f, scrolls.minOfOrNull { it.value } ?: 1f)

    fun judgmentInterval(tick: Int): Int {
        val index = tempos.binarySearchBy(tick) { it.tick }
        var bpm = tempos[if (index >= 0) index else (-index - 2).coerceAtLeast(0)].bpm
        var interval = 384
        while (bpm < 960f && interval > 1) {
            bpm *= 2
            interval /= 2
        }
        return interval
    }

    fun timeAt(tick: Int): Float {
        val index = tempos.binarySearchBy(tick) { it.tick }
        return tempos[if (index >= 0) index else (-index - 2).coerceAtLeast(0)].at(tick)
    }

    // Rebase the integral at the presentation time. Subtracting two accumulated
    // distances here loses precision near the judgement line.
    fun adjust(now: Float, target: Float, layer: Int): Float {
        val spans = layers[layer] ?: return target
        if (target <= now) return target
        var result = target
        for (i in spans.firstCandidate(now) until spans.size) {
            val span = spans[i]
            if (span.start >= target) break
            if (span.end <= now) continue
            val overlap = min(target, span.end) - max(now, span.start)
            result += overlap * (span.value - 1f)
        }
        return result
    }

    fun scrollAt(ms: Float): Float {
        val query = ms + 1f
        for (i in scrolls.firstCandidate(query) until scrolls.size) {
            val span = scrolls[i]
            if (span.start > query) break
            if (query < span.end) return span.value
        }
        return 1f
    }

    fun bpmAt(ms: Double): Double {
        val index = tempos.binarySearchBy(ms) { it.time.toDouble() }
        return tempos[if (index >= 0) index else (-index - 2).coerceAtLeast(0)].bpm.toDouble()
    }

    fun measureLength(tick: Int) = meters.getValue(meters.keys.filter { it <= tick }.max())

    fun measureTicks(duration: Int): List<Int> = buildList {
        val stop = meterTerminatorTick
        val changes = meters.keys.filter { stop == null || it < stop }.sorted()
        for ((i, start) in changes.withIndex()) {
            val next = changes.getOrNull(i + 1) ?: Int.MAX_VALUE
            val end = if (stop != null) minOf(next, stop) else next
            var tick = start
            while (tick < end && size < 4096) {
                val ms = timeAt(tick)
                if (ms > duration) return@buildList
                add(tick)
                tick += meters.getValue(start)
            }
            if (stop != null && next >= stop) break
        }
        if (stop != null && size < 4096) {
            val ms = timeAt(stop)
            if (ms <= duration) add(stop)
        }
    }
}

/** Reusable per-renderer evaluation of note positions, in world coordinates. */
class ChartMotion internal constructor(private val timeline: Timeline) {
    companion object {
        const val JUDGE = -65f
        const val FAR = -550f
        const val DEFAULT_ROW = 28
        const val LAST_ROW = 61

        fun speedLabel(row: Int): String = when (row) {
            LAST_ROW -> "SONIC"
            in 57..60 -> (row - 41).toString()
            else -> (1f + row * .25f).toString().removeSuffix(".0")
        }
    }

    private var frames = 0f
    private var fieldFrames = 0f
    private var speed = 0f

    fun seek(ms: Float, row: Int, scale: Float = 1f) {
        require(row in 0..LAST_ROW)
        fieldFrames = (ms.toDouble() * .06).toFloat()
        frames = max(1f, fieldFrames)
        speed = scale * when (row) {
            LAST_ROW -> 60f
            in 57..60 -> (row - 50) * 2f
            else -> (row + 4) / 5f
        }
    }

    // AIR ribbons continue past the judgment line until the near clip plane.
    fun lookBehindMs() = (50f - JUDGE) / (.09f * speed) + 9f

    fun lookAheadMs(): Float {
        if (timeline.minimumScroll <= 0f) return Float.POSITIVE_INFINITY
        // Extra two frames cover the start-of-chart clamp and float rounding.
        return (JUDGE - FAR) / (.09f * speed * timeline.minimumScroll) + timeline.delayBound + 34f
    }

    fun depth(point: ChartPoint, kind: NoteKind): Float {
        val target = point.ms * .06f * (1000f / 60f)
        val adjusted = timeline.adjust(frames * (1000f / 60f), target, point.layer)
        val delta = if (kind == NoteKind.Flick || kind == NoteKind.Mine)
            (adjusted.toDouble() * .06f - frames).toFloat()
        else adjusted * .06f - frames
        val factor = if (delta > 0f) timeline.scrollAt((frames + delta) * (1000f / 60f)) else 1f
        return JUDGE - 1.5f * delta * speed * factor
    }

    // The field is sampled at music time even before the first visible note frame.
    fun barDepth(ms: Float): Float {
        val now = fieldFrames * (1000f / 60f)
        val delta = (timeline.adjust(now, ms, 0) - now) * .06f
        return JUDGE - 1.5f * delta * speed
    }
}
