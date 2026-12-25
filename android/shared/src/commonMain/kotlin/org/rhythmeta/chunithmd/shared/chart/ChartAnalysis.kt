package org.rhythmeta.chunithmd.shared.chart

enum class RhythmStepKind { TAP, HOLD, SLIDE, AIR, FLICK }
enum class RhythmLane(val kind: RhythmStepKind) {
    HOLD(RhythmStepKind.HOLD), SLIDE(RhythmStepKind.SLIDE),
    AIR_HOLD(RhythmStepKind.AIR), AIR_SLIDE(RhythmStepKind.AIR), ACTION(RhythmStepKind.AIR),
}

/** Solid until dashMs, then dashed until endMs. All times are chart milliseconds. */
data class RhythmLine(val lane: RhythmLane, val startMs: Double, val dashMs: Double, val endMs: Double)


data class RhythmStep(
    val timeMs: Double,
    val divisor: Double,
    val kind: RhythmStepKind,
    val noteCount: Int,
)

class DensityBucket internal constructor(val startMs: Double, private val counts: IntArray) {
    val total = counts.sum()
    val tap get() = counts[RhythmStepKind.TAP.ordinal]
    val hold get() = counts[RhythmStepKind.HOLD.ordinal]
    val slide get() = counts[RhythmStepKind.SLIDE.ordinal]
    val air get() = counts[RhythmStepKind.AIR.ordinal]
    val flick get() = counts[RhythmStepKind.FLICK.ordinal]
}

class ChartDensityData internal constructor(val buckets: List<DensityBucket>, val durationMs: Double) {
    val maxCount = buckets.maxOf { it.total }.coerceAtLeast(1)
    companion object { const val BUCKET_MS = 500.0 }
}

class ChartAnalysis internal constructor(
    notes: List<ChartNote>, judgments: List<ChartJudgment>, private val timeline: Timeline, duration: Float,
) {
    private val ticks = timeline.measureTicks(duration.toInt())
    val measureTicks = ticks.map { timeline.timeAt(it).toDouble() }
    val density: ChartDensityData
    val steps: List<RhythmStep>
    val lines: List<RhythmLine>

    fun bpmAt(timeMs: Double) = timeline.bpmAt(timeMs)

    fun jump(position: Float, previous: Boolean): Float {
        val now = position.toDouble()
        val index = measureTicks.binarySearch(now).floorIndex()
        val target = when {
            !previous -> index + 1
            now - measureTicks[index] < 200 -> index - 1
            else -> index
        }
        return if (target < 0) 0f else (measureTicks.getOrNull(target) ?: density.durationMs).toFloat()
    }

    init {
        val width = ChartDensityData.BUCKET_MS
        val counts = Array((duration / width).toInt() + 1) { IntArray(RhythmStepKind.entries.size) }
        // ALD paths without judgment samples are decorative. Keep them in the
        // renderer, but exclude them before counting heads or inferring the grid.
        val heads = notes.filter { note ->
            note.kind != NoteKind.Mine &&
                (note.kind != NoteKind.Crush || note.samples.isNotEmpty()) &&
                note.points.first().ms in 0f..duration
        }
        for (note in heads) {
            counts[(note.points.first().ms / width).toInt()][note.family.ordinal]++
        }
        density = ChartDensityData(counts.mapIndexed { i, row -> DensityBucket(i * width, row) }, duration.toDouble())

        // C2S stores ticks, not a subdivision label. Find the coarsest grid
        // that contains every head in each measure, including irregular meters.
        val divisions = IntArray(ticks.size)
        val lengths = IntArray(ticks.size) { i -> ticks.getOrNull(i + 1)?.minus(ticks[i]) ?: timeline.measureLength(ticks[i]) }
        for (note in heads) {
            val tick = note.points.first().tick
            val bar = ticks.binarySearch(tick).floorIndex()
            divisions[bar] = gcd(divisions[bar].takeIf { it > 0 } ?: lengths[bar], tick - ticks[bar])
        }
        steps = heads.groupBy { it.points.first().tick }.map { (tick, chord) ->
            val bar = ticks.binarySearch(tick).floorIndex()
            val head = chord.maxBy { it.family.ordinal }
            RhythmStep(head.points.first().ms.toDouble(), lengths[bar].toDouble() / divisions[bar], head.family, chord.size)
        }.sortedBy { it.timeMs }
        lines = rhythmLines(heads, judgments)
    }

    // Community JC estimates for display only. Reuse the parser's actual checkpoints
    // so BPM changes, slide joints and replaced ground tails follow the chart.
    private fun rhythmLines(heads: List<ChartNote>, judgments: List<ChartJudgment>): List<RhythmLine> {
        val lastGround = mutableMapOf<ChartNote, Double>()
        for (hit in judgments) {
            if (hit.note.attachedAir && (hit.note.kind == NoteKind.Hold || hit.note.kind == NoteKind.Slide)) {
                lastGround[hit.note] = hit.point.ms.toDouble()
            }
        }
        val lines = mutableSetOf<RhythmLine>()
        fun action(at: Double, late: Double) {
            lines.add(RhythmLine(RhythmLane.ACTION, at, at, at + late))
        }
        for (note in heads) {
            val start = note.points.first().ms.toDouble()
            val tail = note.points.last()
            val end = tail.ms.toDouble()
            fun duration(lane: RhythmLane, release: Double) {
                lines.add(RhythmLine(lane, start, release.coerceIn(start, end), end))
            }
            when (note.kind) {
                NoteKind.Hold, NoteKind.Slide -> {
                    val last = if (note.attachedAir) lastGround[note] ?: start else end
                    duration(if (note.kind == NoteKind.Hold) RhythmLane.HOLD else RhythmLane.SLIDE, last - 50.0)
                }
                NoteKind.AirHold, NoteKind.AirSlide -> {
                    var lastAction = start
                    for (i in 1..note.points.lastIndex) {
                        val point = note.points[i]
                        if (!point.visible) continue
                        lastAction = point.ms.toDouble()
                        action(lastAction, 100.0)
                    }
                    // A purple box still needs an action even at the very end.
                    duration(if (note.kind == NoteKind.AirHold) RhythmLane.AIR_HOLD else RhythmLane.AIR_SLIDE,
                        maxOf(lastAction, end - 200.0))
                }
                NoteKind.Air -> {
                    val late = if (note.direction.startsWith("down")) 150.0 else 200.0
                    action(start, if (note.airOnTap) late - 50.0 else late)
                }
                NoteKind.Crush -> {
                    // Overlapping sample windows would paint over each other's gaps.
                    val late = 1000.0 * 32 / 120
                    var from = start
                    var until = start + late
                    for (sample in note.samples) {
                        val at = sample.ms.toDouble()
                        if (at > until) {
                            action(from, until - from)
                            from = at
                        }
                        until = at + late
                    }
                    action(from, until - from)
                }
                else -> Unit
            }
        }
        return lines.sortedBy { it.startMs }
    }

    private val ChartNote.family get() = when (kind) {
        NoteKind.Tap -> RhythmStepKind.TAP
        NoteKind.Hold -> RhythmStepKind.HOLD
        NoteKind.Slide -> RhythmStepKind.SLIDE
        NoteKind.Flick -> RhythmStepKind.FLICK
        NoteKind.Air, NoteKind.AirHold, NoteKind.AirSlide, NoteKind.Crush -> RhythmStepKind.AIR
        NoteKind.Mine -> error("Mines have no input")
    }

    private fun Int.floorIndex() = if (this >= 0) this else (-this - 2).coerceAtLeast(0)
    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
