package org.rhythmeta.chunithmd.ui.chart

import org.rhythmeta.chunithmd.shared.chart.ChartJudgment
import org.rhythmeta.chunithmd.shared.chart.NoteKind
import org.rhythmeta.chunithmd.shared.chart.PreviewChart

/** Build once in judgment order so seeks and continuous playback admit the same effects. */
internal class ChartEffectPlan(chart: PreviewChart) {
    class Event(val hit: ChartJudgment, val scale: Float, val lift: Float, val depth: Float, var end: Int) {
        val start get() = hit.step
    }

    // Resource order within reference player layers 30, 33 and 34. Slide keep (44) follows 22.
    val foreground = intArrayOf(45, 60, 2, 3, 4, 5, 6, 7, 8, 48, 23, 24, 25, 26, 27, 28,
        29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 22)
    @PublishedApi internal val events = Array(61) { mutableListOf<Event>() }
    private enum class Group(val capacity: Int) {
        Burst(24), Reaction(24), Text(24), Section(16), Beam(16), Local(16), Curtain(4)
    }

    init {
        val active = Group.entries.associateWith { mutableListOf<Event>() }
        val curtains = listOf("up", "down", "center", "rcircle", "lcircle", "rside", "lside", "both")
        val windows = intArrayOf(2, 4, 6, 8, 2, 12, 2, 16, 2, 2, 2, 2, 2, 2, 2, 32)
        val deadlines = IntArray(32)
        var nextCurtain = 0
        val widths = intArrayOf(1, 2, 3, 4, 6, 8, 16)
        for (hit in chart.judgments) {
            val note = hit.note
            val point = hit.point
            val width = point.right - point.left
            val step = hit.step
            val bucket = widths.indexOfFirst { width <= it }.let { if (it < 0) widths.lastIndex else it }
            fun emit(group: Group, id: Int, scale: Float = 1f, lift: Float = 0f, depth: Float = 0f) {
                val live = active.getValue(group)
                live.removeAll { it.end < step }
                if (live.size == group.capacity) {
                    if (live.first().start == step) return
                    live.removeAt(0).end = step
                }
                val frames = when (id) {
                    in 2..8, in 14..21 -> 30
                    22 -> 40
                    45, 60 -> 45
                    48 -> 25
                    else -> 60
                }
                val event = Event(hit, scale, lift, depth, step + 2 * frames + 1)
                live.add(event)
                events[id].add(event)
            }
            when (note.kind) {
                NoteKind.AirHold, NoteKind.AirSlide -> {
                    val slide = note.kind == NoteKind.AirSlide
                    if (hit.head || hit.sustain) {
                        if (slide && hit.head) {
                            emit(Group.Burst, 29 + bucket, width / widths[bucket])
                            emit(Group.Text, 26, depth = -10f)
                        } else if (slide) emit(Group.Text, 25, depth = -40f)
                        continue
                    }
                    val y = if (slide) airHeight(point.height) else 15.724f
                    emit(Group.Section, 8 - bucket, lift = y)
                    emit(Group.Beam, 48, lift = -15.574f)
                    if (slide) {
                        val tail = point === note.points.last()
                        emit(Group.Burst, if (tail) 45 else 23, lift = y)
                        // The packed AIR label already has a -30 depth offset.
                        emit(Group.Text, 26, depth = if (tail) 30f else -10f)
                    }
                }
                NoteKind.Air -> {
                    emit(Group.Burst, (if (note.direction.startsWith("down")) 36 else 29) + bucket,
                        width / widths[bucket])
                    emit(Group.Text, 26)
                }
                NoteKind.Flick -> {
                    emit(Group.Burst, 27)
                    emit(Group.Reaction, 28)
                    emit(Group.Text, 25)
                }
                NoteKind.Crush -> {
                    val y = airHeight(point.height)
                    emit(Group.Burst, 60, lift = y)
                    emit(Group.Text, 25, lift = y)
                }
                else -> {
                    if (hit.head) emit(Group.Reaction, 24)
                    emit(Group.Text, 25, depth = if (note.kind == NoteKind.Mine) -40f else 0f)
                    if (!hit.head || !note.ex) {
                        emit(Group.Burst, 23)
                        continue
                    }
                    val direction = curtains.indexOf(note.direction)
                    if (direction < 0) continue
                    // The global curtain has a seven-frame cooldown. The local glow
                    // independently reserves half-lanes for one frame (two steps).
                    if (step >= nextCurtain) {
                        emit(Group.Curtain, 14 + direction)
                        nextCurtain = step + 14
                    }
                    if (point.left < 0 || point.right > 16) continue
                    val half = windows[width.toInt() - 1] / 2
                    val center = (point.left + point.right).toInt()
                    val low = (center - half).coerceAtLeast(0)
                    val high = (center + half - 1).coerceAtMost(31)
                    if ((low until high).any { deadlines[it] > step }) continue
                    deadlines.fill(step + 2, low, high + 1)
                    emit(Group.Local, 22)
                }
            }
        }
    }

    inline fun forEachActive(id: Int, step: Int, draw: (Event) -> Unit) {
        val list = events[id]
        var low = 0
        var high = list.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (list[mid].start < step - 120) low = mid + 1 else high = mid
        }
        for (i in low until list.size) {
            val event = list[i]
            if (event.start > step) break
            if (step < event.end) draw(event)
        }
    }
}

internal fun airHeight(height: Float) = (height - 1f) * 3.8934999f + .14999962f
