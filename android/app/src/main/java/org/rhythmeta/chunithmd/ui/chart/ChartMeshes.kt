package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader

/** Per-viewport scratch space. Decoded bitmaps and source vertices stay read-only. */
private const val MINE_FIRE_DROP = 2f

internal class ChartMeshes(private val art: ChartArt, private val camera: PlayCamera) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shaders = mutableMapOf<Bitmap, BitmapShader>()
    private val xy = FloatArray(art.models.values.maxOf { model -> model.parts.maxOf { it.uv.size } })
    private val animated = FloatArray(xy.size)
    var frame = 0f
    private val source = FloatArray(8)
    private val bandColors = IntArray(8)
    private val quad = shortArrayOf(0, 1, 2, 0, 2, 3)

    fun draw(c: Canvas, id: Int, center: Float, z: Float, width: Float, lift: Float = 0f, depthScale: Float = 1f,
             heightScale: Float = 1f, clockOverride: Float? = null) {
        val model = art.models.getValue(id)
        val sx = width / model.units
        for (part in model.parts) {
            val xyz = part.xyz
            var j = 0
            var i = 0
            // Positive world Y is up on screen: subtract so the mine electric/spark passes sit a
            // little deeper into the note body instead of floating above its top edge.
            val fireDrop = if (id in 130..145 && part.animation != null) MINE_FIRE_DROP else 0f
            while (i < xyz.size) {
                val x = center + xyz[i++] * sx
                val y = lift - fireDrop + xyz[i++] * heightScale
                val depth = z + xyz[i++] * depthScale
                xy[j++] = camera.x(x, depth, y)
                xy[j++] = camera.y(depth, y)
            }
            paint.blendMode = if (part.additive) BlendMode.PLUS else BlendMode.SRC_OVER
            val bitmap = part.bitmap
            paint.shader = shaders.getOrPut(bitmap) {
                val mode = if (id != ChartArt.WALL) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
                BitmapShader(bitmap, mode, mode)
            }
            val track = part.animation
            val uv = if (track == null) part.uv else {
                val clock = clockOverride ?: if (id in 178..209) frame * .4f else frame
                val sample = ((clock + .5f) * 10f + .5f).toInt() % (track.size / 4 - 1) * 4
                val dx = track[sample] * bitmap.width
                val dy = track[sample + 1] * bitmap.height
                for (k in part.uv.indices step 2) {
                    animated[k] = part.uv[k] * track[sample + 2] + dx
                    animated[k + 1] = part.uv[k + 1] * track[sample + 3] + dy
                }
                animated
            }
            c.drawVertices(Canvas.VertexMode.TRIANGLES, j, xy, 0, uv, 0, part.colors, 0,
                part.indices, 0, part.indices.size, paint)
        }
    }

    // Project the whole horizontal AIR HOLD plane, so Skia interpolates the narrow
    // repeating stripes in world space instead of stretching each screen triangle.
    private val airPlane by lazy {
        val lift = art.models.getValue(307).parts.first().xyz[1]
        val plane = floatArrayOf(-32f, -460f, 32f, -460f, 32f, 0f, -32f, 0f)
        val screen = FloatArray(8)
        for (i in plane.indices step 2) {
            screen[i] = camera.x(plane[i], plane[i + 1], lift)
            screen[i + 1] = camera.y(plane[i + 1], lift)
        }
        Matrix().apply { check(setPolyToPoly(plane, 0, screen, 0, 4)) }
    }

    fun airHold(c: Canvas, center: Float, width: Float, near: Float, far: Float, wallZ: Float, held: Boolean) {
        c.save()
        c.concat(airPlane)
        val depthScale = (near - far) * .25f
        fun strip(id: Int, units: Float, alpha: Int) {
            val model = art.models.getValue(id)
            val part = model.parts.single()
            val sx = units / model.units
            // Both textures have identical rows. Clip each depth row separately
            // to keep the model's faded end from following the camera clip plane.
            var j = 0
            for (i in part.xyz.indices step 3) {
                xy[j++] = center + part.xyz[i] * sx
                xy[j++] = (near + part.xyz[i + 2] * depthScale).coerceIn(wallZ, 50f)
            }
            paint.shader = shaders.getOrPut(part.bitmap) {
                BitmapShader(part.bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
            paint.blendMode = BlendMode.SRC_OVER
            paint.alpha = alpha
            c.drawVertices(Canvas.VertexMode.TRIANGLES, j, xy, 0, part.uv, 0, part.colors, 0,
                part.indices, 0, part.indices.size, paint)
        }
        strip(324 - width.toInt().coerceIn(1, 16), width, if (held) 80 else 27)
        strip(307, 1f, 255)
        c.restore()
    }

    // Split the inner 70% from the two faded edges on changing-width slides.
    // Short depth intervals also bound Canvas's affine UV interpolation error.
    fun slide(c: Canvas, l: Float, r: Float, z: Float, l2: Float, r2: Float, z2: Float,
              v: Float, v2: Float, gain: Float, ncl: Boolean) {
        val bodyTexture = if (ncl) 0 else 1
        val slices = 1 + (kotlin.math.abs(z - z2) / 32f).toInt()
        var left = l
        var right = r
        var depth = z
        var uv = v
        for (i in 1..slices) {
            val t = i.toFloat() / slices
            val nextL = l + (l2 - l) * t
            val nextR = r + (r2 - r) * t
            val nextZ = z + (z2 - z) * t
            val nextV = v + (v2 - v) * t
            val center = (left + right) * .5f
            val nextCenter = (nextL + nextR) * .5f
            val inner = (right - left) * .35f
            val nextInner = (nextR - nextL) * .35f
            fun body(a: Float, b: Float, a2: Float, b2: Float, u: Float, u2: Float) {
                band(c, bodyTexture, a, b, depth, 0f, a2, b2, nextZ, 0f, 255, uv, nextV, u, u2, u, u2, true)
                if (gain > 0f) band(c, bodyTexture, a, b, depth, 0f, a2, b2, nextZ, 0f,
                    (gain * 255).toInt(), uv, nextV, u, u2, u, u2, true)
            }
            if (inner == nextInner) {
                body(left, right, nextL, nextR, 0f, 1f)
            } else {
                body(left, center - inner, nextL, nextCenter - nextInner, 0f, .15f)
                body(center - inner, center + inner, nextCenter - nextInner, nextCenter + nextInner, .15f, .85f)
                body(center + inner, right, nextCenter + nextInner, nextR, .85f, 1f)
            }
            if (!ncl) band(c, 6, center - 2f, center + 2f, depth, 0f, nextCenter - 2f, nextCenter + 2f, nextZ, 0f,
                255, uv, nextV)
            if (gain > 0f) band(c, 11, left, right, depth, 0f, nextL, nextR, nextZ, 0f, 32, uv, nextV)
            left = nextL
            right = nextR
            depth = nextZ
            uv = nextV
        }
    }

    // The end widths can differ, and the air strip repeats across lanes. The
    // original UVs belong to each vertex, not to the bounding rectangle.
    fun band(c: Canvas, id: Int, l: Float, r: Float, z: Float, h: Float,
             l2: Float, r2: Float, z2: Float, h2: Float, alpha: Int = 255,
             v: Float = 1f, v2: Float = 0f, uL: Float = 0f, uR: Float = 1f,
             uL2: Float = 0f, uR2: Float = 1f, additive: Boolean = false) {
        val bitmap = art.bands[id]
        source[0] = uL2 * bitmap.width
        source[1] = v2 * bitmap.height
        source[2] = uR2 * bitmap.width
        source[3] = source[1]
        source[4] = uR * bitmap.width
        // A CRUSH tint samples a single row. Skia drops triangles with
        // singular UVs, so give the row a sub-texel span.
        source[5] = if (v == v2) source[1] + 1f / 1024f else v * bitmap.height
        source[6] = uL * bitmap.width
        source[7] = source[5]
        xy[0] = camera.x(l2, z2, h2)
        xy[1] = camera.y(z2, h2)
        xy[2] = camera.x(r2, z2, h2)
        xy[3] = xy[1]
        xy[4] = camera.x(r, z, h)
        xy[5] = camera.y(z, h)
        xy[6] = camera.x(l, z, h)
        xy[7] = xy[5]
        paint.shader = shaders.getOrPut(bitmap) {
            BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        paint.blendMode = if (additive) BlendMode.PLUS else BlendMode.SRC_OVER
        bandColors.fill((alpha shl 24) or 0xffffff)
        c.drawVertices(Canvas.VertexMode.TRIANGLES, 8, xy, 0, source, 0, bandColors, 0, quad, 0, 6, paint)
    }
}
