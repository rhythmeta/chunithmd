package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Canvas
import android.graphics.Paint
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.rhythmeta.chunithmd.shared.chart.ChartClock
import org.rhythmeta.chunithmd.shared.chart.ChartMotion.Companion.JUDGE
import org.rhythmeta.chunithmd.shared.chart.ChartNote
import org.rhythmeta.chunithmd.shared.chart.ChartPoint
import org.rhythmeta.chunithmd.shared.chart.NoteKind
import org.rhythmeta.chunithmd.shared.chart.PreviewChart

internal class ChartRenderer(
    private val chart: PreviewChart,
    art: ChartArt,
    width: Float,
    height: Float,
    playerName: String = "",
    playerRating: Double = 0.0,
) {
    private val camera = PlayCamera(width, height)
    private val meshes = ChartMeshes(art, camera)
    private val effects = ChartEffects(art.effects, camera, chart)
    private val hud = ChartHud(chart, art.hud, camera, art.jacket, playerName, playerRating)
    private val motion = chart.motion()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val background = art.stage
    private val bounds = android.graphics.RectF(0f, 0f, width, height)

    private class Piece(val note: ChartNote, val index: Int, val ribbon: Boolean, val layer: Int,
                        val startV: Float = 0f, val endV: Float = 1f, val alternate: Boolean = false) {
        val point = if (!ribbon && note.kind == NoteKind.Crush) note.samples[index] else note.points[index]
        val through = ribbon && (note.kind == NoteKind.AirSlide || note.kind == NoteKind.Crush)
        val hideAt = ChartClock.judgmentStep(note.kind, if (through) note.points.last().ms else point.ms, index == 0)
    }

    private class Layer(pieces: List<Piece>) {
        // Simultaneous HOLD caps overlap from right to left before mirroring.
        val items = pieces.sortedWith(compareByDescending<Piece> { it.point.ms }
            .thenByDescending { if (!it.ribbon && it.note.kind == NoteKind.Hold) it.point.left else 0f })
        // Sorted by segment end to preserve depth order. Include any segment
        // whose start can enter the viewport before its end does.
        private val longest = pieces.maxOf {
            if (it.ribbon && it.note.kind == NoteKind.AirHold) it.point.ms - it.note.points.first().ms
            else if (it.ribbon) it.point.ms - it.note.points[it.index - 1].ms else 0f
        }

        fun firstCandidate(limit: Float): Int {
            var low = 0
            var high = items.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (items[mid].point.ms > limit + longest) low = mid + 1 else high = mid
            }
            return low
        }
    }

    // One sorted list per layer. Draw distant objects first inside each layer.
    private val layers = buildList {
        val exHeads = mutableSetOf<Triple<Int, Float, Float>>()
        for (note in chart.notes) {
            if (note.kind == NoteKind.Crush) {
                for (index in note.samples.indices) add(Piece(note, index, false, 31))
                if (note.color == "none") continue
            }
            var chainStart = 0
            var chainEnd = 0
            for ((index, point) in note.points.withIndex()) {
                if (note.kind == NoteKind.AirHold) {
                    // One continuous body; intermediate AHD points only add element markers.
                    if (index == note.points.lastIndex) add(Piece(note, index, true, 31))
                } else if (index > 0) {
                    val layer = when (note.kind) {
                        NoteKind.Hold -> 15
                        NoteKind.Slide -> 16
                        else -> 30
                    }
                    if (index > chainEnd) {
                        chainStart = chainEnd
                        do { chainEnd++ } while (chainEnd < note.points.lastIndex && !note.points[chainEnd].visible)
                    }
                    val base = note.points[chainStart].ms
                    val span = (note.points[chainEnd].ms - base).coerceAtLeast(.00001f)
                    val from = (note.points[index - 1].ms - base) / span
                    val to = (point.ms - base) / span
                    if (note.kind == NoteKind.AirSlide) add(Piece(note, index, true, 28, from, to))
                    add(Piece(note, index, true, layer, from, to))
                }
                val last = index == note.points.lastIndex
                // Even a final SLC/SXC closes the slide and draws its joint.
                if (!point.visible && !(last && note.kind == NoteKind.Slide)) continue
                if (note.kind == NoteKind.Crush) continue
                val head = index == 0
                val alternate = head && note.ex && !exHeads.add(Triple(point.tick, point.left, point.right))
                val layer = when {
                    alternate -> 23
                    head && note.ex -> 25
                    note.kind == NoteKind.Tap -> 23
                    note.kind == NoteKind.Flick -> 24
                    note.kind == NoteKind.Mine -> 27
                    note.kind == NoteKind.Air -> 30
                    note.kind == NoteKind.AirHold || note.kind == NoteKind.AirSlide -> {
                        if (!head) add(Piece(note, index, false, 28)) // ring and shadow
                        if (head) 30 else 31
                    }
                    head -> 20
                    last && note.attachedAir -> 19
                    note.kind == NoteKind.Hold || note.ncl -> 17
                    else -> 18
                }
                add(Piece(note, index, false, layer, alternate = alternate))
            }
        }
    }.groupBy { it.layer }.toSortedMap().values.map(::Layer)


    // A divider texture can shrink below one pixel and vanish between samples.
    // Project the lane boundaries directly and keep a screen-space width floor.
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        strokeWidth = (height / 600f).coerceAtLeast(1.2f)
    }

    private fun drawDividers(c: Canvas, row: Int, wallZ: Float) {
        if (row == 0) return
        val divisions = 1 shl row
        dividerPaint.alpha = if (divisions == 16) 112 else 150
        val top = camera.y(wallZ)
        val bottom = camera.y(0f)
        for (i in 0..divisions) {
            val x = camera.worldX(i * 16f / divisions)
            c.drawLine(camera.x(x, wallZ), top, camera.x(x, 0f), bottom, dividerPaint)
        }
    }

    // field/wall/z records the world depth for each of the seventeen wall positions.
    private val wallDepths = floatArrayOf(-460f, -437f, -414f, -391f, -368f, -345f, -322f, -299f,
        -276f, -253f, -230f, -207f, -179.4f, -151.8f, -110.4f, -64.4f, -55.2f)

    fun draw(canvas: Canvas, now: Float, speedRow: Int, mirror: Boolean) =
        draw(canvas, now, PreviewSettings(speedRow = speedRow, mirror = mirror), 1f)

    fun draw(canvas: Canvas, now: Float, settings: PreviewSettings, scale: Float) {
        val mirror = settings.mirror
        val speedRow = settings.speedRow
        effects.showJudge = settings.showJudge
        effects.judgePosition = settings.judgePosition
        val step = ChartClock.stepAt(now)
        motion.seek(now, speedRow, scale)
        meshes.frame = 216000f + chart.distanceAt(step * (1000f / 120f)) * .06f
        canvas.save()
        canvas.clipRect(0f, 0f, camera.width, camera.height)
        canvas.drawBitmap(background, null, bounds, paint)
        if (mirror) canvas.scale(-1f, 1f, camera.width / 2, 0f)
        val limit = now + motion.lookAheadMs()
        // Canvas has no depth buffer. Clip markers, measure lines and ribbons
        // against the same world plane as the opaque field wall.
        val wallZ = wallDepths[settings.wall - 1]
        field(canvas, now, limit, settings, wallZ)
        if (settings.showHitEffects) effects.curtains(canvas, step, mirror)
        val behind = now - motion.lookBehindMs()
        for (layer in layers) {
            for (index in layer.firstCandidate(limit) until layer.items.size) {
                val piece = layer.items[index]
                if (piece.point.ms < behind) break
                if (step >= piece.hideAt) continue
                if (piece.ribbon) {
                    if (piece.note.kind == NoteKind.AirHold) airHold(canvas, piece.note, step, wallZ)
                    else ribbon(canvas, piece, now, wallZ)
                } else {
                    val z = motion.depth(piece.point, piece.note.kind)
                    if (z in wallZ..40f) marker(canvas, piece, z, step)
                }
            }
        }
        effects.foreground(canvas, step, mirror, settings.showHitEffects)
        canvas.restore()
        hud.draw(canvas, now, speedRow, mirror)
    }

    private fun field(c: Canvas, now: Float, limit: Float, settings: PreviewSettings, wallZ: Float) {
        drawDividers(c, settings.divider, wallZ)
        meshes.draw(c, ChartArt.WALL, 0f, wallZ, 1f, depthScale = 0f)
        for (i in chart.firstBarAfter(now) until chart.bars.size) {
            val ms = chart.bars[i]
            if (ms > limit) break
            val z = motion.barDepth(ms)
            if (z !in wallZ..40f) continue
            meshes.draw(c, ChartArt.BAR, 0f, z, 1f, .03f, camera.barScale(z))
        }
        meshes.draw(c, ChartArt.GOAL, 0f, JUDGE, 4f)
    }

    private fun lift(kind: NoteKind, p: ChartPoint) = when (kind) {
        NoteKind.AirHold -> 15.724f
        NoteKind.AirSlide, NoteKind.Crush -> airHeight(p.height)
        else -> 0f
    }

    private fun airHold(c: Canvas, note: ChartNote, step: Int, wallZ: Float) {
        val head = note.points.first()
        val held = step >= ChartClock.judgmentStep(note.kind, head.ms, true)
        // Like airHoldFrame, include both ends even after the head has passed the line.
        var near = motion.depth(head, note.kind)
        var far = near
        for (i in 1..note.points.lastIndex) {
            val point = note.points[i]
            if (i != note.points.lastIndex &&
                (!point.visible || step >= ChartClock.judgmentStep(note.kind, point.ms, false))) continue
            val z = motion.depth(point, note.kind)
            near = maxOf(near, z)
            far = minOf(far, z)
        }
        if (held) {
            near = maxOf(near, JUDGE)
            far = minOf(far, JUDGE)
        }
        if (near <= wallZ || far >= 50f || near <= far) return
        val center = camera.worldX((head.left + head.right) * .5f) + .0001f
        meshes.airHold(c, center, head.right - head.left, near, far, wallZ, held)
    }

    private fun ribbon(c: Canvas, piece: Piece, now: Float, wallZ: Float) {
        val a = piece.note.points[piece.index - 1]
        val b = piece.point
        val kind = piece.note.kind
        // Clip in world space, before the perspective divide. During a hold the
        // near end follows the judgement line as the current lane span changes.
        val active = !piece.through && now > a.ms
        val start = if (active) JUDGE else motion.depth(a, kind)
        val end = motion.depth(b, kind)
        if (kind == NoteKind.AirSlide && now > a.ms && now < b.ms) {
            // The current contact stays on the judgment line even across scroll changes.
            val cut = (now - a.ms) / (b.ms - a.ms)
            ribbonPart(c, piece, now, wallZ, start, JUDGE, 0f, cut)
            ribbonPart(c, piece, now, wallZ, JUDGE, end, cut, 1f)
            return
        }
        val t = if (active && b.ms > a.ms) (now - a.ms) / (b.ms - a.ms) else 0f
        ribbonPart(c, piece, now, wallZ, start, end, t, 1f)
    }

    private fun ribbonPart(c: Canvas, piece: Piece, now: Float, wallZ: Float,
                           start: Float, end: Float, t: Float, through: Float) {
        val a = piece.note.points[piece.index - 1]
        val b = piece.point
        val kind = piece.note.kind
        if (maxOf(start, end) < wallZ || minOf(start, end) > 50f) return
        var z0 = start.coerceIn(wallZ, 50f)
        var z1 = end.coerceIn(wallZ, 50f)
        var u = if (start == z0) t else lerp(t, through, (z0 - start) / (end - start))
        var v = if (end == z1) through else lerp(t, through, (z1 - start) / (end - start))
        var h = if (piece.through) (lerp(a.height, b.height, u) - 1f) * 3.8934999f else lift(kind, a)
        var h2 = if (piece.through) (lerp(a.height, b.height, v) - 1f) * 3.8934999f else lift(kind, b)
        // The depth window alone cannot clip tall AIR paths. Intersect the camera
        // near plane (W = 1) before dividing, keeping the ground shadow independent.
        if (piece.through && piece.layer != 28) {
            val w0 = camera.w(z0, h)
            val w1 = camera.w(z1, h2)
            if (w0 < 1f && w1 < 1f) return
            if (w0 < 1f || w1 < 1f) {
                val fraction = (1f - w0) / (w1 - w0)
                val cut = lerp(u, v, fraction)
                val depth = lerp(z0, z1, fraction)
                val height = lerp(h, h2, fraction)
                if (w0 < 1f) {
                    u = cut
                    z0 = depth
                    h = height
                } else {
                    v = cut
                    z1 = depth
                    h2 = height
                }
            }
        }
        val l = camera.worldX(lerp(a.left, b.left, u))
        val r = camera.worldX(lerp(a.right, b.right, u))
        val l2 = camera.worldX(lerp(a.left, b.left, v))
        val r2 = camera.worldX(lerp(a.right, b.right, v))
        val nearV = lerp(piece.startV, piece.endV, u)
        val farV = lerp(piece.startV, piece.endV, v)
        if (kind == NoteKind.AirSlide) {
            val variant = when (piece.note.color) {
                "green" -> 0
                "pink" -> 1
                else -> 2
            }
            val x = (l + r) * .5f
            val x2 = (l2 + r2) * .5f
            val half = (r - l) * .5f
            val half2 = (r2 - l2) * .5f
            val ground = half * ringScale(h)
            val ground2 = half2 * ringScale(h2)
            val head = piece.note.points.first()
            val origin = camera.worldX((head.left + head.right) * .5f)
            fun tex(edge: Float) = (edge - origin) * .325f + .5f
            if (piece.layer == 28) {
                meshes.band(c, 10, x - ground, x + ground, z0, 0f,
                    x2 - ground2, x2 + ground2, z1, 0f, 64, nearV, farV, tex(l), tex(r), tex(l2), tex(r2))
                return
            }
            meshes.band(c, 2 + variant, x - half * .75f, x + half * .75f, z0, h,
                x2 - half2 * .75f, x2 + half2 * .75f, z1, h2,
                if (now >= head.ms) 80 else 27, nearV, farV, tex(l), tex(r), tex(l2), tex(r2))
            meshes.band(c, 7 + variant, x - 1.96f, x + 1.96f, z0, h,
                x2 - 1.96f, x2 + 1.96f, z1, h2, 255, nearV, farV)
            return
        }
        val x = (l + r) * .5f
        val x2 = (l2 + r2) * .5f
        fun pulseGain() = if (now >= piece.note.points.first().ms)
            .5f + .25f * kotlin.math.sin((meshes.frame * .05f % 1f) * 6.2831855f) else 0f
        when (kind) {
            NoteKind.Hold -> {
                // Keep the original texture span when the head passes the judgment line.
                fun body(alpha: Int) = meshes.band(c, 0, l, r, z0, h, l2, r2, z1, h2,
                    alpha, 1f - nearV, 1f - farV, additive = true)
                body(255)
                val gain = pulseGain()
                if (gain > 0f) body((gain * 255).toInt())
            }
            NoteKind.Slide -> meshes.slide(c, l, r, z0, l2, r2, z1, nearV, farV, pulseGain(), piece.note.ncl)
            NoteKind.Crush -> {
                val row = ladderRows[piece.note.color] ?: ladderRows.getValue("default")
                val half = if (piece.note.color.isEmpty() || piece.note.color == "default") 1.96f else .98f
                meshes.band(c, 5, x - half, x + half, z0, h, x2 - half, x2 + half, z1, h2, 255, row, row)
            }
            else -> Unit
        }
    }

    private val ladderRows = listOf("default", "red", "orange", "yellow", "lime", "green", "aqua", "cyan",
        "darkgreen", "blue", "purple", "violet", "pink", "gray", "black").zip(
        listOf(1042281188, 1064829767, 1063779513, 1062730937, 1061682361, 1060633785, 1059585209,
            1058538311, 1057488057, 1055917710, 1053817202, 1051723406, 1049622898, 1036026640,
            1023275968).map(Float::fromBits)).toMap()

    private fun marker(c: Canvas, piece: Piece, z: Float, step: Int) {
        val note = piece.note
        val p = piece.point
        val head = piece.index == 0
        val center = camera.worldX((p.left + p.right) * .5f)
        val width = p.right - p.left
        val tail = piece.index == note.points.lastIndex && note.attachedAir
        val exFamily = if (piece.alternate) 113 else 97
        val family = when (note.kind) {
            NoteKind.Tap -> if (note.ex) exFamily else 81
            NoteKind.Hold -> when {
                head -> if (note.ex) exFamily else 49
                tail -> 289
                else -> 65
            }
            NoteKind.Slide -> when {
                head -> if (note.ex) exFamily else if (note.ncl) 49 else 17
                tail -> 289
                note.ncl -> 65
                else -> 33
            }
            NoteKind.Flick -> 129
            NoteKind.Mine -> 145
            NoteKind.Air -> when (note.direction) {
                "upleft", "upright" -> 177
                "down" -> 193
                "downleft", "downright" -> 209
                else -> 161
            }
            NoteKind.AirHold -> if (head) 161 else 357
            NoteKind.AirSlide -> if (head) 161 else 357
            NoteKind.Crush -> if (head) 407 else 389
        }
        val mirror = note.direction == "upleft" || note.direction == "downright"
        val elevated = note.kind == NoteKind.AirHold || note.kind == NoteKind.AirSlide
        val lift = if (head && elevated) 0f else lift(note.kind, p)
        val slot = (width + .999f).toInt().coerceIn(1, 16) - 1
        if (head && note.kind == NoteKind.AirHold) meshes.draw(c, 306, center, z, 1f)
        if (piece.layer == 28) {
            meshes.draw(c, 373 - slot, center, z, width, lift, heightScale = lift / 15.724f)
            return
        }
        val sy = if (head && note.kind == NoteKind.AirSlide) (p.height - 1f) / 4f else 1f
        // Reference mine motion: spawn at frame 1, +1 per 120 Hz step, wrapping at 49. The note
        // model's electric rim and spark material passes sample uvc/ntt_dmg with this clock.
        val mineClock = if (note.kind == NoteKind.Mine) {
            val lookAheadMs = motion.lookAheadMs()
            val spawnStep = ChartClock.stepAt((p.ms - lookAheadMs).coerceAtLeast(0f))
            val frame = Math.floorMod(step - spawnStep + 1, MINE_CLOCK_UPPER)
            frame - .5f
        } else null
        meshes.draw(c, family - slot, center, z, if (mirror) -width else width, lift,
            depthScale = if (elevated || note.kind == NoteKind.Crush) 1f else 1.3f, heightScale = sy,
            clockOverride = mineClock)
    }

    private fun ringScale(height: Float) =
        .65f + (1f - height.coerceIn(0f, 15.574f) * .06420958f) * .100000024f

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private companion object {
        const val MINE_CLOCK_UPPER = 49
    }
}
