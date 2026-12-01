package org.rhythmeta.chunithmd.ui.constanttable

import org.rhythmeta.chunithmd.shared.localization.tr

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import android.util.Log
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.CatalogFilters
import org.rhythmeta.chunithmd.shared.ChunithmScoreRules
import org.rhythmeta.chunithmd.shared.ConstantTableEntry
import org.rhythmeta.chunithmd.shared.ConstantTablePosterBucket
import org.rhythmeta.chunithmd.shared.ConstantTablePosterFilter
import org.rhythmeta.chunithmd.shared.ConstantTablePosterStats
import org.rhythmeta.chunithmd.shared.ConstantTableSection
import org.rhythmeta.chunithmd.shared.constantTablePosterChainBuckets
import org.rhythmeta.chunithmd.shared.constantTablePosterComboBuckets
import org.rhythmeta.chunithmd.shared.constantTablePosterDifficultyBuckets
import org.rhythmeta.chunithmd.shared.constantTablePosterFilterSeparator
import org.rhythmeta.chunithmd.shared.constantTablePosterFilters
import org.rhythmeta.chunithmd.shared.constantTablePosterRankBuckets
import org.rhythmeta.chunithmd.shared.constantTablePosterSections
import org.rhythmeta.chunithmd.shared.constantTablePosterStarBuckets
import org.rhythmeta.chunithmd.shared.constantTablePosterStats

/**
 * Native Canvas port of the approved constant-table preview (`web-preview/constant-table`).
 *
 * The canvas is laid out at 1460 logical pixels and rasterised at 3840 px wide; every coordinate
 * below mirrors `DESIGN.md` and the web renderer. Android and iOS render the same picture, so
 * geometry must be updated in all three places together.
 */
internal object ConstantTableImageExporter {
    suspend fun renderToCache(
        context: Context,
        rangeLabel: String,
        sections: List<ConstantTableSection>,
        includeScores: Boolean,
        localJacketPath: (String) -> String?,
        darkTheme: Boolean,
        filterSettings: CatalogFilters = CatalogFilters(),
        version: String = "",
        serverLabel: String = "",
        worldsEnd: Boolean = false,
    ): File? = withContext(Dispatchers.Default) {
        try {
            val posterSections = constantTablePosterSections(sections, includeScores)
            val entries = posterSections.flatMap(ConstantTableSection::entries)
            val stats = constantTablePosterStats(entries)
            val labels = Labels(
                title = if (worldsEnd) tr("WE 定数表") else tr("定数表"),
                charts = tr("谱面总数"),
                groups = if (worldsEnd) tr("星级组") else tr("定数组"),
                songs = tr("收录歌曲"),
                generated = tr("生成日期"),
                played = tr("已游玩 {0} / {1}", stats.playedCount, stats.chartCount),
                ranks = tr("RANK 分布"),
                combo = tr("FC / AJ 分布"),
                chain = tr("FULL CHAIN 分布"),
                difficulty = tr("难度分布"),
                filters = tr("筛选谱面"),
                unplayed = tr("未游玩"),
                noScores = tr("暂无成绩"),
                empty = tr("此筛选组合下暂无谱面"),
            )
            val renderer = Renderer(
                rangeLabel = rangeLabel,
                sections = posterSections,
                stats = stats,
                includeScores = includeScores,
                localJacketPath = localJacketPath,
                darkTheme = darkTheme,
                labels = labels,
                versionLine = if (worldsEnd) {
                    listOf("WORLD'S END", serverLabel).filter(String::isNotBlank).joinToString(" · ")
                } else {
                    listOf(version, serverLabel).filter(String::isNotBlank).joinToString(" · ")
                },
                filterParts = constantTablePosterFilters(filterSettings),
                worldsEnd = worldsEnd,
                assets = context.assets,
            )
            val bitmap = renderer.render()
            try {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        Bitmap.CompressFormat.WEBP
                    }
                    val prefix = if (worldsEnd) "we-constant-table" else "constant-table"
                    val name = "$prefix-${rangeLabel.replace('~', '-')}-${if (darkTheme) "dark" else "light"}.webp"
                    File(context.cacheDir, "constant-table").apply { mkdirs() }
                        .resolve(name)
                        .also { destination ->
                            destination.outputStream().use { output ->
                                check(bitmap.compress(format, WEBP_QUALITY, output))
                            }
                        }
                }
            } finally {
                bitmap.recycle()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: OutOfMemoryError) {
            Log.e("ConstantTableExporter", "Not enough memory to render constant table", error)
            null
        } catch (error: Exception) {
            Log.e("ConstantTableExporter", "Could not render constant table", error)
            null
        }
    }

    private data class Labels(
        val title: String,
        val charts: String,
        val groups: String,
        val songs: String,
        val generated: String,
        val played: String,
        val ranks: String,
        val combo: String,
        val chain: String,
        val difficulty: String,
        val filters: String,
        val unplayed: String,
        val noScores: String,
        val empty: String,
    )

    private data class Bucket(val label: String, val count: Int, @ColorInt val color: Int)

    private data class FilterPart(
        val label: String,
        val value: String,
        val labelWidth: Float,
        val valueWidth: Float,
    )

    private class Renderer(
        private val rangeLabel: String,
        private val sections: List<ConstantTableSection>,
        private val stats: ConstantTablePosterStats,
        private val includeScores: Boolean,
        private val localJacketPath: (String) -> String?,
        private val darkTheme: Boolean,
        private val labels: Labels,
        private val versionLine: String,
        private val filterParts: List<ConstantTablePosterFilter>,
        private val worldsEnd: Boolean,
        private val assets: AssetManager,
    ) {
        private val palette = Palette(darkTheme)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        private val typefaces = HashMap<Int, Typeface>()
        private val entries = sections.flatMap(ConstantTableSection::entries)
        private val dateLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT))
        private val rangeText = if (worldsEnd) "★1–5" else rangeLabel.replace('~', '–')

        private val filterLeft: Float by lazy {
            max(127f, 44f + measure(labels.filters, 11f, 650) + 24f)
        }
        private val filterLines: List<List<FilterPart>> by lazy { wrapFilterParts() }
        private val headerHeight = if (filterLines.isEmpty()) 248f else 304f + (filterLines.size - 1) * 19f
        private val sectionsTop = headerHeight + 26f
        private val height = posterHeight()
        private val outputScale = minOf(
            OUTPUT_SCALE,
            MAX_WEBP_EDGE / height,
            sqrt(MAX_OUTPUT_PIXELS / (WIDTH * height)),
        )

        fun render(): Bitmap {
            val bitmap = createBitmap(
                (WIDTH * outputScale).roundToInt().coerceAtLeast(1),
                (height * outputScale).roundToInt().coerceAtLeast(1),
            )
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.background)
            canvas.scale(outputScale, outputScale)
            drawHeader(canvas)
            var top = sectionsTop
            sections.forEach { section ->
                drawSection(canvas, section, top)
                top += sectionHeight(section.entries.size)
            }
            if (sections.isEmpty()) {
                drawEmptyState(canvas)
                top += EMPTY_STATE_HEIGHT
            }
            drawFooter(canvas, top)
            return bitmap
        }

        // --- Header -------------------------------------------------------------------------

        private fun drawHeader(canvas: Canvas) {
            canvas.save()
            canvas.clipRect(0f, 0f, WIDTH, headerHeight)
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                1212f,
                116f,
                1000f,
                intArrayOf(palette.headerGlow, palette.header),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, WIDTH, headerHeight, paint)
            paint.shader = null
            drawText(
                canvas,
                entries.size.toString(),
                1414f,
                181f,
                205f,
                withAlpha(palette.accent, .045f),
                800,
                Paint.Align.RIGHT,
                tracking = -14f,
            )
            canvas.restore()

            // The rings belong to the header wash and continue past it; draw them before the
            // foreground text so the range and title always stay on top.
            drawRings(canvas)
            drawText(canvas, labels.title, 43f, 112f, 64f, palette.primary, 750, tracking = -2f, maxWidth = 700f)
            drawText(canvas, versionLine, 44f, 140f, 10f, palette.secondary, maxWidth = 900f)
            drawText(canvas, if (worldsEnd) "WORLD'S END" else "CHART CONSTANT", 1415f, 47f, 10f, palette.accent, 600, Paint.Align.RIGHT, 2.5f)
            val rangeSize = min(94f, 600f / max(1f, measure(rangeText, 94f, 800)) * 94f)
            drawText(canvas, rangeText, 1415f, 135f, rangeSize, palette.primary, 800, Paint.Align.RIGHT, -6f)
            line(canvas, 44f, 165f, 1416f, 165f, palette.line)

            if (worldsEnd) drawWeAccentDot(canvas, 49f, 198f, 3.5f) else circle(canvas, 49f, 198f, 3.5f, palette.green)
            drawText(canvas, entries.size.toString(), 62f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.charts, 62f, 226f, 9f, palette.secondary, maxWidth = 135f)
            line(canvas, 200f, 187f, 200f, 227f, palette.line)
            val groupCount = if (sections.isEmpty()) "0" else sections.size.toString().padStart(2, '0')
            drawText(canvas, groupCount, 231f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.groups, 231f, 226f, 9f, palette.secondary, maxWidth = 105f)
            line(canvas, 340f, 187f, 340f, 227f, palette.line)
            val primaryValue = if (includeScores) {
                val percent = if (entries.isEmpty()) 0.0 else stats.playedCount * 100.0 / entries.size
                String.format(Locale.ROOT, "%.1f%%", percent)
            } else {
                stats.songCount.toString()
            }
            drawText(canvas, primaryValue, 372f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(
                canvas,
                if (includeScores) labels.played else labels.songs,
                372f,
                226f,
                9f,
                palette.secondary,
                maxWidth = 195f,
            )
            if (includeScores) {
                drawDistribution(canvas, labels.ranks, 580f, 380f, rankBuckets(entries))
                if (stats.playedCount == 0) drawText(canvas, labels.noScores, 580f, 223f, 9f, palette.subtle)
                drawDistribution(canvas, labels.combo, 1002f, 194f, comboBuckets(entries))
                drawDistribution(canvas, labels.chain, 1222f, 194f, chainBuckets(entries))
            } else {
                line(canvas, 514f, 187f, 514f, 227f, palette.line)
                drawText(canvas, dateLabel, 546f, 206f, 30f, palette.primary, 750, tracking = -.8f)
                drawText(canvas, labels.generated, 546f, 226f, 9f, palette.secondary)
                drawDistribution(
                    canvas,
                    if (worldsEnd) tr("星级分布") else labels.difficulty,
                    900f,
                    516f,
                    if (worldsEnd) starBuckets(entries) else difficultyBuckets(entries),
                )
            }
            if (filterLines.isNotEmpty()) drawFilterSummary(canvas)
        }

        private fun drawFilterSummary(canvas: Canvas) {
            line(canvas, 44f, 248f, 1416f, 248f, palette.line)
            drawText(canvas, labels.filters, 44f, 280f, 11f, palette.primary, 650, maxWidth = 150f)
            filterLines.forEachIndexed { row, parts ->
                var cursor = filterLeft
                val baseline = 280f + 19f * row
                parts.forEach { part ->
                    val labelText = if (part.value.isEmpty()) part.label else part.label + constantTablePosterFilterSeparator()
                    drawText(canvas, labelText, cursor, baseline, 10f, palette.secondary, 500)
                    if (part.value.isNotEmpty()) {
                        drawText(
                            canvas,
                            part.value,
                            cursor + part.labelWidth,
                            baseline,
                            10f,
                            palette.primary,
                            600,
                            maxWidth = RIGHT_EDGE - (cursor + part.labelWidth),
                        )
                    }
                    cursor += part.labelWidth + part.valueWidth + FILTER_GAP
                }
            }
        }

        private fun wrapFilterParts(): List<List<FilterPart>> {
            if (filterParts.isEmpty()) return emptyList()
            val separator = constantTablePosterFilterSeparator()
            val lines = mutableListOf<MutableList<FilterPart>>()
            var current = mutableListOf<FilterPart>()
            var cursor = filterLeft
            filterParts.forEach { part ->
                val label = if (part.value.isEmpty()) part.label else part.label + separator
                val labelWidth = measure(label, 10f, 500)
                if (current.isNotEmpty() && cursor + labelWidth > RIGHT_EDGE) {
                    lines += current
                    current = mutableListOf()
                    cursor = filterLeft
                }
                val maxValueWidth = max(0f, RIGHT_EDGE - cursor - labelWidth)
                val valueWidth = if (part.value.isEmpty()) 0f else min(measure(part.value, 10f, 600), maxValueWidth)
                if (current.isNotEmpty() && cursor + labelWidth + valueWidth > RIGHT_EDGE) {
                    lines += current
                    current = mutableListOf()
                    cursor = filterLeft
                }
                val finalMaxValue = max(0f, RIGHT_EDGE - cursor - labelWidth)
                val finalValueWidth = if (part.value.isEmpty()) 0f else min(measure(part.value, 10f, 600), finalMaxValue)
                current += FilterPart(part.label, part.value, labelWidth, finalValueWidth)
                cursor += labelWidth + finalValueWidth + FILTER_GAP
            }
            if (current.isNotEmpty()) lines += current
            return lines
        }

        private fun drawRings(canvas: Canvas) {
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = .8f
            listOf(230f to .15f, 271f to .10f, 315f to .06f).forEach { (radius, alpha) ->
                paint.color = withAlpha(palette.accent, alpha)
                canvas.drawCircle(1288f, 80f, radius, paint)
            }
            paint.style = Paint.Style.FILL
        }

        // --- Distributions ------------------------------------------------------------------

        private fun drawDistribution(canvas: Canvas, title: String, x: Float, width: Float, buckets: List<Bucket>) {
            drawText(canvas, title, x, 188f, 9f, palette.secondary, 600, maxWidth = width)
            val track = RectF(x, 199f, x + width, 206f)
            fillRoundRect(canvas, track, palette.line, 3.5f)
            var offset = 0f
            canvas.withClip(Path().apply { addRoundRect(track, 3.5f, 3.5f, Path.Direction.CW) }) {
                buckets.forEach { bucket ->
                    val part = if (entries.isEmpty()) 0f else bucket.count.toFloat() / entries.size * width
                    if (part > 0f) {
                        rect(this, x + offset, 199f, part, 7f, bucket.color)
                        line(this, x + offset, 199f, x + offset, 206f, palette.header, .7f)
                    }
                    offset += part
                }
            }
            var cursor = x
            var baseline = 222f
            buckets.forEach { bucket ->
                val label = "${bucket.label} · ${bucket.count}"
                val advance = measure(label, 8f, 500) + 19f
                if (cursor > x && cursor + advance > x + width) {
                    cursor = x
                    baseline += 13f
                }
                circle(canvas, cursor + 2f, baseline - 3f, 2.2f, bucket.color)
                drawText(canvas, label, cursor + 9f, baseline, 8f, palette.secondary, 500)
                cursor += advance
            }
        }

        private fun rankBuckets(items: List<ConstantTableEntry>): List<Bucket> =
            constantTablePosterRankBuckets(items)
                .filter { it.count > 0 }
                .map { bucket -> Bucket(bucket.label, bucket.count, RANK_COLORS_BY_LABEL.getValue(bucket.label)) }

        private fun comboBuckets(items: List<ConstantTableEntry>): List<Bucket> =
            constantTablePosterComboBuckets(items)
                .map { bucket -> Bucket(bucket.label, bucket.count, COMBO_COLORS.getValue(bucket.label)) }

        private fun chainBuckets(items: List<ConstantTableEntry>): List<Bucket> =
            constantTablePosterChainBuckets(items)
                .map { bucket -> Bucket(tr(bucket.label), bucket.count, CHAIN_COLORS.getValue(bucket.label)) }

        private fun difficultyBuckets(items: List<ConstantTableEntry>): List<Bucket> =
            constantTablePosterDifficultyBuckets(items)
                .filter { it.count > 0 }
                .map { bucket -> Bucket(bucket.label, bucket.count, DIFFICULTY_COLORS.getValue(bucket.label)) }

        private fun starBuckets(items: List<ConstantTableEntry>): List<Bucket> =
            constantTablePosterStarBuckets(items)
                .filter { it.count > 0 }
                .map { bucket -> Bucket(bucket.label, bucket.count, STAR_COLORS.getValue(bucket.label)) }

        private fun drawWeAccentDot(canvas: Canvas, x: Float, y: Float, radius: Float) {
            paint.style = Paint.Style.FILL
            paint.shader = android.graphics.LinearGradient(
                x - radius, y - radius, x + radius, y + radius,
                WE_ACCENT_COLORS, null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(x, y, radius, paint)
            paint.shader = null
        }

        // --- Sections and cards -------------------------------------------------------------

        private fun drawSection(canvas: Canvas, section: ConstantTableSection, top: Float) {
            val sectionHeight = sectionHeight(section.entries.size)
            line(canvas, 44f, top, 1416f, top, palette.line)
            if (worldsEnd) {
                paint.style = Paint.Style.FILL
                paint.shader = android.graphics.LinearGradient(
                    44f, top + 23f, 47f, top + 59f,
                    WE_ACCENT_COLORS, null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(44f, top + 23f, 47f, top + 59f, paint)
                paint.shader = null
            } else {
                fillRoundRect(canvas, RectF(44f, top + 23f, 47f, top + 59f), palette.green, 1.5f)
            }
            drawText(canvas, section.constantLabel, 57f, top + 53f, 35f, palette.primary, 750, tracking = -1.4f)
            drawText(canvas, tr("{0} 张谱面", section.entries.size), 58f, top + 76f, 10f, palette.secondary)
            if (includeScores) drawVerticalRanks(canvas, section.entries, top, sectionHeight)
            section.entries.forEachIndexed { index, entry ->
                drawCell(
                    canvas,
                    entry,
                    172f + index % COLUMNS * COLUMN_PITCH,
                    top + 22f + index / COLUMNS * rowHeight(),
                )
            }
        }

        private fun drawVerticalRanks(canvas: Canvas, items: List<ConstantTableEntry>, top: Float, height: Float) {
            val buckets = rankBuckets(items).toMutableList()
            val unplayed = items.count { it.score == null }
            if (unplayed > 0) buckets += Bucket(labels.unplayed, unplayed, palette.subtle)
            val barY = top + 100f
            val barHeight = height - 112f
            val lineHeight = barHeight / max(1, buckets.size)
            val alignToSegments = buckets.all { it.count.toFloat() / max(1, items.size) * barHeight >= 10f }
            drawText(canvas, "RANK", 58f, top + 92f, 6.5f, palette.secondary, 600, tracking = 1f)
            val track = RectF(58f, barY, 64f, barY + barHeight)
            fillRoundRect(canvas, track, palette.line, 3f)
            var offset = 0f
            buckets.forEachIndexed { index, bucket ->
                val part = if (items.isEmpty()) 0f else bucket.count.toFloat() / items.size * barHeight
                canvas.withClip(Path().apply { addRoundRect(track, 3f, 3f, Path.Direction.CW) }) {
                    rect(this, 58f, barY + offset, 6f, part, bucket.color)
                    line(this, 58f, barY + offset, 64f, barY + offset, palette.background, .6f)
                }
                val fontSize = min(8f, lineHeight * .78f)
                val baseline = if (alignToSegments) {
                    val labelAscent = inkAscent(bucket.label, fontSize, 500)
                    val countAscent = inkAscent(bucket.count.toString(), fontSize, 650)
                    barY + offset + max(labelAscent, countAscent)
                } else {
                    barY + (index + .5f) * lineHeight + 2.7f
                }
                drawText(canvas, bucket.label, 74f, baseline, fontSize, palette.secondary, 500, maxWidth = 59f)
                drawText(canvas, bucket.count.toString(), 146f, baseline, fontSize, palette.primary, 650, Paint.Align.RIGHT)
                offset += part
            }
        }

        private fun drawCell(canvas: Canvas, entry: ConstantTableEntry, x: Float, y: Float) {
            val played = entry.score != null
            val destination = RectF(x, y, x + JACKET_SIZE, y + JACKET_SIZE)
            val jacket = localJacketPath(entry.imageName)?.let(::File)?.let(::decodeSampledBitmap)
            try {
                canvas.withClip(Path().apply { addRoundRect(destination, 6f, 6f, Path.Direction.CW) }) {
                    rect(this, x, y, JACKET_SIZE, JACKET_SIZE, palette.wash)
                    if (jacket != null) {
                        paint.isFilterBitmap = true
                        drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    } else {
                        drawText(this, "♪", x + JACKET_SIZE / 2f, y + 58f, 25f, palette.subtle, 500, Paint.Align.CENTER)
                    }
                    if (includeScores && played) {
                        rect(this, x, y + 75f, JACKET_SIZE, 19f, withAlpha(palette.jacketOverlay, .84f))
                        drawText(
                            this,
                            ChunithmScoreRules.rank(requireNotNull(entry.score)),
                            x + 47f,
                            y + 88.5f,
                            12f,
                            palette.rankOnJacket,
                            800,
                            Paint.Align.CENTER,
                            .5f,
                        )
                    }
                }
            } finally {
                jacket?.recycle()
            }
            drawDifficultyBadge(canvas, entry, x, y)
            drawText(canvas, entry.title, x, y + 110f, 10.2f, palette.primary, 600, maxWidth = JACKET_SIZE)
            if (!includeScores) return
            if (played) {
                drawText(canvas, formatGrouped(requireNotNull(entry.score)), x, y + 129f, 13.3f, palette.primary, 750, tracking = -.35f)
            } else {
                drawText(canvas, labels.unplayed, x, y + 129f, 11f, palette.subtle, 500, maxWidth = JACKET_SIZE)
            }
            if (!played) return
            var badgeX = x
            entry.fullCombo?.takeIf { it.isNotBlank() }?.let { label ->
                val color = when (label) {
                    "AJC" -> 0xFFBF9B58.toInt()
                    "AJ" -> 0xFFB89B3C.toInt()
                    else -> palette.green
                }
                badgeX += drawBadge(canvas, label, badgeX, y + 145f, color) + 4f
            }
            entry.fullChain?.takeIf { it.isNotBlank() }?.let { label ->
                val color = when (label) {
                    "金 FC" -> if (darkTheme) 0xFFE8A957.toInt() else 0xFFC6802E.toInt()
                    else -> 0xFF879FBD.toInt()
                }
                drawBadge(canvas, tr(label), badgeX, y + 145f, color)
            }
        }

        private fun drawDifficultyBadge(canvas: Canvas, entry: ConstantTableEntry, x: Float, y: Float) {
            if (entry.type.equals("we", ignoreCase = true)) {
                val label = entry.difficulty
                val width = measure(label, 7f, 800) + 9f
                val left = x + JACKET_SIZE - width - 4f
                fillRoundRect(canvas, RectF(left, y + 4f, left + width, y + 18f), withAlpha(0xFF17191D.toInt(), .86f), 3f)
                drawText(canvas, label, left + width / 2f, y + 14.2f, 7f, WE_MARKER_INK, 800, Paint.Align.CENTER, .2f)
                return
            }
            val full = entry.difficulty.uppercase(Locale.ROOT)
            val short = DIFFICULTY_SHORT[full] ?: full.take(3)
            val label = if (measure(full, 6.4f, 800) <= 30f) full else short
            val width = measure(label, 6.4f, 800) + 9f
            val left = x + JACKET_SIZE - width - 4f
            fillRoundRect(canvas, RectF(left, y + 4f, left + width, y + 18f), withAlpha(0xFF17191D.toInt(), .86f), 3f)
            drawText(
                canvas,
                label,
                left + width / 2f,
                y + 14.2f,
                6.4f,
                DIFFICULTY_INK[full] ?: palette.primary,
                800,
                Paint.Align.CENTER,
                .2f,
            )
        }

        private fun drawBadge(canvas: Canvas, label: String, x: Float, baseline: Float, @ColorInt color: Int): Float {
            val width = measure(label, 8f, 700) + 9f
            fillRoundRect(canvas, RectF(x, baseline - 10f, x + width, baseline + 4f), withAlpha(color, .10f), 3f)
            drawText(canvas, label, x + 4.5f, baseline, 8f, color, 700)
            return width
        }

        // --- Footer / empty state -----------------------------------------------------------

        private fun drawEmptyState(canvas: Canvas) {
            drawText(canvas, labels.empty, WIDTH / 2f, sectionsTop + 85f, 18f, palette.secondary, 500, Paint.Align.CENTER)
        }

        private fun drawFooter(canvas: Canvas, top: Float) {
            line(canvas, 44f, top + 5f, 1416f, top + 5f, palette.line)
            drawText(canvas, "made with chunithmd", 44f, top + 41f, 12f, palette.accent, 650, tracking = .2f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", 44f, top + 59f, 7.5f, palette.secondary, 500, tracking = 2f)
            drawText(canvas, versionLine, 1416f, top + 40f, 9f, palette.secondary, 500, Paint.Align.RIGHT)
            drawText(canvas, dateLabel, 1416f, top + 58f, 8f, palette.subtle, 500, Paint.Align.RIGHT, .8f)
        }

        // --- Geometry -----------------------------------------------------------------------

        private fun rowHeight(): Float = if (includeScores) 165f else 129f

        private fun sectionHeight(count: Int): Float = ceil(count / COLUMNS.toFloat()) * rowHeight() + 28f

        private fun posterHeight(): Float =
            sectionsTop + sections.sumOf { sectionHeight(it.entries.size).toDouble() }.toFloat() +
                (if (sections.isEmpty()) EMPTY_STATE_HEIGHT else 0f) + FOOTER_HEIGHT

        private fun decodeSampledBitmap(file: File): Bitmap? {
            val target = JACKET_SIZE * outputScale
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= target && bounds.outHeight / (sampleSize * 2) >= target) {
                sampleSize *= 2
            }
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
        }

        private fun centerCropSource(width: Int, height: Int): Rect = if (width > height) {
            val offset = (width - height) / 2
            Rect(offset, 0, offset + height, height)
        } else {
            val offset = (height - width) / 2
            Rect(0, offset, width, offset + width)
        }

        // --- Text and shapes ----------------------------------------------------------------

        private fun drawText(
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
            val content = if (maxWidth == null) value else truncateToWidth(value, maxWidth, size, weight, tracking)
            if (content.isEmpty()) return 0f
            applyText(size, color, weight)
            val width = measureApplied(content, tracking)
            val left = when (align) {
                Paint.Align.RIGHT -> x - width
                Paint.Align.CENTER -> x - width / 2f
                else -> x
            }
            if (tracking == 0f) {
                canvas.drawText(content, left, baseline, paint)
            } else {
                var cursor = left
                val advances = runAdvances(content)
                content.indices.forEach { index ->
                    canvas.drawText(content, index, index + 1, cursor, baseline, paint)
                    cursor += advances[index] + tracking
                }
            }
            return width
        }

        private fun measure(value: String, size: Float, weight: Int, tracking: Float = 0f): Float {
            if (value.isEmpty()) return 0f
            applyText(size, Color.WHITE, weight)
            return measureApplied(value, tracking)
        }

        private fun measureApplied(value: String, tracking: Float): Float =
            if (tracking == 0f) paint.measureText(value) else runAdvances(value).sum() + tracking * value.length

        private fun runAdvances(value: String): FloatArray {
            val advances = FloatArray(value.length)
            paint.getTextRunAdvances(value.toCharArray(), 0, value.length, 0, value.length, false, advances, 0)
            return advances
        }

        private fun truncateToWidth(value: String, maxWidth: Float, size: Float, weight: Int, tracking: Float): String {
            if (maxWidth <= 0f) return ""
            if (measure(value, size, weight, tracking) <= maxWidth) return value
            var low = 0
            var high = value.length
            while (low < high) {
                val middle = ceil((low + high) / 2.0).toInt()
                if (measure(value.take(middle) + "…", size, weight, tracking) <= maxWidth) low = middle else high = middle - 1
            }
            return value.take(low) + "…"
        }

        private fun inkAscent(value: String, size: Float, weight: Int): Float {
            applyText(size, Color.WHITE, weight)
            return -Rect().also { paint.getTextBounds(value, 0, value.length, it) }.top.toFloat()
        }

        private fun applyText(size: Float, @ColorInt color: Int, weight: Int) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            paint.textSize = size
            paint.textAlign = Paint.Align.LEFT
            paint.typeface = typefaceFor(weight)
        }

        private fun typefaceFor(weight: Int): Typeface = typefaces.getOrPut(weight) {
            runCatching {
                val font = Font.Builder(assets, SORA_ASSET).setFontVariationSettings("'wght' $weight").build()
                Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                    .setStyle(FontStyle(weight.coerceIn(1, 1000), FontStyle.FONT_SLANT_UPRIGHT))
                    .setSystemFallback("sans-serif")
                    .build()
            }.getOrNull() ?: Typeface.create("sans-serif", if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        }

        private fun fillRoundRect(canvas: Canvas, rect: RectF, @ColorInt color: Int, radius: Float) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            canvas.drawRoundRect(rect, radius, radius, paint)
        }

        private fun rect(canvas: Canvas, x: Float, y: Float, width: Float, height: Float, @ColorInt color: Int) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            canvas.drawRect(x, y, x + width, y + height, paint)
        }

        private fun circle(canvas: Canvas, x: Float, y: Float, radius: Float, @ColorInt color: Int) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            canvas.drawCircle(x, y, radius, paint)
        }

        private fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, @ColorInt color: Int, width: Float = .8f) {
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.color = color
            paint.strokeWidth = width
            canvas.drawLine(x1, y1, x2, y2, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private class Palette(dark: Boolean) {
        val background = color(if (dark) "#111316" else "#f6f6f6")
        val header = color(if (dark) "#181b20" else "#f1f1f1")
        val headerGlow = color(if (dark) "#252b33" else "#e8e8e8")
        val primary = color(if (dark) "#eef0f2" else "#292929")
        val secondary = color(if (dark) "#9a9fa9" else "#898989")
        val subtle = color(if (dark) "#5d646f" else "#b6b6b6")
        val line = color(if (dark) "#2c3139" else "#e0e0e0")
        val accent = color(if (dark) "#b0bbc6" else "#777777")
        val wash = color(if (dark) "#242931" else "#e9e9e9")
        val green = color(if (dark) "#91b39f" else "#75a18e")
        val jacketOverlay = color("#17191d")
        val rankOnJacket = color("#f3ddb0")
    }

    private fun formatGrouped(value: Int): String = String.format(Locale.ROOT, "%,d", value)

    @ColorInt private fun color(value: String): Int = Color.parseColor(value)

    @ColorInt private fun withAlpha(@ColorInt value: Int, alpha: Float): Int =
        Color.argb((alpha * 255f).roundToInt(), Color.red(value), Color.green(value), Color.blue(value))

    private const val WIDTH = 1460f
    private const val RIGHT_EDGE = WIDTH - 44f
    private const val OUTPUT_WIDTH = 3840f
    private const val OUTPUT_SCALE = OUTPUT_WIDTH / WIDTH
    private const val MAX_WEBP_EDGE = 16383f
    private const val MAX_OUTPUT_PIXELS = 56_000_000f
    private const val WEBP_QUALITY = 92
    private const val COLUMNS = 12
    private const val COLUMN_PITCH = 104.5f
    private const val JACKET_SIZE = 94f
    private const val FILTER_GAP = 28f
    private const val EMPTY_STATE_HEIGHT = 195f
    private const val FOOTER_HEIGHT = 88f
    private const val SORA_ASSET = "fonts/Sora.ttf"

    private val RANK_ORDER = listOf("SSS+", "SSS", "SS+", "SS", "S+", "S", "AAA", "AA", "A", "BBB", "BB", "B", "C", "D")
    private val RANK_COLORS = intArrayOf(
        0xFFC28A9E.toInt(), 0xFFC3A164.toInt(), 0xFFA08ABB.toInt(), 0xFF829FC0.toInt(), 0xFF74A79D.toInt(),
        0xFF94A57B.toInt(), 0xFFB39C83.toInt(), 0xFF9D99AD.toInt(), 0xFF879AA8.toInt(), 0xFFA3978F.toInt(),
        0xFF99929E.toInt(), 0xFF878592.toInt(), 0xFF7D8087.toInt(), 0xFF686C74.toInt(),
    )
    private val RANK_COLORS_BY_LABEL = RANK_ORDER.zip(RANK_COLORS.toList()).toMap()

    private val COMBO_COLORS = mapOf(
        "AJC" to 0xFFC2682F.toInt(),
        "AJ" to 0xFFB89B3C.toInt(),
        "FC" to 0xFF6FA578.toInt(),
    )

    private val CHAIN_COLORS = mapOf(
        "金 FC" to 0xFFB09155.toInt(),
        "铂 FC" to 0xFF93A3B6.toInt(),
    )

    private val DIFFICULTY_COLORS = mapOf(
        "BASIC" to 0xFF4EAE79.toInt(),
        "ADVANCED" to 0xFFE2A142.toInt(),
        "EXPERT" to 0xFFE27782.toInt(),
        "MASTER" to 0xFF9D7BCC.toInt(),
        "ULTIMA" to 0xFFBD4B62.toInt(),
    )

    private val DIFFICULTY_INK = mapOf(
        "BASIC" to 0xFF9FDCB1.toInt(),
        "ADVANCED" to 0xFFF2C879.toInt(),
        "EXPERT" to 0xFFF4A3AB.toInt(),
        "MASTER" to 0xFFC9ADEA.toInt(),
        "ULTIMA" to 0xFFF08C9D.toInt(),
    )

    private val STAR_COLORS = mapOf(
        "★1" to 0xFF7FA1A3.toInt(),
        "★2" to 0xFF9AA87E.toInt(),
        "★3" to 0xFFC2A469.toInt(),
        "★4" to 0xFFC08D7A.toInt(),
        "★5" to 0xFFB06A8F.toInt(),
    )

    private val WE_ACCENT_COLORS = intArrayOf(
        0xFF65B94A.toInt(),
        0xFFE6BD31.toInt(),
        0xFFE34A47.toInt(),
        0xFF9A50C9.toInt(),
        0xFF5D5D66.toInt(),
        0xFF4AA8C2.toInt(),
    )

    private val WE_MARKER_INK = 0xFFE6A3C2.toInt()

    private val DIFFICULTY_SHORT = mapOf(
        "BASIC" to "BSC",
        "ADVANCED" to "ADV",
        "EXPERT" to "EXP",
        "MASTER" to "MAS",
        "ULTIMA" to "ULT",
    )
}
