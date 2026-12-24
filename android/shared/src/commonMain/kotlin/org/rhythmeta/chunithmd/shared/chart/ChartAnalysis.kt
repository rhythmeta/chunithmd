package org.rhythmeta.chunithmd.shared.chart

enum class RhythmStepKind { TAP, HOLD, SLIDE, AIR, FLICK }
enum class DurationLineSide { NONE, ABOVE, BELOW }

data class RhythmStep(
    val timeMs: Double,
    val divisor: Double,
    val kind: RhythmStepKind,
    val noteCount: Int,
    val durationMs: Double,
    val lineSide: DurationLineSide,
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

class ChartAnalysis internal constructor(notes: List<ChartNote>, private val timeline: Timeline, duration: Float) {
    private val ticks = timeline.measureTicks(duration.toInt())
    val measureTicks = ticks.map { timeline.timeAt(it).toDouble() }
    val density: ChartDensityData
    val steps: List<RhythmStep>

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
        val heads = notes.filter { it.kind != NoteKind.Mine && it.points.first().ms in 0f..duration }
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
            val long = chord.maxBy { it.points.last().ms }
            val start = head.points.first().ms.toDouble()
            val length = long.points.last().ms - start
            val side = when {
                length <= 0 -> DurationLineSide.NONE
                long.kind == NoteKind.Hold || long.kind == NoteKind.AirHold -> DurationLineSide.ABOVE
                else -> DurationLineSide.BELOW
            }
            RhythmStep(start, lengths[bar].toDouble() / divisions[bar], head.family, chord.size, length, side)
        }.sortedBy { it.timeMs }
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
