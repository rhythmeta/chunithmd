package org.rhythmeta.chunithmd.ui.chart.audio

import kotlin.math.roundToLong
import org.rhythmeta.chunithmd.shared.chart.NoteKind
import org.rhythmeta.chunithmd.shared.chart.PreviewChart

/**
 * One judgment converted to mixer frames. [ends], [delaysMs] and [kinds] are parallel:
 * - [ends] -1 lets the cue play/release naturally; otherwise the cue is stopped at that frame
 *   using its reference release envelope (looping cues keep wrapping during the release).
 * - [delaysMs] is the reference combo-delay (0/10/20/30 ms for chorded hold/slide/air loops).
 */
class ChartMixEvent(
    val frame: Long,
    val kinds: IntArray,
    val ends: LongArray,
    val delaysMs: IntArray = IntArray(kinds.size),
) {
    fun hasLoopingVoice(): Boolean = kinds.indices.any { ends[it] >= 0L && ChartSfxKind.entries[kinds[it]].looping }
}

/** Builds the immutable, frame-addressed SFX list for the PCM mixer. */
object ChartMixEvents {
    fun frameForMs(ms: Double, sampleRate: Int): Long =
        (ms * sampleRate / 1000.0).roundToLong().coerceAtLeast(0L)

    fun build(chart: PreviewChart, sampleRate: Int): List<ChartMixEvent> {
        val result = ArrayList<ChartMixEvent>()
        val comboState = HashMap<ChartSfxKind, Pair<Int, Double>>()
        val tapStopMs = 50L

        fun nextDelay(kind: ChartSfxKind, startMs: Double): Int {
            val table = kind.comboDelaysMs ?: return 0
            val previous = comboState[kind]
            // Reference pickComboTrack: variants cycle only while starts stay within 30 ms;
            // a longer gap restarts the pick at variant 0.
            val index = if (previous == null || startMs - previous.second > COMBO_RESET_MS) {
                0
            } else {
                (previous.first + 1) % table.size
            }
            comboState[kind] = index to startMs
            return table[index]
        }

        for (hit in chart.judgments) {
            if (hit.sustain) continue
            val note = hit.note
            val startMs = hit.point.ms.toDouble()
            val startFrame = frameForMs(startMs, sampleRate)
            val endFrame = frameForMs(note.points.last().ms.toDouble(), sampleRate)
            val kinds = ArrayList<ChartSfxKind>(4)
            val ends = ArrayList<Long>(4)
            val delays = ArrayList<Int>(4)
            fun add(kind: ChartSfxKind, end: Long = -1L) {
                kinds += kind
                ends += end
                delays += nextDelay(kind, startMs)
            }
            when (note.kind) {
                NoteKind.Mine -> Unit
                NoteKind.Air -> if (note.direction.startsWith("down")) {
                    add(ChartSfxKind.AirDown)
                } else {
                    add(ChartSfxKind.AirUpA)
                    add(ChartSfxKind.AirUpB)
                    add(ChartSfxKind.AirUpC)
                }
                NoteKind.AirHold, NoteKind.AirSlide -> if (hit.head) {
                    add(ChartSfxKind.AirStart)
                    add(ChartSfxKind.AirLoop, endFrame)
                } else {
                    add(ChartSfxKind.AirHit)
                }
                NoteKind.Crush -> {
                    add(ChartSfxKind.CrushA)
                    add(ChartSfxKind.CrushB)
                }
                NoteKind.Hold, NoteKind.Slide -> if (hit.head) {
                    if (note.ex) add(ChartSfxKind.Ex)
                    add(if (note.kind == NoteKind.Hold) ChartSfxKind.HoldLoop else ChartSfxKind.SlideLoop, endFrame)
                    add(ChartSfxKind.Hit, endFrame)
                } else if (hit.point === note.points.last()) {
                    add(ChartSfxKind.SlideEndA)
                    add(ChartSfxKind.SlideEndB)
                }
                NoteKind.Tap, NoteKind.Flick -> {
                    if (note.ex) add(ChartSfxKind.Ex)
                    // Reference cue 60 starts children 54 (pcm4) and 57 (pcm5) and stops both
                    // after 50 ms; each child then runs its own 500 ms release envelope.
                    val stop = startFrame + sampleRate * tapStopMs / 1000L
                    add(ChartSfxKind.Hit, stop)
                    add(ChartSfxKind.HitEcho, stop)
                    if (note.kind == NoteKind.Flick) add(ChartSfxKind.Flick)
                }
            }
            if (kinds.isNotEmpty()) {
                result += ChartMixEvent(
                    frame = startFrame,
                    kinds = IntArray(kinds.size) { kinds[it].ordinal },
                    ends = LongArray(ends.size) { ends[it] },
                    delaysMs = IntArray(delays.size) { delays[it] },
                )
            }
        }
        return result
    }

    /** Reference SfxCombo.reset: 30 ms. */
    private const val COMBO_RESET_MS = 30.0
}
