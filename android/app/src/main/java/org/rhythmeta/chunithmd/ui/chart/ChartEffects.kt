package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.rhythmeta.chunithmd.shared.chart.NoteKind
import org.rhythmeta.chunithmd.shared.chart.PreviewChart
import org.rhythmeta.chunithmd.shared.chart.ChartClock

/** Authored animation samples retain world depth. Projection and placement are per frame. */
internal class HitArt(input: InputStream) {
    class Batch(data: DataInputStream, precision: Float) {
        val texture = data.readInt()
        val mask = data.readInt()
        lateinit var shader: Shader
        var plane: Bitmap? = null
        val additive = data.readInt() != 0
        val size = data.readInt()
        val xyz = FloatArray(size * 3)
        val uv = FloatArray(size * 2)
        val color = IntArray(size * 2)

        init {
            for (i in 0 until size) {
                for (j in 0..2) xyz[i * 3 + j] = data.readShort() / precision
                uv[i * 2] = data.readShort() / 1024f
                uv[i * 2 + 1] = data.readShort() / 1024f
                color[i] = data.readInt().rotateRight(8)
            }
        }
    }

    val clips = arrayOfNulls<List<List<Batch>>>(61)
    val maxVertices: Int

    init {
        val textures = input.use {
            val data = DataInputStream(GZIPInputStream(it).buffered(65536))
            val version = data.readInt()
            check(version == 0x48495432 || version == 0x48495433) // HIT2 or HIT3
            repeat(data.readInt()) {
                val id = data.readInt()
                // HIT3 stores the reciprocal coordinate scale for each clip.
                val precision = if (version == 0x48495433) data.readInt().toFloat() else 256f
                clips[id] = List(data.readInt()) { List(data.readInt()) { Batch(data, precision) } }
            }
            List(data.readInt()) {
                val bytes = ByteArray(data.readInt())
                data.readFully(bytes)
                // Each 4096 sheet has 8x8 cells. Decode the next mip to bound Android memory.
                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this)
                    inSampleSize = if (outWidth >= 4096) 2 else 1
                    inJustDecodeBounds = false
                }
                checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            }.also { check(data.read() == -1) }
        }
        val shaders = textures.map { BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
        val masked = mutableMapOf<Triple<Int, Int, Float>, Shader>()
        var largest = 0
        for (clip in clips.filterNotNull()) for (frame in clip) for (batch in frame) {
            val bitmap = textures[batch.texture]
            val base = shaders[batch.texture]
            // AIR curtains repeat their primary texture across the note, while
            // the second UV channel maps one full mask across the entire span.
            batch.shader = if (batch.mask < 0) base else {
                val span = batch.uv[4]
                masked.getOrPut(Triple(batch.texture, batch.mask, span)) {
                    val mask = textures[batch.mask]
                    val layer = BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    layer.setLocalMatrix(Matrix().apply {
                        setScale(span * bitmap.width / mask.width, bitmap.height.toFloat() / mask.height)
                    })
                    ComposeShader(base, layer, BlendMode.MODULATE)
                }
            }
            largest = maxOf(largest, batch.size)
            for (i in 0 until batch.size) {
                batch.uv[2 * i] *= bitmap.width.toFloat()
                batch.uv[2 * i + 1] *= bitmap.height.toFloat()
            }
        }
        // Planar EX strips cover a large depth range. Their UVs need perspective
        // correction instead of independent linear interpolation on each triangle.
        for (id in 14..21) for (frame in clips[id].orEmpty()) for (batch in frame) {
            if (batch.size != 6 || batch.mask >= 0 || (0..5).any { batch.color[it] != -1 }) continue
            val image = textures[batch.texture]
            val w = image.width.toFloat()
            val h = image.height.toFloat()
            if (batch.uv.contentEquals(floatArrayOf(0f,0f, 0f,h, w,0f, w,0f, 0f,h, w,h))) batch.plane = image
        }
        maxVertices = largest
    }
}

internal class ChartEffects(private val art: HitArt, private val camera: PlayCamera, chart: PreviewChart) {
    private val plan = ChartEffectPlan(chart)
    private val slides = chart.notes.filter { it.kind == NoteKind.Slide }.map { note ->
        val start = ChartClock.judgmentStep(NoteKind.Slide, note.points.first().ms, true) + 2
        val end = ChartClock.judgmentStep(NoteKind.Slide, note.points.last().ms, false)
        Triple(start, end, note.points)
    }.sortedBy { it.first }

    fun curtains(canvas: Canvas, step: Int, mirror: Boolean) {
        for (id in 14..21) plan.forEachActive(id, step) { event ->
            val resource = if (!mirror) id else when (id) {
                17, 19 -> id + 1
                18, 20 -> id - 1
                else -> id
            }
            play(canvas, resource, step - event.start, 0f)
        }
    }

    fun foreground(canvas: Canvas, step: Int, mirror: Boolean, showHitEffects: Boolean) {
        if (!showHitEffects && !showJudge) return
        val players = if (showHitEffects) plan.foreground else labels
        for (id in players) plan.forEachActive(id, step) { event ->
            val point = event.hit.point
            val x = camera.worldX((point.left + point.right) * .5f)
            // Mirroring moves the label with its lane but keeps it readable.
            val scale = if (mirror && (id == 25 || id == 26)) -1f else event.scale
            play(canvas, id, step - event.start, x, scale, event.lift, event.depth)
        }
        if (showHitEffects) slideKeep(canvas, step)
    }

    private fun slideKeep(canvas: Canvas, step: Int) {
        val now = step * .5f
        for ((start, end, points) in slides) {
            if (step <= start) break
            if (step >= end) continue
            val index = points.indexOfFirst { it.ms * .06f > now }
            if (index < 1) continue
            val a = points[index - 1]
            val b = points[index]
            val before = now - a.ms * .06f
            val after = b.ms * .06f - now
            val center = ((a.left + a.right) * after + (b.left + b.right) * before) * .5f / (before + after)
            play(canvas, 44, 1 + (step - start - 1) % 324, camera.worldX(center))
        }
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val xy = FloatArray(art.maxVertices * 2)
    private val planeMatrix = Matrix()
    private val corners = FloatArray(8)
    private val planeUv = FloatArray(8)

    private val labels = intArrayOf(25, 26)
    var showJudge = true
    var judgePosition = 0
    private val judgeOffsets = floatArrayOf(0f, -40f, -80f, -100f)

    private fun play(canvas: Canvas, id: Int, step: Int, x: Float, scale: Float = 1f, lift: Float = 0f,
                     depthOffset: Float = 0f) {
        val text = id == 25 || id == 26
        if (text && !showJudge) return
        val offset = if (text) depthOffset + judgeOffsets[judgePosition] else depthOffset
        val frame = art.clips[id]?.getOrNull(step) ?: return
        for (batch in frame) {
            val p = batch.xyz
            for (i in 0 until batch.size) {
                val z = p[i * 3 + 2] + offset
                val y = p[i * 3 + 1] + lift
                xy[2 * i] = camera.x(x + scale * p[3 * i], z, y)
                xy[2 * i + 1] = camera.y(z, y)
            }
            paint.shader = batch.shader
            paint.blendMode = if (batch.additive) BlendMode.PLUS else BlendMode.SRC_OVER
            val plane = batch.plane
            if (plane != null) {
                xy.copyInto(corners, 0, 0, 6)
                xy.copyInto(corners, 6, 10, 12)
                batch.uv.copyInto(planeUv, 0, 0, 6)
                batch.uv.copyInto(planeUv, 6, 10, 12)
                if (planeMatrix.setPolyToPoly(planeUv, 0, corners, 0, 4)) {
                    paint.shader = null
                    canvas.drawBitmap(plane, planeMatrix, paint)
                    continue
                }
            }
            canvas.drawVertices(Canvas.VertexMode.TRIANGLES, batch.size * 2, xy, 0, batch.uv, 0,
                batch.color, 0, null, 0, 0, paint)
        }
    }
}
