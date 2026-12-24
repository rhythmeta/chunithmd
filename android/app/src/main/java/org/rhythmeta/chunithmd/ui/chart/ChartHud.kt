package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import java.io.DataInputStream
import java.util.Locale
import org.rhythmeta.chunithmd.shared.chart.PreviewChart
import org.rhythmeta.chunithmd.ui.components.ratingTierGradient

internal class HudArt(data: DataInputStream) {
    class Sprite(val image: Bitmap, val src: Rect, val dst: RectF)
    class Digits(val x: Float, val y: Float, val scale: Float, val spacing: Float,
                 val comma: Float, val group: Int, val width: Float, val height: Float,
                 val commaWidth: Float, val commaHeight: Float, val glyphs: List<Sprite>) {
        inline fun layout(value: Int, emit: (Int, Float, Float, Float, Float) -> Unit) {
            // All four casts use centered pivots. Place the rightmost digit first.
            var right = this.measuredWidth(value) * .5f
            var n = value
            var index = 0
            do {
                val comma = this.group > 0 && index == this.group
                val width = if (comma) this.commaWidth else this.width
                val height = if (comma) this.commaHeight else this.height
                val bottom = this.height * .5f - if (comma) this.comma else 0f
                emit(if (comma) 10 else n % 10, this.x + (right - width) * this.scale, this.y + (bottom - height) * this.scale,
                    this.x + right * this.scale, this.y + bottom * this.scale)
                right -= width
                if (comma) {
                    index = 0
                } else {
                    right -= this.spacing
                    n /= 10
                    index++
                }
            } while (n > 0)
        }

        fun measuredWidth(value: Int): Float {
            var count = 1
            var n = value
            while (n >= 10) {
                count++
                n /= 10
            }
            val separators = if (group > 0) (count - 1) / group else 0
            return count * width + (count - 1) * spacing + separators * commaWidth
        }
    }

    private val images = List(data.readInt()) {
        val bytes = ByteArray(data.readInt())
        data.readFully(bytes)
        checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
    }

    private fun DataInputStream.group() = List(readInt()) {
        Sprite(images[readInt()], Rect(readInt(), readInt(), readInt(), readInt()),
            RectF(readFloat(), readFloat(), readFloat(), readFloat()))
    }

    val fixed = data.group()
    val difficulty = List(data.readInt()) { data.group() }
    val mirror = List(data.readInt()) { data.group() }
    val speed = List(data.readInt()) { data.group() }
    val plus = data.group()
    val digits = List(4) {
        Digits(data.readFloat(), data.readFloat(), data.readFloat(), data.readFloat(), data.readFloat(),
            data.readInt(), data.readFloat(), data.readFloat(), data.readFloat(), data.readFloat(), data.group())
    }
}

internal class ChartHud(
    private val chart: PreviewChart,
    private val art: HudArt,
    private val camera: PlayCamera,
    private val jacket: Bitmap?,
    private val playerName: String = "",
    private val playerRating: Double = 0.0,
) {
    // hud/scene primitive 298 occupies the same rectangle as fallback 297.
    private val jacketBounds = RectF(1373f, 51f, 1489f, 167f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private val level = chart.level.removeSuffix("+").toIntOrNull()

    // hud/scene worldsEndTag uses two triangles sharing the top-right to bottom-left diagonal.
    private val tagPaint by lazy {
        val tile = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        val corners = floatArrayOf(40f, 0f, 0f, 0f, 0f, 40f, 40f, 40f)
        val colors = intArrayOf(0xffc20e7e.toInt(), 0xff1f8514.toInt(), 0xffacb000.toInt(), 0xff28489e.toInt())
        Canvas(tile).drawVertices(Canvas.VertexMode.TRIANGLES, 8, corners, 0, null, 0,
            colors.copyOf(8), 0, shortArrayOf(0, 1, 2, 3, 0, 2), 0, 6, Paint())
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(tile, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 40f
        }
    }

    fun draw(c: Canvas, now: Float, speed: Int, mirror: Boolean) {
        c.save()
        c.scale(camera.width / 1920f, camera.height / 1080f)
        paint.color = 0xff000000.toInt()
        c.drawRect(578f, 36f, 1342f, 176f, paint)
        paint.color = -1
        drawGroup(c, art.difficulty[chart.difficulty])
        drawGroup(c, art.fixed)
        jacket?.let { c.drawBitmap(it, null, jacketBounds, paint) }
        drawGroup(c, art.speed[speed])
        drawGroup(c, art.mirror[if (mirror) 1 else 0])
        if (chart.level.endsWith('+')) drawGroup(c, art.plus)
        // The preview only feeds a combo count into JUSTICE CRITICAL; the other three
        // judgment counts stay zero. The reference interface draws opaque black cover quads
        // for zero counts, hiding those labels entirely (and covering JUSTICE CRITICAL too
        // before the first note).
        val combo = chart.comboAt(now)
        paint.color = 0xff000000.toInt()
        if (combo == 0) c.drawRect(580f, 13f, 830f, 27f, paint)
        c.drawRect(845f, 13f, 995f, 27f, paint)
        c.drawRect(1017f, 13f, 1167f, 27f, paint)
        c.drawRect(1190f, 13f, 1340f, 27f, paint)
        paint.color = -1
        if (level != null) {
            number(c, art.digits[0], level)
        } else if (chart.difficulty == 5 && chart.level.isNotBlank()) {
            // WORLD'S END has no numeric level in the mapping: the level box shows the song's
            // we_kanji tag (passed through PreviewOption.rating into chart.level).
            val metrics = tagPaint.fontMetrics
            c.save()
            c.clipRect(1752f, 62f, 1846f, 120f)
            c.translate(1780f, 73f)
            c.drawText(fitText(chart.level, 84f, tagPaint), 20f, 20f - (metrics.ascent + metrics.descent) / 2f, tagPaint)
            c.restore()
        }
        number(c, art.digits[1], combo)
        number(c, art.digits[2], chart.scoreAt(combo))
        if (combo > 0) number(c, art.digits[3], combo, tint = JUSTICE_CRITICAL_COLOR)
        paint.color = 0xff171717.toInt()
        paint.typeface = Typeface.DEFAULT
        paint.shader = null
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 20f
        c.drawText("NEW COMER", 349f, 73f, paint)
        // Player name is left-aligned right after the baked Lv.** sprites, like the reference
        // nameplate; it is clipped to the same 226-wide slot as the reference raster.
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 32f
        c.save()
        c.clipRect(229f, 77f, 455f, 135f)
        c.drawText(fitText(playerName, 220f), 235f, 130f, paint)
        c.restore()
        // Fill the baked rating placeholder row with the player's rating in rating-section colors.
        val ratingText = String.format(Locale.ROOT, "%.2f", playerRating)
        paint.textSize = 20f
        val metrics = paint.fontMetrics
        val baseline = 163f
        val gradient = ratingTierGradient(playerRating, darkTheme = false)
        val colors = IntArray(gradient.colors.size) { gradient.colors[it].toArgb() }
        val width = paint.measureText(ratingText)
        paint.shader = if (gradient.vertical) {
            LinearGradient(0f, baseline + metrics.ascent, 0f, baseline + metrics.descent,
                colors, null, Shader.TileMode.CLAMP)
        } else {
            LinearGradient(220f, 0f, 220f + width, 0f, colors, null, Shader.TileMode.CLAMP)
        }
        c.drawText(ratingText, 220f, baseline, paint)
        paint.shader = null
        paint.typeface = Typeface.DEFAULT
        paint.textAlign = Paint.Align.LEFT
        c.save()
        c.clipRect(1502f, 120f, 1850f, 173f)
        paint.textSize = 22f
        c.drawText(chart.title, 1504f, 141f, paint)
        paint.textSize = 14f
        c.drawText(chart.artist, 1504f, 164f, paint)
        c.restore()
        c.restore()
    }

    private fun fitText(text: String, maxWidth: Float, paint: Paint = this.paint): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) end--
        return text.substring(0, end) + ellipsis
    }

    private fun drawGroup(c: Canvas, sprites: List<HudArt.Sprite>) {
        for (sprite in sprites) c.drawBitmap(sprite.image, sprite.src, sprite.dst, paint)
    }

    private fun number(c: Canvas, digits: HudArt.Digits, value: Int, tint: Int? = null) {
        val previousFilter = paint.colorFilter
        if (tint != null) paint.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        digits.layout(value) { index, left, top, right, bottom ->
            val sprite = digits.glyphs[index]
            dst.set(left, top, right, bottom)
            c.drawBitmap(sprite.image, sprite.src, dst, paint)
        }
        paint.colorFilter = previousFilter
    }

    private companion object {
        // Number-slot multiply color from the reference HUD scene: JUSTICE CRITICAL digits
        // share the baked label color, unlike the white combo/score digits.
        const val JUSTICE_CRITICAL_COLOR = 0xfff0ca22.toInt()
    }
}
