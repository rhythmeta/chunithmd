package org.rhythmeta.chunithmd.shared.chart

import kotlin.math.ceil

/** One audible sample, in 48 kHz chart frames. A negative stop lets the sample finish naturally. */
class ChartSound(val frame: Long, val kind: ChartSoundKind, val stopFrame: Long = -1L)

/** The minimum release for the zero-duration entries in the pack is 5 ms. */
enum class ChartSoundKind(val index: Int, val releaseMs: Int, val looping: Boolean = false) {
    Ex(2, 100), HoldLoop(3, 500, true), SlideLoop(3, 500, true),
    Hit(4, 500), HitEcho(5, 500, true),
    AirUpA(6, 500), AirUpB(7, 500), AirUpC(8, 500),
    SlideEndA(9, 500), SlideEndB(10, 500),
    AirStart(11, 5), AirLoop(12, 350, true), AirHit(13, 5), Flick(14, 5),
    AirDown(15, 500), CrushA(16, 15), CrushB(17, 15);

    val releaseFrames = releaseMs * 48
    val curved = index == 5
}

/** Default autoplay judgment sounds. Each step is 1/120 s, or exactly 400 output frames at 1x. */
internal object ChartSounds {
    private const val STEP = 400L
    private const val FIRST_ACTIVE = 2
    private const val TAIL_LEAD = 4 // judge-timing.bin 0x70c = -2 frames at 60 Hz

    // A cue owns all its samples together. The two ground tails share a category, and the
    // two ground loops use separate limit groups even though both read PCM 3.
    private enum class Cue(vararg val samples: ChartSoundKind) {
        Tap, Hold, Slide,
        Ex(ChartSoundKind.Ex),
        Hit(ChartSoundKind.Hit), Echo(ChartSoundKind.HitEcho),
        HoldLoop(ChartSoundKind.HoldLoop), SlideLoop(ChartSoundKind.SlideLoop),
        Tail(ChartSoundKind.SlideEndA, ChartSoundKind.SlideEndB),
        AirUp(ChartSoundKind.AirUpA, ChartSoundKind.AirUpB, ChartSoundKind.AirUpC),
        AirDown(ChartSoundKind.AirDown), AirStart(ChartSoundKind.AirStart),
        AirLoop(ChartSoundKind.AirLoop), AirHit(ChartSoundKind.AirHit),
        Flick(ChartSoundKind.Flick), Crush(ChartSoundKind.CrushA, ChartSoundKind.CrushB);

        val combo get() = this == HoldLoop || this == SlideLoop || this == AirLoop
    }

    private class Action(val step: Int, val owner: Int, val cue: Cue?)
    private class Row(val cue: Cue, val step: Int, val channel: Int, val delay: Int) {
        var stop = -1
    }

    fun build(records: List<ChartNote>, timeline: Timeline): List<ChartSound> {
        val actions = ArrayList<Action>()
        records.forEachIndexed { owner, note ->
            fun emit(step: Int, cue: Cue?) {
                actions.add(Action(step.coerceAtLeast(FIRST_ACTIVE), owner, cue))
            }
            val head = note.points.first()
            val start = ChartClock.judgmentStep(note.kind, head.ms, true)
            if (note.ex) emit(start, Cue.Ex)
            when (note.kind) {
                NoteKind.Tap, NoteKind.Mine, NoteKind.Flick -> {
                    emit(start, Cue.Tap)
                    if (note.kind == NoteKind.Flick) emit(start, Cue.Flick)
                }
                NoteKind.Hold, NoteKind.Slide -> {
                    emit(start, if (note.kind == NoteKind.Hold) Cue.Hold else Cue.Slide)
                    // The sound check opens at the head. A covered tail can still sound even
                    // when the attached AIR replaces its combo judgment.
                    var due = grid(head)
                    for (j in 1..note.points.lastIndex) {
                        val point = note.points[j]
                        due = maxOf(due, grid(point) - TAIL_LEAD)
                        val last = j == note.points.lastIndex
                        if (point.visible || last) emit(due, Cue.Tail)
                        if (last) emit(due, null)
                    }
                }
                NoteKind.Air -> emit(start, if (note.direction.startsWith("down")) Cue.AirDown else Cue.AirUp)
                NoteKind.AirHold, NoteKind.AirSlide -> {
                    emit(start, Cue.AirStart)
                    emit(start, Cue.AirLoop)
                    var element = -1
                    for (j in 1..note.points.lastIndex) {
                        val point = note.points[j]
                        if (!point.visible) continue
                        element = maxOf(element + 1, grid(point))
                        emit(element, Cue.AirHit)
                    }
                    // With no end element the final held tick settles half a frame earlier.
                    val stop = maxOf(element, grid(note.points.last()) - 1)
                    emit(if (stop < start) start + 1 else stop, null)
                }
                NoteKind.Crush -> note.samples.forEach { emit(grid(it), Cue.Crush) }
            }
        }
        // A retimed layer can spawn a chord member well before its peers. AIR objects
        // enter with their parent. Ties preserve file order, secondary before primary.
        val motion = ChartMotion(timeline)
        motion.seek(0f, ChartMotion.DEFAULT_ROW, 1f)
        val ahead = motion.lookAheadMs()
        val spawned = IntArray(records.size)
        fun spawn(point: ChartPoint): Int {
            val end = grid(point)
            if (timeline.delayBound == 0f && timeline.minimumScroll == 1f) return maxOf(0, end - 101)
            val first = ChartClock.stepAt(point.ms - ahead)
            for (step in first until end) {
                if (end - step <= 59) return step
                motion.seek(step * (1000f / 120), ChartMotion.DEFAULT_ROW, 1f)
                if (motion.depth(point, NoteKind.Tap) in ChartMotion.FAR..550f) return step
            }
            return end
        }
        for (i in records.indices.reversed()) {
            val note = records[i]
            spawned[i] = when (note.kind) {
                NoteKind.Air, NoteKind.AirHold, NoteKind.AirSlide -> spawned[i + 1]
                NoteKind.Hold, NoteKind.Slide, NoteKind.Crush -> minOf(spawn(note.points.first()), spawn(note.points.last()))
                else -> spawn(note.points.first())
            }
        }
        actions.sortWith(compareBy<Action> { it.step }.thenBy { spawned[it.owner] })
        return Simulation().run(actions)
    }

    private fun grid(point: ChartPoint) = ceil(point.ms * .06f * 2f).toInt()

    private class Simulation {
        private val live = Array(Cue.entries.size) { ArrayDeque<Row>() }
        private val previous = arrayOfNulls<Row>(Cue.entries.size)
        private class Player(val owner: Int, val channel: Int)
        private val ground = ArrayDeque<Player>()
        private val air = ArrayDeque<Player>()
        private val children = ArrayList<Row>()
        private val rows = ArrayList<Row>()
        private var wake = -1
        private var step = 0

        fun run(actions: List<Action>): List<ChartSound> {
            var next = 0
            while (next < actions.size || wake >= 0) {
                step = if (wake < 0) actions[next].step else minOf(wake, actions.getOrNull(next)?.step ?: wake)
                while (next < actions.size && actions[next].step == step) {
                    val action = actions[next++]
                    when (val cue = action.cue) {
                        Cue.Hold, Cue.Slide -> start(cue, acquire(ground, action.owner, 0))
                        Cue.AirLoop -> start(cue, acquire(air, action.owner, 6))
                        null -> stopPlayer(action.owner)
                        else -> start(cue)
                    }
                }
                // Older scripts run before the new parents start their children.
                if (step == wake) {
                    stopAll(Cue.Hit)
                    stopAll(Cue.Echo)
                    wake = -1
                }
                for (parent in children) {
                    if (parent.stop >= 0) continue
                    when (parent.cue) {
                        Cue.Tap -> {
                            start(Cue.Hit)
                            start(Cue.Echo)
                            wake = step + 6 // 50 ms
                        }
                        Cue.Hold, Cue.Slide -> {
                            start(if (parent.cue == Cue.Hold) Cue.HoldLoop else Cue.SlideLoop, parent.channel)
                            start(Cue.Hit, parent.channel)
                        }
                        else -> error("Unexpected parent cue")
                    }
                }
                children.clear()
            }
            return buildList {
                for (row in rows) {
                    val onset = row.step * STEP + row.delay * 48L
                    val end = if (row.stop < 0) -1L else row.stop * STEP
                    if (end >= 0 && end <= onset) continue
                    for (kind in row.cue.samples) add(ChartSound(onset, kind, end))
                }
            }.sortedBy { it.frame }
        }

        // The reference cycles the oldest player when all six have been assigned. Ownership
        // changes on reuse. Stopping the new owner releases everything still on that channel.
        private fun acquire(pool: ArrayDeque<Player>, owner: Int, base: Int): Int {
            val channel = if (pool.size < 6) base + pool.size else pool.removeFirst().channel
            pool.addLast(Player(owner, channel))
            return channel
        }

        private fun stopPlayer(owner: Int) {
            val entry = ground.firstOrNull { it.owner == owner }
                ?: air.firstOrNull { it.owner == owner } ?: return
            val channel = entry.channel
            // A short hold can finish before the parent script runs in this same step.
            for (parent in children) if (parent.channel == channel) parent.stop = step
            for (group in live) group.removeAll { row ->
                if (row.channel != channel) return@removeAll false
                row.stop = step
                true
            }
        }

        private fun stopAll(cue: Cue) {
            val group = live[cue.ordinal]
            while (group.isNotEmpty()) group.removeFirst().stop = step
        }

        private fun start(cue: Cue, channel: Int = -1) {
            val group = live[cue.ordinal]
            val prior = previous[cue.ordinal]
            // Starts are on a 120 Hz grid. Three steps fit the 30 ms reset interval, four don't.
            val delay = if (cue.combo && prior != null && step - prior.step <= 3) (prior.delay + 10) % 40 else 0
            val row = Row(cue, step, channel, delay)
            previous[cue.ordinal] = row
            if (cue != Cue.Hold && cue != Cue.Slide) {
                if (group.size == (if (cue.combo) 4 else 1)) {
                    group.removeFirst().stop = step
                    if (cue == Cue.Tap) wake = -1
                }
                group.addLast(row)
            }
            if (cue.samples.isEmpty()) children.add(row) else rows.add(row)
        }
    }
}
