package org.rhythmeta.chunithmd.ui.components

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import androidx.annotation.ColorInt
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val SORA_ASSET = "fonts/Sora.ttf"

/** Per-export paint and font cache shared by the two native poster layouts. */
internal abstract class PosterPainter(private val assets: AssetManager, dark: Boolean) {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val typefaces = HashMap<Int, Typeface>()
    protected val palette = Palette(dark)

    /**
     * Draws [value] and returns the width it occupied, including tracking.
     *
     * Canvas 2D's `letterSpacing` adds the tracking after every character (so it counts
     * toward `measureText`), which is what the right-aligned numbers below rely on.
     */
    protected fun drawText(
        canvas: Canvas,
        value: String,
        x: Float,
        baseline: Float,
        size: Float,
        @ColorInt color: Int,
        weight: Int = 400,
        align: Paint.Align = Paint.Align.LEFT,
        tracking: Float = 0f,
        maxWidth: Float? = null,
    ): Float {
        if (value.isEmpty()) return 0f
        val text = if (maxWidth == null) value else truncateToWidth(value, maxWidth, size, weight, tracking)
        if (text.isEmpty()) return 0f
        applyText(size, color, weight)
        val width = measureApplied(text, tracking)
        val left = when (align) {
            Paint.Align.RIGHT -> x - width
            Paint.Align.CENTER -> x - width / 2f
            else -> x
        }
        drawWithTracking(canvas, text, left, baseline, tracking)
        return width
    }

    protected fun drawWithTracking(canvas: Canvas, text: String, left: Float, baseline: Float, tracking: Float) {
        if (tracking == 0f) {
            canvas.drawText(text, left, baseline, paint)
            return
        }
        val advances = runAdvances(text)
        var cursor = left
        text.indices.forEach { index ->
            canvas.drawText(text, index, index + 1, cursor, baseline, paint)
            cursor += advances[index] + tracking
        }
    }

    /** Sum of shaped advances plus tracking after every character, like Canvas 2D's measureText. */
    private fun measureApplied(text: String, tracking: Float): Float =
        if (tracking == 0f) paint.measureText(text) else runAdvances(text).sum() + tracking * text.length

    protected fun measure(value: String, size: Float, weight: Int, tracking: Float = 0f): Float {
        if (value.isEmpty()) return 0f
        applyText(size, Color.WHITE, weight)
        return measureApplied(value, tracking)
    }

    private fun runAdvances(text: String): FloatArray {
        val advances = FloatArray(text.length)
        paint.getTextRunAdvances(text.toCharArray(), 0, text.length, 0, text.length, false, advances, 0)
        return advances
    }

    private fun truncateToWidth(text: String, maxWidth: Float, size: Float, weight: Int, tracking: Float): String {
        if (maxWidth <= 0f) return ""
        if (measure(text, size, weight, tracking) <= maxWidth) return text
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = ceil((low + high) / 2.0).toInt()
            if (measure(text.take(middle) + "…", size, weight, tracking) <= maxWidth) low = middle else high = middle - 1
        }
        return text.take(low) + "…"
    }

    private fun inkBounds(text: String, size: Float, weight: Int): Rect {
        applyText(size, Color.WHITE, weight)
        return Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    }

    /** Glyph ink above the baseline, like Canvas 2D's `actualBoundingBoxAscent`. */
    protected fun inkAscent(text: String, size: Float, weight: Int): Float = -inkBounds(text, size, weight).top.toFloat()

    /** Glyph ink below the baseline, like Canvas 2D's `actualBoundingBoxDescent`. */
    protected fun inkDescent(text: String, size: Float, weight: Int): Float = inkBounds(text, size, weight).bottom.toFloat()

    /** Vertical centre of the glyph ink relative to the baseline. */
    protected fun inkMid(text: String, size: Float, weight: Int): Float {
        val bounds = inkBounds(text, size, weight)
        return (-bounds.top - bounds.bottom) / 2f
    }

    protected fun applyText(size: Float, color: Int, weight: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = typefaceFor(weight)
    }

    /**
     * Sora carries the Latin and numeric rhythm; Japanese/Chinese titles have no glyphs in
     * it, so the typeface is explicitly paired with the system fallback chain, weighted the
     * same as the run so CJK labels keep their design weight.
     */
    private fun typefaceFor(weight: Int): Typeface = typefaces.getOrPut(weight) {
        runCatching {
            val font = Font.Builder(assets, SORA_ASSET).setFontVariationSettings("'wght' $weight").build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                .setStyle(FontStyle(weight.coerceIn(1, 1000), FontStyle.FONT_SLANT_UPRIGHT))
                .setSystemFallback("sans-serif")
                .build()
        }.getOrNull() ?: Typeface.create("sans-serif", if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    protected fun fillRoundRect(canvas: Canvas, rect: RectF, @ColorInt color: Int, radius: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    protected fun fillCircle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
    }

    protected fun strokeLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, strokeWidth: Float = 1f) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.color = color
        paint.strokeWidth = strokeWidth
        canvas.drawLine(x1, y1, x2, y2, paint)
        paint.style = Paint.Style.FILL
    }

    protected class Palette(dark: Boolean) {
        val background = if (dark) 0xFF111316.toInt() else 0xFFF6F6F6.toInt()
        val header = if (dark) 0xFF181B20.toInt() else 0xFFF1F1F1.toInt()
        val headerGlow = if (dark) 0xFF252B33.toInt() else 0xFFE8E8E8.toInt()
        val card = if (dark) 0xFF1D2026.toInt() else 0xFFFFFFFF.toInt()
        val primary = if (dark) 0xFFEEF0F2.toInt() else 0xFF292929.toInt()
        val secondary = if (dark) 0xFF9A9FA9.toInt() else 0xFF898989.toInt()
        val subtle = if (dark) 0xFF5D646F.toInt() else 0xFFB6B6B6.toInt()
        val line = if (dark) 0xFF2C3139.toInt() else 0xFFE0E0E0.toInt()
        val accent = if (dark) 0xFFB0BBC6.toInt() else 0xFF777777.toInt()
        val ghost = accent
        val wash = if (dark) 0xFF242931.toInt() else 0xFFE9E9E9.toInt()
        val green = if (dark) 0xFF91B39F.toInt() else 0xFF75A18E.toInt()
        val jacketOverlay = if (dark) 0xDB121214.toInt() else 0xD4222222.toInt()
        val rankOnJacket = 0xFFF3DDB0.toInt()
        val rankOnJacketSoft = 0xFFF3E8CF.toInt()
    }

    protected fun formatGrouped(value: Int): String = String.format(Locale.ROOT, "%,d", value)

    protected fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255f).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))
}
