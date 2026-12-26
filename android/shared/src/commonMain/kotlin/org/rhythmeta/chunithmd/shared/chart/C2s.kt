package org.rhythmeta.chunithmd.shared.chart

enum class NoteKind { Tap, Hold, Slide, Flick, Mine, Air, AirHold, AirSlide, Crush }

data class ChartPoint(
    val ms: Float,
    val left: Float,
    val right: Float,
    val height: Float = 0f,
    val visible: Boolean = true,
    val layer: Int = 0,
    val tick: Int = 0,
)

data class ChartNote(
    val kind: NoteKind,
    val points: List<ChartPoint>,
    val ex: Boolean = false,
    val direction: String = "",
    val color: String = "",
    val attachedAir: Boolean = false,
    val samples: List<ChartPoint> = emptyList(),
    val ncl: Boolean = false,
    val airOnTap: Boolean = false,
)

/** Discrete autoplay clock shared by the HUD, note visibility and hit effects. */
object ChartClock {
    fun stepAt(ms: Float): Int = (ms.toDouble() * 120 / 1000).toInt().coerceAtLeast(0)

    // Default judge-timing.bin: ground heads and sustained AIR checks commit
    // a half-frame early. An AIR attachment keeps its own, later judgment.
    fun judgmentStep(kind: NoteKind, ms: Float, head: Boolean, sustain: Boolean = false): Int {
        // MINE has a small positive delay after the -0.5 frame threshold. A hit
        // exactly on the grid stays on it, fractional times use the preceding step.
        if (kind == NoteKind.Mine) {
            val frame = ms * .06f
            val candidate = (frame * 2f).toInt()
            return if (candidate * .5f - frame - .00001f >= -.5f) candidate else candidate + 1
        }
        val advance = when (kind) {
            NoteKind.Air, NoteKind.Crush -> false
            NoteKind.AirHold, NoteKind.AirSlide -> sustain
            else -> head
        }
        val grid = kotlin.math.ceil(ms * .06f * 2f).toInt()
        return (if (advance) grid - 1 else grid).coerceAtLeast(0)
    }
}

class ChartJudgment(val note: ChartNote, val point: ChartPoint, val head: Boolean, val sustain: Boolean) {
    val step = ChartClock.judgmentStep(note.kind, point.ms, head, sustain)
}

class PreviewChart internal constructor(
    val title: String,
    val artist: String,
    val level: String,
    val difficulty: Int,
    val judgments: List<ChartJudgment>,
    val id: Int,
    val notes: List<ChartNote>,
    private val timeline: Timeline,
    records: List<ChartNote>,
) {
    val sounds: List<ChartSound> by lazy { ChartSounds.build(records, timeline) }

    fun comboAt(ms: Float): Int {
        val step = ChartClock.stepAt(ms)
        var low = 0
        var high = judgments.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (judgments[mid].step <= step) low = mid + 1 else high = mid
        }
        return low
    }

    fun scoreAt(combo: Int) = (combo * 1_010_000L / judgments.size.coerceAtLeast(1)).toInt()

    val durationMs = notes.maxOf { it.points.last().ms }.toInt() + 1500
    val bars = timeline.measureTicks(durationMs).map(timeline::timeAt)
    fun firstBarAfter(ms: Float) = bars.firstAfter(ms) { it }
    fun analysis(duration: Float) = ChartAnalysis(notes, judgments, timeline, duration)
    fun distanceAt(ms: Float) = timeline.adjust(0f, ms, 0)
    fun motion() = ChartMotion(timeline)

    fun density(duration: Float, bins: Int): IntArray {
        require(duration > 0 && bins > 0)
        val counts = IntArray(bins)
        for (note in notes) {
            for (point in if (note.kind == NoteKind.Crush) note.samples else note.points) {
                if (point.visible) counts[(point.ms / duration * bins).toInt().coerceIn(0, bins - 1)]++
            }
        }
        return counts
    }
}

internal class C2sRow(val fields: List<String>, private val resolution: Int) {
    val name = fields.first()
    operator fun get(column: Int) = fields.getOrNull(column).orEmpty()
    fun int(column: Int) = fields[column].toInt()
    val tick get() = int(1) * 384 + duration(2)
    fun duration(column: Int) = (int(column).toLong() * 384 / resolution).toInt()
}

object C2s {
    private val whitespace = Regex("""\s+""")
    private val directions = mapOf("AIR" to "up", "AUR" to "upright", "AUL" to "upleft",
        "ADW" to "down", "ADR" to "downright", "ADL" to "downleft")
    private val exDirections = mapOf("UP" to "up", "DW" to "down", "CE" to "center",
        "RS" to "rside", "LS" to "lside", "RC" to "rcircle", "LC" to "lcircle", "BS" to "both")
    private val colors = mapOf("NON" to "none", "RED" to "red", "ORN" to "orange", "YEL" to "yellow",
        "LIM" to "lime", "GRN" to "green", "AQA" to "aqua", "CYN" to "cyan", "DGR" to "darkgreen",
        "BLU" to "blue", "PPL" to "purple", "VLT" to "violet", "PNK" to "pink", "GRY" to "gray", "BLK" to "black")
    private val ground = mapOf("TAP" to NoteKind.Tap, "CHR" to NoteKind.Tap, "MNE" to NoteKind.Mine,
        "FLK" to NoteKind.Flick, "HLD" to NoteKind.Hold, "HXD" to NoteKind.Hold, "SLD" to NoteKind.Slide,
        "SXD" to NoteKind.Slide, "SLC" to NoteKind.Slide, "SXC" to NoteKind.Slide, "ALD" to NoteKind.Crush)

    private data class Layer(val start: Int, val end: Int, val left: Int, val right: Int, val key: Int)
    private data class Endpoint(val tick: Int, val left: Float, val right: Float, val group: String)
    private fun ChartPoint.key(group: String) = Endpoint(tick, left, right, group)

    fun parse(file: String, difficulty: Int, id: Int = 0, title: String = "", artist: String = "",
              level: String = ""): PreviewChart {
        require(difficulty in 0..5)
        val fields = file.removePrefix("\uFEFF").lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("T_") }.map { it.split(whitespace) }.toList()
        val resolution = fields.firstOrNull { it.first() == "RESOLUTION" }?.get(1)?.toInt() ?: 384
        require(resolution > 0)
        val rows = fields.map { C2sRow(it, resolution) }
        val timeline = Timeline(rows)
        val regions = rows.filter { it.name == "SLA" }.map {
            Layer(it.tick, it.tick + it.duration(5), it.int(3), it.int(3) + it.int(4), it.int(6))
        }
        fun point(tick: Int, left: Int, width: Int, height: Float = 0f, visible: Boolean = true): ChartPoint {
            val right = left + width.coerceIn(1, 16)
            val layer = regions.maxOfOrNull {
                if (tick in it.start until it.end && left >= it.left && right <= it.right) it.key else 0
            } ?: 0
            return ChartPoint(timeline.timeAt(tick), left.toFloat(), right.toFloat(), height, visible, layer, tick)
        }

        val notes = mutableListOf<ChartNote>()
        val tails = mutableMapOf<Endpoint, ArrayDeque<Int>>()
        val intervals = mutableMapOf<Int, Int>()
        // When paths converge, the reference scans records in original head order, even
        // if the incoming segments reached this endpoint in a different order.
        val airOwners = mutableMapOf<Int, Int>()
        fun owner(index: Int) = airOwners[index] ?: index
        fun queue(key: Endpoint, index: Int) {
            val pending = tails.getOrPut(key) { ArrayDeque() }
            if (pending.isEmpty() || owner(pending.last()) < owner(index)) pending.addLast(index)
            else pending.add(pending.indexOfFirst { owner(it) >= owner(index) }, index)
        }
        fun append(note: ChartNote, group: String) {
            val index = tails[note.points.first().key(group)]?.removeFirstOrNull() ?: notes.size
            if (index == notes.size) notes.add(note)
            else notes[index] = notes[index].copy(points = notes[index].points + note.points.last())
            queue(note.points.last().key(group), index)
        }
        for (row in rows) {
            val kind = ground[row.name] ?: continue
            val tick = row.tick
            val start = point(tick, row.int(3), row.int(4))
            val ex = row.name in listOf("CHR", "HXD", "SXD", "SXC")
            val direction = if (ex) exDirections[row.fields.last()].orEmpty() else ""
            when (kind) {
                NoteKind.Hold -> notes.add(ChartNote(kind, listOf(start,
                    point(tick + row.duration(5), row.int(3), row.int(4))), ex, direction))
                NoteKind.Slide -> {
                    val end = point(tick + row.duration(5), row.int(6), row[7].toIntOrNull() ?: row.int(4),
                        visible = row.name.endsWith('D'))
                    append(ChartNote(kind, listOf(start, end), ex, direction, ncl = row[8] == "NCL"), "slide:${row[8].ifEmpty { "SLD" }}")
                }
                NoteKind.Crush -> {
                    val interval = row.duration(5)
                    val color = colors[row[11]].orEmpty()
                    val head = start.copy(height = row[6].toFloat())
                    val end = point(tick + row.duration(7), row.int(8), row.int(9), row[10].toFloat())
                    val group = "crush:$interval:$color:"
                    val index = tails[head.key(group + head.height)]?.removeFirstOrNull() ?: notes.size
                    if (index == notes.size) {
                        notes.add(ChartNote(kind, listOf(head, end), color = color))
                        if (interval > 0) intervals[index] = interval
                    } else notes[index] = notes[index].copy(points = notes[index].points + end)
                    queue(end.key(group + end.height), index)
                }
                else -> notes.add(ChartNote(kind, listOf(start), ex, direction))
            }
        }
        for ((index, interval) in intervals) {
            val note = notes[index]
            notes[index] = note.copy(samples = sampleCrush(note.points, interval, timeline, regions))
        }
        // A secondary AIR belongs to its ground record. Keep that order when
        // simultaneous judgments compete for the same effect slots.
        val attachments = IntArray(notes.size) { -1 }
        tails.clear()
        fun family(name: String) = when (name) {
            "HXD" -> "HLD"
            "SLC", "SXC", "SXD" -> "SLD"
            "AHX" -> "AHD"
            else -> name
        }
        notes.forEachIndexed { index, note ->
            val key = when (note.kind) {
                NoteKind.Tap -> if (note.ex) "CHR" else "TAP"
                NoteKind.Hold -> "HLD"
                NoteKind.Slide -> "SLD"
                NoteKind.Flick -> "FLK"
                NoteKind.Mine -> "MNE"
                NoteKind.Crush -> "ALD"
                else -> return@forEachIndexed
            }
            tails.getOrPut(note.points.last().key(key)) { ArrayDeque() }.addLast(index)
        }
        for (row in rows) {
            val kind = when (row.name) {
                in directions -> NoteKind.Air
                "AHD", "AHX" -> NoteKind.AirHold
                "ASC", "ASD" -> NoteKind.AirSlide
                else -> continue
            }
            val slide = kind == NoteKind.AirSlide
            val start = point(row.tick, row.int(3), row.int(4), if (slide) row[6].toFloat() else 5f)
            // Crossing AIR SLIDEs can meet on the same lane at different heights.
            val parentType = family(row[5])
            val key = if (parentType == "ASC" || parentType == "ASD") "$parentType:${start.height}" else parentType
            val parent = tails[start.key(key)]?.removeFirstOrNull() ?: continue
            val source = notes[parent]
            val end = when (kind) {
                NoteKind.AirSlide -> point(row.tick + row.duration(7), row.int(8), row.int(9),
                    row[10].toFloat(), row.name == "ASD")
                NoteKind.AirHold -> point(row.tick + row.duration(6), row.int(3), row.int(4), 5f, row.name == "AHD")
                else -> null
            }
            val index = if (source.kind == kind && end != null) {
                notes[parent] = source.copy(points = source.points + end)
                parent
            } else {
                if (parent !in attachments.indices) continue
                attachments[parent] = notes.size
                airOwners[notes.size] = parent
                notes[parent] = source.copy(attachedAir = true)
                notes.add(ChartNote(kind, listOfNotNull(start, end), airOnTap = source.kind == NoteKind.Tap,
                    direction = directions[row.name].orEmpty(),
                    color = colors[row.fields.last()].orEmpty()))
                notes.lastIndex
            }
            if (end != null) {
                val group = if (slide) "${row.name}:${end.height}" else family(row.name)
                queue(end.key(group), index)
            }
        }
        if (notes.isEmpty()) throw ChartUnavailable()
        promoteExHeads(notes)
        val records = buildList(notes.size) {
            for (parent in attachments.indices) {
                val air = attachments[parent]
                if (air >= 0) add(notes[air])
                add(notes[parent])
            }
        }
        return PreviewChart(title, artist, level, difficulty, judgments(records, timeline), id,
            notes.sortedByDescending { it.points.first().ms }, timeline, records)
    }

    // Resolve attachments against their original types before applying EX coverage.
    // Several adjacent EX notes can cover a single wider head at the same tick.
    private fun promoteExHeads(notes: MutableList<ChartNote>) {
        val directions = mutableMapOf<Int, MutableMap<Int, String>>()
        for (note in notes) {
            if (!note.ex) continue
            val head = note.points.first()
            val lanes = directions.getOrPut(head.tick) { mutableMapOf() }
            for (lane in head.left.toInt() until head.right.toInt()) {
                if (lane !in lanes) lanes[lane] = note.direction
            }
        }
        for ((index, note) in notes.withIndex()) {
            if (note.ex || (note.kind != NoteKind.Tap && note.kind != NoteKind.Hold && note.kind != NoteKind.Slide)) continue
            val head = note.points.first()
            val lanes = directions[head.tick] ?: continue
            val left = head.left.toInt()
            val direction = lanes[left] ?: continue
            if (direction.isNotEmpty() && (left until head.right.toInt()).all { it in lanes }) {
                notes[index] = note.copy(ex = true, direction = direction)
            }
        }
    }

    // CRUSH path vertices define the ribbon. Only "every" places playable samples.
    private fun sampleCrush(path: List<ChartPoint>, interval: Int, timeline: Timeline,
                            regions: List<Layer>): List<ChartPoint> = buildList {
        if (interval <= 0 || path.last().tick <= path.first().tick) return@buildList
        require((path.last().tick.toLong() - path.first().tick) / interval < 250_000)
        var segment = 1
        for (tick in path.first().tick..path.last().tick step interval) {
            while (segment < path.lastIndex && tick >= path[segment].tick) segment++
            val a = path[segment - 1]
            val b = path[segment]
            val t = if (tick == b.tick) 1f else (tick - a.tick).toFloat() / (b.tick - a.tick)
            val left = a.left + (b.left - a.left) * t
            val width = a.right - a.left
            val right = left + (width + (b.right - b.left - width) * t)
            val height = a.height + (b.height - a.height) * t
            val layer = regions.maxOfOrNull {
                if (tick in it.start until it.end && left >= it.left && right <= it.right) it.key else 0
            } ?: 0
            add(ChartPoint(timeline.timeAt(tick), left, right, height, layer = layer, tick = tick))
        }
    }

    // A visible slide joint restarts the tick grid. A hidden bend only changes
    // the lane interpolation. An attached AIR replaces the final ground judgment.
    private fun judgments(notes: List<ChartNote>, timeline: Timeline): List<ChartJudgment> {
        val events = mutableListOf<ChartJudgment>()
        for (note in notes) {
            if (note.kind == NoteKind.Crush) {
                note.samples.forEachIndexed { i, sample ->
                    events.add(ChartJudgment(note, sample, head = i == 0, sustain = false))
                }
                continue
            }
            val first = note.points.first()
            events.add(ChartJudgment(note, first, head = true, sustain = false))
            val ground = note.kind == NoteKind.Hold || note.kind == NoteKind.Slide
            val air = note.kind == NoteKind.AirHold || note.kind == NoteKind.AirSlide
            val end = note.points.last().tick
            var next = first.tick.toLong()
            for (i in 1..note.points.lastIndex) {
                val a = note.points[i - 1]
                val b = note.points[i]
                if (ground || air) {
                    if (a.visible || note.kind == NoteKind.AirHold) {
                        next = a.tick.toLong() + timeline.judgmentInterval(a.tick)
                        if (air && next < end) next += timeline.judgmentInterval(next.toInt())
                    }
                    while (next < b.tick) {
                        val tick = next.toInt()
                        val interval = timeline.judgmentInterval(tick)
                        if (!note.attachedAir || end - next >= interval) {
                            val t = (tick - a.tick).toFloat() / (b.tick - a.tick)
                            val point = ChartPoint(timeline.timeAt(tick), a.left + t * (b.left - a.left),
                                a.right + t * (b.right - a.right), a.height + t * (b.height - a.height), tick = tick)
                            events.add(ChartJudgment(note, point, head = false, sustain = true))
                            require(events.size <= 250_000)
                        }
                        next += interval
                    }
                }
                if (note.attachedAir && end - b.tick < timeline.judgmentInterval(b.tick)) continue
                if (b.visible || (ground && i == note.points.lastIndex)) {
                    events.add(ChartJudgment(note, b, head = false, sustain = false))
                }
            }
        }
        return events.sortedBy { it.step }
    }
}
