package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import kotlin.math.abs
import kotlin.math.roundToInt

/** Per-viewport scratch space. Decoded bitmaps and source vertices stay read-only. */
private const val MINE_FIRE_DROP = 2f
private const val AIR_MAX_VERTICES = 256

internal class ChartMeshes(private val art: ChartArt, private val camera: PlayCamera) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shaders = mutableMapOf<Bitmap, BitmapShader>()
    private val xy = FloatArray(art.models.values.maxOf { model -> model.parts.maxOf { it.uv.size } })
    private val animated = FloatArray(xy.size)
    var frame = 0f
    private val source = FloatArray(8)
    private val bandColors = IntArray(8)
    // Canvas has no back-face culling. Keep only one winding for the center line
    // as well as the body and ground so translucent texels blend once.
    private val airForward = shortArrayOf(3, 0, 1, 3, 1, 2)
    private val airReverse = shortArrayOf(3, 1, 0, 3, 2, 1)
    private val bandPlane = Matrix()
    private val transform = FloatArray(9)
    private val quad = shortArrayOf(0, 1, 2, 0, 2, 3)
    private val airLift = art.models.getValue(307).parts.first().xyz[1]
    private val airXy = FloatArray(AIR_MAX_VERTICES * 2)
    private val airUv = FloatArray(AIR_MAX_VERTICES * 2)
    private val airColors = IntArray(AIR_MAX_VERTICES)
    private val airShaders = mutableMapOf<Bitmap, AirHoldShader?>()
    private val airCut = mutableMapOf<Pair<Bitmap, Int>, Bitmap>()
    private val airU = FloatArray(4)
    private val airPersp = floatArrayOf(
        .96209365f, 57.87713f - .27271944f * airLift,
        1.1145637f, 175.07939f - 3.9319334f * airLift,
    )
    private val airScale = floatArrayOf(camera.horizontalScale, camera.height * .5f)
    // One input triangle clips to at most four vertices. Reuse this scratch
    // storage for every strip drawn by this viewport.
    private val vx = FloatArray(3)
    private val vz = FloatArray(3)
    private val vu = FloatArray(3)
    private val vv = FloatArray(3)
    private val vc = IntArray(3)
    private val va = FloatArray(3)
    private val ox = FloatArray(4)
    private val oz = FloatArray(4)
    private val ou = FloatArray(4)
    private val ov = FloatArray(4)
    private val oc = IntArray(4)
    private val inside = BooleanArray(3)
    private val airStyle = FloatArray(4)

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
            val sourceBitmap = part.bitmap
            // The AIR HOLD top cap (model 306) shares the belt line material. Its vertex alpha is
            // applied by drawVertices, so only the texture-alpha part of the test is approximated
            // here; the belt strips below evaluate the full material in AirHoldShader.
            val chain = art.chains[sourceBitmap]
            val bitmap = if (chain != null && chain.alphaRef > 0) {
                cutBitmap(sourceBitmap, 255, chain.alphaRef)
            } else {
                sourceBitmap
            }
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
        val lift = airLift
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
            val chain = art.chains[part.bitmap]
            val vertices = buildAirStrip(
                part, center, sx, near, depthScale, wallZ, alpha, chain?.alphaRef ?: 0,
            )
            if (vertices == 0) return
            val shader = chain?.let { chainFor(part.bitmap, it) }
            if (shader != null && chain != null && c.isHardwareAccelerated) {
                fitAirUv(part, center, sx, near, depthScale, airU)
                airStyle[0] = alpha / 255f
                airStyle[1] = chain.lodBias
                airStyle[2] = chain.alphaRef / 255f
                airStyle[3] = 0f
                shader.bind(airU, airPersp, airScale, airStyle)
                // The runtime shader receives the plane coordinates through the vertex
                // texture array; Skia evaluates it per fragment and still applies vertex colour.
                try {
                    c.drawVertices(Canvas.VertexMode.TRIANGLES, vertices * 2, airXy, 0, airXy, 0,
                        airColors, 0, null, 0, 0, shader.paint)
                    return
                } catch (_: RuntimeException) {
                    // A software Canvas rejects RuntimeShader. Remember that and use the
                    // bitmap fallback for the rest of this renderer's lifetime.
                    airShaders[part.bitmap] = null
                }
            }
            // Pre-AGSL hosts keep the hardware Canvas path with a thresholded copy of the
            // level-zero texture. It approximates the alpha test but has no LOD bias.
            val bitmap = if (chain != null) cutBitmap(part.bitmap, alpha, chain.alphaRef) else part.bitmap
            paint.shader = shaders.getOrPut(bitmap) {
                BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
            paint.blendMode = BlendMode.SRC_OVER
            paint.alpha = alpha
            c.drawVertices(Canvas.VertexMode.TRIANGLES, vertices * 2, airXy, 0, airUv, 0,
                airColors, 0, null, 0, 0, paint)
            paint.alpha = 255
        }
        strip(324 - width.toInt().coerceIn(1, 16), width, if (held) 80 else 27)
        strip(307, 1f, 255)
        c.restore()
    }

    private fun chainFor(bitmap: Bitmap, chain: ChartArt.Chain): AirHoldShader? {
        if (Build.VERSION.SDK_INT < 33) return null
        if (airShaders.containsKey(bitmap)) return airShaders[bitmap]
        val created = AirHoldShader.create(chain.levels)
        airShaders[bitmap] = created
        return created
    }

    private fun cutBitmap(bitmap: Bitmap, stripAlpha: Int, alphaRef: Int): Bitmap =
        airCut.getOrPut(bitmap to stripAlpha) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            val w = copy.width
            val h = copy.height
            val pixels = IntArray(w * h)
            copy.getPixels(pixels, 0, w, 0, 0, w, h)
            var changed = false
            for (i in pixels.indices) {
                val alpha = pixels[i] ushr 24
                if (alpha * stripAlpha <= alphaRef * 255) {
                    pixels[i] = 0
                    changed = true
                }
            }
            if (changed) copy.setPixels(pixels, 0, w, 0, 0, w, h)
            copy.setHasMipMap(false)
            copy
        }

    /** Fits the linear texel-per-world mapping of a belt mesh: u = u0 + du·X, v = v0 + dv·Z. */
    private fun fitAirUv(
        part: ChartArt.Part, center: Float, sx: Float, near: Float, depthScale: Float, out: FloatArray,
    ) {
        val xyz = part.xyz
        val uv = part.uv
        val count = uv.size / 2
        var a = 0
        var b = -1
        for (i in 1 until count) {
            if (abs(xyz[i * 3] - xyz[a * 3]) > .00001f) {
                b = i
                break
            }
        }
        if (b < 0) {
            out[0] = uv[0]
            out[1] = 0f
        } else {
            val xa = center + xyz[a * 3] * sx
            val xb = center + xyz[b * 3] * sx
            val ua = uv[a * 2]
            val ub = uv[b * 2]
            val du = (ub - ua) / (xb - xa)
            out[0] = ua - du * xa
            out[1] = du
        }
        a = 0
        b = -1
        for (i in 1 until count) {
            if (abs(xyz[i * 3 + 2] - xyz[a * 3 + 2]) > .00001f) {
                b = i
                break
            }
        }
        if (b < 0) {
            out[2] = uv[1]
            out[3] = 0f
        } else {
            val za = near + xyz[a * 3 + 2] * depthScale
            val zb = near + xyz[b * 3 + 2] * depthScale
            val va = uv[a * 2 + 1]
            val vb = uv[b * 2 + 1]
            val dv = (vb - va) / (zb - za)
            out[2] = va - dv * za
            out[3] = dv
        }
    }

    /**
     * Builds the belt triangles in plane coordinates (world X, world Z), clipping each triangle
     * against the vertex-alpha part of `vertexAlpha · stripAlpha > alphaRef`. The texture alpha
     * part of the test is evaluated in the shader for the gradient line texture.
     */
    private fun buildAirStrip(
        part: ChartArt.Part, center: Float, sx: Float, near: Float, depthScale: Float, wallZ: Float,
        stripAlpha: Int, alphaRef: Int,
    ): Int {
        val xyz = part.xyz
        val uv = part.uv
        val colors = part.colors
        val indices = part.indices
        val threshold = alphaRef / 255f
        val strip = stripAlpha / 255f
        var out = 0
        fun emit(x: Float, z: Float, u: Float, v: Float, color: Int) {
            if (out >= AIR_MAX_VERTICES) return
            airXy[out * 2] = x
            airXy[out * 2 + 1] = z
            airUv[out * 2] = u
            airUv[out * 2 + 1] = v
            airColors[out] = color
            out++
        }
        var k = 0
        while (k + 2 < indices.size) {
            for (n in 0..2) {
                val index = indices[k + n].toInt()
                vx[n] = center + xyz[index * 3] * sx
                vz[n] = (near + xyz[index * 3 + 2] * depthScale).coerceIn(wallZ, 50f)
                vu[n] = uv[index * 2]
                vv[n] = uv[index * 2 + 1]
                vc[n] = colors?.getOrNull(index) ?: -1
                va[n] = (Color.alpha(vc[n]) / 255f) * strip
                inside[n] = va[n] > threshold
            }
            k += 3
            if (alphaRef <= 0) {
                for (n in 0..2) emit(vx[n], vz[n], vu[n], vv[n], vc[n])
                continue
            }
            if (inside[0] && inside[1] && inside[2]) {
                for (n in 0..2) emit(vx[n], vz[n], vu[n], vv[n], vc[n])
                continue
            }
            if (!inside[0] && !inside[1] && !inside[2]) continue
            var count = 0
            for (i in 0..2) {
                val prev = (i + 2) % 3
                if (inside[prev] != inside[i]) {
                    val t = ((threshold - va[prev]) / (va[i] - va[prev])).coerceIn(0f, 1f)
                    ox[count] = vx[prev] + (vx[i] - vx[prev]) * t
                    oz[count] = vz[prev] + (vz[i] - vz[prev]) * t
                    ou[count] = vu[prev] + (vu[i] - vu[prev]) * t
                    ov[count] = vv[prev] + (vv[i] - vv[prev]) * t
                    oc[count] = mixColor(vc[prev], vc[i], t)
                    count++
                }
                if (inside[i]) {
                    ox[count] = vx[i]
                    oz[count] = vz[i]
                    ou[count] = vu[i]
                    ov[count] = vv[i]
                    oc[count] = vc[i]
                    count++
                }
            }
            for (i in 1 until count - 1) {
                emit(ox[0], oz[0], ou[0], ov[0], oc[0])
                emit(ox[i], oz[i], ou[i], ov[i], oc[i])
                emit(ox[i + 1], oz[i + 1], ou[i + 1], ov[i + 1], oc[i + 1])
            }
        }
        return out
    }

    private fun mixColor(a: Int, b: Int, t: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        return Color.argb(
            mix(Color.alpha(a), Color.alpha(b)),
            mix(Color.red(a), Color.red(b)),
            mix(Color.green(a), Color.green(b)),
            mix(Color.blue(a), Color.blue(b)),
        )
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
        val air = id in 2..4 || id in 7..10
        if (air) {
            // Parameterize the sloping plane by (world X, segment fraction). The third
            // matrix row restores clip W, so Skia interpolates U in perspective.
            val w0 = camera.w(z, h)
            val w1 = camera.w(z2, h2)
            val y0 = camera.y(z, h) * w0
            val y1 = camera.y(z2, h2) * w1
            transform[0] = camera.horizontalScale
            transform[1] = camera.width * .5f * (w1 - w0)
            transform[2] = camera.width * .5f * w0
            transform[3] = 0f
            transform[4] = y1 - y0
            transform[5] = y0
            transform[6] = 0f
            transform[7] = w1 - w0
            transform[8] = w0
            bandPlane.setValues(transform)
            xy[0] = l2
            xy[1] = 1f
            xy[2] = r2
            xy[3] = 1f
            xy[4] = r
            xy[5] = 0f
            xy[6] = l
            xy[7] = 0f
            c.save()
            c.concat(bandPlane)
        } else {
            xy[0] = camera.x(l2, z2, h2)
            xy[1] = camera.y(z2, h2)
            xy[2] = camera.x(r2, z2, h2)
            xy[3] = xy[1]
            xy[4] = camera.x(r, z, h)
            xy[5] = camera.y(z, h)
            xy[6] = camera.x(l, z, h)
            xy[7] = xy[5]
        }
        paint.shader = shaders.getOrPut(bitmap) {
            BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        paint.blendMode = if (additive) BlendMode.PLUS else BlendMode.SRC_OVER
        bandColors.fill((alpha shl 24) or 0xffffff)
        val indexArray = when {
            air -> if (z2 > z) airForward else airReverse
            else -> quad
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, 8, xy, 0, source, 0, bandColors, 0,
            indexArray, 0, indexArray.size, paint)
        if (air) c.restore()
    }
}
