package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream

/** Immutable play assets shared across difficulty and viewport changes. */
internal class ChartArt private constructor(
    val models: Map<Int, Model>,
    val stage: Bitmap,
    val effects: HitArt,
    val hud: HudArt,
    val jacket: Bitmap?,
    val bands: List<Bitmap>,
) {
    class Model(val units: Float, val parts: List<Part>)
    class Part(
        val bitmap: Bitmap,
        val animation: FloatArray?,
        val additive: Boolean,
        val xyz: FloatArray,
        val uv: FloatArray,
        val colors: IntArray?,
        val indices: ShortArray,
    )

    companion object {
        const val FILE = "chart/play.cha"
        const val BAR = -2
        const val GOAL = -3
        const val WALL = -4
        const val STAGE = "chart/1001.png"

        fun load(jacketPath: String? = null, open: (String) -> InputStream): ChartArt {
            // Every chart shares the shrine backdrop and stone field, including charts without a stage ID.
            val background = open(STAGE).use { checkNotNull(android.graphics.BitmapFactory.decodeStream(it)) }
            val jacket = jacketPath?.let { android.graphics.BitmapFactory.decodeFile(it) }
            return read(open(FILE), background, HitArt(open("chart/hit.cha")), jacket)
        }

        private fun read(input: InputStream, background: Bitmap, effects: HitArt, jacket: Bitmap?): ChartArt = input.use {
            val data = DataInputStream(GZIPInputStream(it).buffered())
            check(data.readInt() == 0x43484134) // CHA4, see scripts/pack-chart-art.mjs
            val textures = List(data.readInt()) { data.texture() }
            val tracks = List(data.readInt()) { FloatArray(data.readInt()) { data.readFloat() } }
            val models = buildMap {
                repeat(data.readInt()) {
                    val id = data.readInt()
                    val units = data.readFloat()
                    val parts = List(data.readInt()) { data.part(textures, tracks) }
                    put(id, Model(units, parts))
                }
            }
            val bands = List(data.readInt()) { textures[data.readInt()] }
            val hud = HudArt(data)
            check(data.read() == -1)
            ChartArt(models, background, effects, hud, jacket, bands)
        }

        private fun DataInputStream.texture(): Bitmap {
            val w = readInt()
            val h = readInt()
            val bytes = ByteArray(w * h * 4)
            readFully(bytes)
            val pixels = IntArray(w * h)
            ByteBuffer.wrap(bytes).asIntBuffer().get(pixels)
            // Convert straight RGBA to ARGB and let Android premultiply exactly once.
            for (i in pixels.indices) pixels[i] = pixels[i].rotateRight(8)
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).apply {
                setHasMipMap(true)
            }
        }

        private fun DataInputStream.part(textures: List<Bitmap>, tracks: List<FloatArray>): Part {
            val track = tracks.getOrNull(readInt())
            val bitmap = textures[readInt()]
            val additive = readInt() != 0
            val count = readInt()
            val xyz = FloatArray(count * 3)
            val uv = FloatArray(count * 2)
            // Canvas validates the color array against the coordinate count on some APIs.
            val colors = IntArray(count * 2) { -1 }
            repeat(count) { i ->
                xyz[i * 3] = readFloat()
                xyz[i * 3 + 1] = readFloat()
                xyz[i * 3 + 2] = readFloat()
                uv[i * 2] = readFloat() * bitmap.width
                uv[i * 2 + 1] = readFloat() * bitmap.height
                colors[i] = readInt().rotateRight(8)
            }
            val indices = ShortArray(readInt()) { readInt().toShort() }
            return Part(bitmap, track, additive, xyz, uv, colors.takeUnless { it.all { c -> c == -1 } }, indices)
        }
    }
}
