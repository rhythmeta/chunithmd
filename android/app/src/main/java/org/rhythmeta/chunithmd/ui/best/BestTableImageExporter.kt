package org.rhythmeta.chunithmd.ui.best

import org.rhythmeta.chunithmd.shared.localization.tr

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import org.rhythmeta.chunithmd.R
import org.rhythmeta.chunithmd.shared.BestTableShareEntry
import org.rhythmeta.chunithmd.shared.ChunithmScoreRules
import org.rhythmeta.chunithmd.shared.ClearType
import org.rhythmeta.chunithmd.shared.FullChainType
import org.rhythmeta.chunithmd.shared.FullComboType
import org.rhythmeta.chunithmd.ui.catalog.ULTIMA_STRIPE_STOPS
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Draws the Best 50 poster: a 1460 px logical canvas rendered at 3840 px wide.
 *
 * The geometry, typography and colours are a 1:1 port of `web-preview/b50/poster.js`
 * (spec: `web-preview/b50/DESIGN.md`); the iOS exporter mirrors the same numbers, so
 * every constant here must stay in sync with that prototype instead of being tuned.
 */
internal object BestTableImageExporter {
    suspend fun renderToCache(
        context: Context,
        bestEntries: List<BestTableShareEntry>,
        newEntries: List<BestTableShareEntry>,
        rating: Double,
        bestCount: Int,
        newCount: Int,
        filterDifficulties: List<String>,
        version: String,
        serverLabel: String,
        userName: String?,
        avatarPath: String?,
        darkTheme: Boolean,
        date: LocalDate,
    ): File? = withContext(Dispatchers.IO) {
        runCatching {
            val renderer = Renderer(
                bestEntries = bestEntries,
                newEntries = newEntries,
                rating = rating,
                bestCount = bestCount,
                newCount = newCount,
                filterDifficulties = filterDifficulties,
                version = version,
                serverLabel = serverLabel,
                userName = userName.orEmpty(),
                avatarPath = avatarPath,
                date = date,
                darkTheme = darkTheme,
                appIcon = context.getDrawable(R.mipmap.ic_launcher),
                assets = context.assets,
            )
            val bitmap = renderer.render()
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                // The legacy encoder is lossy at quality 90 on the minimum API 29.
                Bitmap.CompressFormat.WEBP
            }
            // Lossy WebP keeps the 3840 px render while making the file cheap to share.
            File(context.cacheDir, "best-table").apply { mkdirs() }
                .resolve("best-table.webp")
                .also { file ->
                    file.outputStream().use { output -> check(bitmap.compress(format, WEBP_QUALITY, output)) }
                    bitmap.recycle()
                }
        }.getOrNull()
    }

    private class Renderer(
        private val bestEntries: List<BestTableShareEntry>,
        private val newEntries: List<BestTableShareEntry>,
        private val rating: Double,
        private val bestCount: Int,
        private val newCount: Int,
        private val filterDifficulties: List<String>,
        private val version: String,
        private val serverLabel: String,
        private val userName: String,
        private val avatarPath: String?,
        private val date: LocalDate,
        darkTheme: Boolean,
        private val appIcon: Drawable?,
        private val assets: AssetManager,
    ) {
        private val palette = Palette(darkTheme)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        private val typefaces = HashMap<Int, Typeface>()
        private val entries = newEntries + bestEntries
        private val newSection = PosterSection(tr("新曲"), "N$newCount", "NEW RATING", newEntries, newCount, NEW_ACCENT)
        private val oldSection = PosterSection(tr("旧曲"), "B$bestCount", "OLD RATING", bestEntries, bestCount, OLD_ACCENT)
        private val sections = listOf(newSection, oldSection).filter { it.entries.isNotEmpty() }
        private val hasFilter = filterDifficulties.isNotEmpty()
        // Even without a filter the header ends at the filter hairline, keeping the same 12 px
        // below the distribution legend that the 165 rule leaves above it.
        private val headerBlockBottom = if (hasFilter) HEADER_HEIGHT else FILTER_TOP
        private val sectionsTop = headerBlockBottom + SECTION_GAP
        private val height = posterHeight()
        private val dateLabel = date.format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT))
        private val versionLine = listOf(version, serverLabel).filter(String::isNotBlank).joinToString(" · ")

        fun render(): Bitmap {
            val bitmap = createBitmap(OUTPUT_WIDTH, (height * OUTPUT_SCALE).roundToInt())
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.background)
            canvas.scale(OUTPUT_SCALE, OUTPUT_SCALE)
            drawHeader(canvas)
            if (hasFilter) drawFilterSummary(canvas)
            drawRings(canvas)
            var top = sectionsTop
            sections.forEach { section ->
                drawSection(canvas, section, top)
                top += sectionHeight(section.entries.size)
            }
            if (sections.isEmpty()) drawEmptyState(canvas)
            drawFooter(canvas)
            return bitmap
        }

        // --- Header (0 – headerBlockBottom), including the optional filter summary band -----

        private fun drawHeader(canvas: Canvas) {
            canvas.save()
            canvas.clipRect(0f, 0f, LOGICAL_WIDTH, headerBlockBottom)
            // The wash is a radial glow behind the rating, clipped to the whole header block
            // (the filter summary below shares its tint when a filter is active).
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                LOGICAL_WIDTH * 0.83f,
                HEADER_CONTENT_HEIGHT * 0.55f,
                LOGICAL_WIDTH * 0.7f,
                palette.headerGlow,
                palette.header,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, LOGICAL_WIDTH, headerBlockBottom, paint)
            paint.shader = null

            // Oversized slot count, ghosted into the top-right corner.
            drawText(
                canvas,
                entries.size.toString(),
                LOGICAL_WIDTH - 73f,
                198f,
                218f,
                withAlpha(palette.ghost, 0.055f),
                weight = 800,
                align = Paint.Align.RIGHT,
                tracking = -18f,
            )
            canvas.restore()

            drawAvatar(canvas)
            drawText(canvas, userName.trim(), 126f, 86f, 29f, palette.primary, weight = 700, maxWidth = 430f)
            drawText(canvas, versionLine, 126f, 108f, 11f, palette.secondary, weight = 500, maxWidth = 540f)

            drawText(
                canvas,
                tr("玩家 Rating"),
                LOGICAL_WIDTH - 49f,
                58f,
                12f,
                palette.accent,
                weight = 600,
                align = Paint.Align.RIGHT,
                tracking = 2.5f,
            )
            drawRatingValue(canvas)
            strokeLine(canvas, PADDING, 165f, RIGHT_EDGE, 165f, withAlpha(palette.accent, 0.17f))

            drawSummaryPills(canvas)
            drawDistribution(canvas, rankBuckets(entries), tr("RANK 分布"), 558f)
            drawDistribution(canvas, constantBuckets(entries), tr("定数 分布"), 1001f)
        }

        private fun drawAvatar(canvas: Canvas) {
            // The white plate only shows through transparent avatars; the picture itself is
            // cover-fitted into the whole rounded square, so no avatar leaves a border.
            val plate = RectF(PADDING, 54f, PADDING + 64f, 118f)
            fillRoundRect(canvas, plate.left, plate.top, plate.width(), plate.height(), 20f, Color.WHITE)
            val clip = Path().apply { addRoundRect(plate, 20f, 20f, Path.Direction.CW) }
            val avatar = decodeAvatar()
            canvas.withClip(clip) {
                if (avatar != null) {
                    paint.isFilterBitmap = true
                    drawBitmap(avatar, centerCropSource(avatar.width, avatar.height), plate, paint)
                    avatar.recycle()
                } else {
                    appIcon?.let { icon ->
                        icon.setBounds(
                            plate.left.roundToInt(),
                            plate.top.roundToInt(),
                            plate.right.roundToInt(),
                            plate.bottom.roundToInt(),
                        )
                        icon.draw(this)
                    }
                }
            }
        }

        /**
         * Decodes the profile avatar at roughly [AVATAR_TARGET_PX], far more than the 64 pt plate
         * shows at 3840 px. A missing, empty or unreadable file returns null so [drawAvatar]
         * falls back to the app icon.
         */
        private fun decodeAvatar(): Bitmap? {
            val file = avatarPath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf { it.isFile } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= AVATAR_TARGET_PX && bounds.outHeight / (sampleSize * 2) >= AVATAR_TARGET_PX) {
                sampleSize *= 2
            }
            return runCatching {
                BitmapFactory.decodeFile(
                    file.path,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize },
                )
            }.getOrNull()
        }

        private fun drawRatingValue(canvas: Canvas) {
            val text = fixed(rating, 2)
            val size = 94f
            val weight = 800
            val tracking = -5f
            val baseline = 145f
            val width = measure(text, size, weight, tracking)
            val left = LOGICAL_WIDTH - 42f - width
            applyText(size, Color.WHITE, weight)
            paint.shader = LinearGradient(
                left,
                baseline - size * 0.9f,
                left + max(width, 1f),
                baseline,
                ratingGradientColors(rating),
                null,
                Shader.TileMode.CLAMP,
            )
            drawWithTracking(canvas, text, left, baseline, tracking)
            paint.shader = null
        }

        private fun drawSummaryPills(canvas: Canvas) {
            // The pill row and both distribution bars share the band between the header rule
            // (165) and the filter hairline (228), so everything is centred on 196.5.
            val baseline = ROW_CENTRE + inkMid("N20 16.56", 20f, 700)
            fillCircle(canvas, 49f, ROW_CENTRE, 3.5f, NEW_ACCENT)
            drawText(canvas, newSection.badge, 62f, baseline, 20f, NEW_ACCENT, weight = 700)
            drawText(canvas, fixed(sectionAverage(newSection), 2), 120f, baseline, 20f, palette.primary, weight = 700, tracking = -0.5f)
            strokeLine(canvas, 234f, ROW_CENTRE - 10.5f, 234f, ROW_CENTRE + 10.5f, withAlpha(palette.accent, 0.17f))
            fillCircle(canvas, 263f, ROW_CENTRE, 3.5f, OLD_ACCENT)
            drawText(canvas, oldSection.badge, 276f, baseline, 20f, OLD_ACCENT, weight = 700)
            drawText(canvas, fixed(sectionAverage(oldSection), 2), 336f, baseline, 20f, palette.primary, weight = 700, tracking = -0.5f)
        }

        private fun drawDistribution(canvas: Canvas, buckets: List<Bucket>, title: String, positionX: Float) {
            val total = buckets.sumOf(Bucket::count)
            // Legend: 9 px while it fits two rows, 8 px once it needs a third (maimaid's rule).
            val wideLayout = legendItems(buckets, 9f)
            val compact = wideLayout.lastOrNull()?.row?.let { it > 1 } == true
            val items = if (compact) legendItems(buckets, 8f) else wideLayout
            val legendSize = if (compact) 8f else 9f
            val singleRow = items.all { it.row == 0 }
            val legendBaseline = { item: LegendItem -> if (singleRow) 210f else 204f + item.row * 12f }

            // Centre "label + bar + legend" on the pill band so the bar, the pills and the
            // axis between the two rules all sit on the same line.
            val top = minOf(
                LABEL_BASELINE - inkAscent(title, 9f, 600),
                BAR_TOP,
                items.minOfOrNull { legendBaseline(it) - 5.5f } ?: BAR_TOP,
            )
            val bottom = maxOf(
                BAR_TOP + BAR_HEIGHT,
                items.maxOfOrNull { legendBaseline(it) + 0.5f } ?: BAR_TOP,
            )
            val shift = ROW_CENTRE - (top + bottom) / 2f

            canvas.save()
            canvas.translate(0f, shift)
            drawText(canvas, title, positionX, LABEL_BASELINE, 9f, palette.secondary, weight = 600)

            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(RectF(positionX, BAR_TOP, positionX + DISTRIBUTION_WIDTH, BAR_TOP + BAR_HEIGHT), 4f, 4f, Path.Direction.CW) })
            fillRoundRect(canvas, positionX, BAR_TOP, DISTRIBUTION_WIDTH, BAR_HEIGHT, 4f, palette.line)
            var offset = 0f
            buckets.forEachIndexed { index, bucket ->
                val segment = if (index == buckets.lastIndex) DISTRIBUTION_WIDTH - offset else DISTRIBUTION_WIDTH * bucket.count / total
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = bucket.color
                canvas.drawRect(positionX + offset, BAR_TOP, positionX + offset + segment, BAR_TOP + BAR_HEIGHT, paint)
                if (index > 0) strokeLine(canvas, positionX + offset, BAR_TOP, positionX + offset, BAR_TOP + BAR_HEIGHT, palette.header)
                offset += segment
            }
            canvas.restore()

            if (total == 0) {
                // Rank/constant buckets are only empty when the whole profile is empty.
                drawText(canvas, "—", positionX, 210f, 9f, palette.subtle)
                canvas.restore()
                return
            }

            items.forEach { item ->
                val itemBaseline = legendBaseline(item)
                fillCircle(canvas, positionX + item.offset + 2.5f, itemBaseline - 3f, 2.5f, item.color)
                drawText(canvas, item.text, positionX + item.offset + 10f, itemBaseline, legendSize, palette.secondary, weight = 500)
            }
            canvas.restore()
        }

        private fun legendItems(buckets: List<Bucket>, size: Float): List<LegendItem> {
            var row = 0
            var cursor = 0f
            return buckets.map { bucket ->
                val text = "${bucket.key} · ${bucket.count}"
                val itemWidth = 10f + measure(text, size, 500)
                if (cursor > 0f && cursor + itemWidth > DISTRIBUTION_WIDTH) {
                    row += 1
                    cursor = 0f
                }
                LegendItem(text, bucket.color, cursor, row).also { cursor += itemWidth + 13f }
            }
        }

        private fun drawRings(canvas: Canvas) {
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.strokeWidth = 0.8f
            RING_ALPHAS.forEachIndexed { index, alpha ->
                paint.color = withAlpha(palette.accent, alpha)
                canvas.drawCircle(LOGICAL_WIDTH - 165f, 105f, RING_RADII[index], paint)
            }
            paint.style = Paint.Style.FILL
        }

        // --- Filter summary (228 – 292), only drawn when a filter is active ------------------

        private fun drawFilterSummary(canvas: Canvas) {
            strokeLine(canvas, PADDING, FILTER_TOP, RIGHT_EDGE, FILTER_TOP, withAlpha(palette.accent, 0.17f))
            drawText(canvas, tr("筛选成绩"), 58f, 251f, 12f, palette.primary, weight = 650)

            // Row 2: the user's selected difficulty filters, low → high, each in its own colour
            // and with the slashes in the primary text colour (ULTIMA is striped, like the app).
            val rowTwo = 276f
            var cursor = 58f
            cursor += drawText(canvas, tr("难度"), cursor, rowTwo, 9.5f, palette.secondary, weight = 500) + 8f
            filterDifficulties
                .sortedBy { difficultyOrder(it.lowercase(Locale.ROOT)) }
                .forEachIndexed { index, difficulty ->
                    val key = difficulty.lowercase(Locale.ROOT)
                    if (index > 0) cursor += drawText(canvas, " / ", cursor, rowTwo, 11f, palette.primary, weight = 500)
                    cursor += if (key == "ultima") {
                        drawStripedText(canvas, key.uppercase(Locale.ROOT), cursor, rowTwo, 11f, 500)
                    } else {
                        drawText(canvas, key.uppercase(Locale.ROOT), cursor, rowTwo, 11f, difficultyColor(key), weight = 500)
                    }
                }
        }

        // --- Sections ------------------------------------------------------------------------

        private fun drawSection(canvas: Canvas, section: PosterSection, top: Float) {
            val baseline = top + 35f
            val captionBaseline = top + 48f

            // The accent bar and the count pill both hug the ink box of "27 px value +
            // 8 px caption", exactly like the prototype (~33 px tall).
            val groupTop = baseline - inkAscent("0123456789", 27f, 700)
            val groupBottom = captionBaseline + inkDescent("NEW RATING", 8f, 500)
            val groupHeight = groupBottom - groupTop
            val groupCenter = (groupTop + groupBottom) / 2f
            fillRoundRect(canvas, PADDING, groupTop, 4f, groupHeight, 2f, section.accent)

            val titleWidth = measure(section.title, 30f, 700)
            drawText(canvas, section.title, 60f, groupCenter + inkMid(section.title, 30f, 700), 30f, palette.primary, weight = 700)
            val badgeWidth = max(54f, measure(section.badge, 16f, 700) + 20f)
            val badgeLeft = 60f + titleWidth + 15f
            fillRoundRect(canvas, badgeLeft, groupTop, badgeWidth, groupHeight, 7f, withAlpha(section.accent, 0.086f))
            drawText(
                canvas,
                section.badge,
                badgeLeft + badgeWidth / 2f,
                groupCenter + inkMid(section.badge, 16f, 700),
                16f,
                section.accent,
                weight = 700,
                align = Paint.Align.CENTER,
            )

            sectionMetrics(section.entries)?.let { metrics ->
                // Two metrics + the section Rating share a uniform 136 px grid.
                drawText(canvas, fixed(metrics.averageConstant, 2), 1144f, baseline, 15f, palette.secondary, weight = 600, align = Paint.Align.RIGHT)
                drawText(canvas, "AVG. CONSTANT", 1144f, captionBaseline, 7.5f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 0.8f)
                drawText(canvas, formatGrouped(metrics.averageScore), 1280f, baseline, 15f, palette.secondary, weight = 600, align = Paint.Align.RIGHT)
                drawText(canvas, "AVG. SCORE", 1280f, captionBaseline, 7.5f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 0.8f)
            }

            drawText(canvas, fixed(sectionAverage(section), 2), RIGHT_EDGE, baseline, 27f, palette.primary, weight = 700, align = Paint.Align.RIGHT, tracking = -0.5f)
            drawText(canvas, section.caption, RIGHT_EDGE - 1f, captionBaseline, 8f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 1.4f)

            section.entries.forEachIndexed { index, entry ->
                val left = PADDING + (index % COLUMNS) * (CARD_WIDTH + CARD_SPACING)
                val cardTop = top + SECTION_HEADER_HEIGHT + (index / COLUMNS) * ROW_HEIGHT
                drawCard(canvas, entry, left, cardTop)
            }
        }

        private fun drawCard(canvas: Canvas, entry: BestTableShareEntry, left: Float, top: Float) {
            val difficulty = entry.difficulty.lowercase(Locale.ROOT)
            val accent = difficultyColor(difficulty)

            // Cards are flat: the export-size shadow was invisible but cost a blurred redraw.
            fillRoundRect(canvas, left, top, CARD_WIDTH, CARD_HEIGHT, 12f, palette.card)
            strokeRoundRect(canvas, left, top, CARD_WIDTH, CARD_HEIGHT, 12f, palette.line)

            if (difficulty == "ultima") {
                fillRoundRect(canvas, left, top + 14f, 3f, JACKET_SIZE, 1.5f, stripeShader(left, top + 14f, 3f, JACKET_SIZE))
            } else {
                fillRoundRect(canvas, left, top + 14f, 3f, JACKET_SIZE, 1.5f, accent)
            }
            drawJacket(canvas, entry, left + 11f, top + 14f)

            val textLeft = left + 102f
            drawText(canvas, entry.title, textLeft, top + 24f, 12f, palette.primary, weight = 650, maxWidth = CARD_WIDTH - 112f)
            drawText(canvas, formatGrouped(entry.score), textLeft, top + 49f, 20f, palette.primary, weight = 750, tracking = -0.65f)

            // 定数 → chart Rating, the same grammar as maimaid's "14.2 → 319".
            val constantWidth = drawConstantBadge(canvas, entry, difficulty, accent, textLeft, top + 70f)
            val centreY = top + 67f
            drawText(canvas, "→", textLeft + constantWidth + 7f, centreY + inkMid("→", 13f, 800), 13f, palette.primary, weight = 800)
            val ratingText = fixed(entry.rating, 2)
            drawText(canvas, ratingText, textLeft + constantWidth + 26f, centreY + inkMid(ratingText, 14f, 750), 14f, palette.primary, weight = 750)

            drawCardBadges(canvas, entry, textLeft, top + 90f)
        }

        private fun drawJacket(canvas: Canvas, entry: BestTableShareEntry, left: Float, top: Float) {
            val destination = RectF(left, top, left + JACKET_SIZE, top + JACKET_SIZE)
            val jacket = entry.jacketPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            canvas.withClip(Path().apply { addRoundRect(destination, 7f, 7f, Path.Direction.CW) }) {
                paint.style = Paint.Style.FILL
                paint.shader = null
                if (jacket == null) {
                    paint.color = palette.wash
                    drawRect(destination, paint)
                    drawText(this, "♪", left + JACKET_SIZE / 2f, top + 49f, 26f, palette.subtle, weight = 400, align = Paint.Align.CENTER)
                } else {
                    paint.isFilterBitmap = true
                    drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    jacket.recycle()
                }
                // Rank ribbon along the bottom edge; the rank is derived from the score so a
                // stale stored rank can never reach the poster.
                paint.color = palette.jacketOverlay
                drawRect(left, top + JACKET_SIZE - 20f, left + JACKET_SIZE, top + JACKET_SIZE, paint)
                val rank = ChunithmScoreRules.rank(entry.score)
                val rankColor = if (rank == "SSS+") palette.rankOnJacket else palette.rankOnJacketSoft
                drawText(this, rank, left + JACKET_SIZE / 2f, top + JACKET_SIZE - 6f, 12f, rankColor, weight = 800, align = Paint.Align.CENTER, tracking = 0.7f)
            }
        }

        /** 定数 pill: pastel tint for most difficulties, striped plate for ULTIMA. */
        private fun drawConstantBadge(canvas: Canvas, entry: BestTableShareEntry, difficulty: String, accent: Int, left: Float, baseline: Float): Float {
            val text = fixed(entry.constant, 1)
            val width = measure(text, 8f, 700) + 10f
            if (difficulty == "ultima") {
                fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, stripeShader(left, baseline - 10f, width, 14f))
                drawText(canvas, text, left + 5f, baseline, 8f, Color.WHITE, weight = 700)
            } else {
                fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, withAlpha(accent, 0.106f))
                drawText(canvas, text, left + 5f, baseline, 8f, accent, weight = 700)
            }
            return width
        }

        private fun drawCardBadges(canvas: Canvas, entry: BestTableShareEntry, left: Float, baseline: Float) {
            var cursor = left
            // Badge order: CLEAR lamp → FULL COMBO → FULL CHAIN.
            ClearType.fromWire(entry.clear)?.let { lamp ->
                val (foreground, background) = lampTone(lamp)
                cursor += drawBadge(canvas, lamp.displayName, cursor, baseline, foreground, withAlpha(background, 0.094f)) + 4f
            }
            FullComboType.fromWire(entry.fullCombo)?.let { combo ->
                val (foreground, background) = comboTone(combo)
                cursor += drawBadge(canvas, combo.displayName, cursor, baseline, foreground, withAlpha(background, 0.094f)) + 4f
            }
            FullChainType.fromWire(entry.fullChain)?.let { chain ->
                // The chain mark is the least important badge, so it stays an outlined pill.
                drawOutlineBadge(canvas, tr(chain.displayName), cursor, baseline, chainTone(chain).first)
            }
        }

        private fun drawBadge(canvas: Canvas, text: String, left: Float, baseline: Float, foreground: Int, background: Int): Float {
            val width = measure(text, 8f, 700) + 10f
            fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, background)
            drawText(canvas, text, left + 5f, baseline, 8f, foreground, weight = 700)
            return width
        }

        private fun drawOutlineBadge(canvas: Canvas, text: String, left: Float, baseline: Float, color: Int): Float {
            val width = measure(text, 8f, 700) + 10f
            strokeRoundRect(canvas, left + 0.5f, baseline - 9.5f, width - 1f, 13f, 3f, withAlpha(color, 0.42f))
            drawText(canvas, text, left + 5f, baseline, 8f, color, weight = 700)
            return width
        }

        // --- Empty state and footer -----------------------------------------------------------

        private fun drawEmptyState(canvas: Canvas) {
            drawText(canvas, tr("暂无可用的成绩"), LOGICAL_WIDTH / 2f, sectionsTop + 90f, 25f, palette.secondary, weight = 600, align = Paint.Align.CENTER)
            drawText(
                canvas,
                tr("导入成绩或手动记录后再导出 Best 50"),
                LOGICAL_WIDTH / 2f,
                sectionsTop + 128f,
                14f,
                palette.secondary,
                align = Paint.Align.CENTER,
                maxWidth = LOGICAL_WIDTH - 88f,
            )
        }

        private fun drawFooter(canvas: Canvas) {
            val top = height - 78f
            strokeLine(canvas, PADDING, top, RIGHT_EDGE, top, palette.line)
            drawText(canvas, "made with chunithmd", PADDING, top + 35f, 12f, palette.accent, weight = 600, tracking = 0.3f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", PADDING, top + 53f, 7.5f, palette.secondary, weight = 500, tracking = 2f)
            drawText(canvas, versionLine, RIGHT_EDGE, top + 34f, 9f, palette.secondary, weight = 400, align = Paint.Align.RIGHT, maxWidth = 700f)
            drawText(canvas, dateLabel, RIGHT_EDGE, top + 52f, 8f, palette.subtle, weight = 400, align = Paint.Align.RIGHT, tracking = 0.8f)
        }

        // --- Derived values --------------------------------------------------------------------

        private fun posterHeight(): Int {
            val body = if (sections.isEmpty()) {
                EMPTY_STATE_HEIGHT
            } else {
                sections.fold(0f) { sum, section -> sum + sectionHeight(section.entries.size) }
            }
            return (sectionsTop + body + FOOTER_HEIGHT).roundToInt()
        }

        private fun sectionHeight(entryCount: Int): Float =
            SECTION_HEADER_HEIGHT + ((entryCount + COLUMNS - 1) / COLUMNS) * ROW_HEIGHT + SECTION_BOTTOM_PADDING

        /** Mean chart Rating over the section's slots (empty slots count as 0), half-up on hundredths. */
        private fun sectionAverage(section: PosterSection): Double {
            if (section.entries.isEmpty()) return 0.0
            val slots = section.slotCount.coerceAtLeast(1)
            val total = section.entries.sumOf { it.rating }
            val totalHundredths = (total * 100.0).roundToLong()
            return ((totalHundredths + slots / 2) / slots) / 100.0
        }

        private fun sectionMetrics(entries: List<BestTableShareEntry>): SectionMetrics? {
            if (entries.isEmpty()) return null
            return SectionMetrics(
                averageConstant = entries.sumOf { it.constant } / entries.size,
                averageScore = entries.sumOf { it.score } / entries.size.toDouble(),
            )
        }

        private fun rankBuckets(entries: List<BestTableShareEntry>): List<Bucket> {
            val counts = entries.groupingBy { ChunithmScoreRules.rank(it.score) }.eachCount()
            return RANK_ORDER.mapIndexedNotNull { index, rank ->
                counts[rank]?.let { count -> Bucket(rank, count, RANK_COLORS[index]) }
            }
        }

        private fun constantBuckets(entries: List<BestTableShareEntry>): List<Bucket> {
            if (entries.isEmpty()) return emptyList()
            val standard = CONSTANT_BANDS
                .map { band -> Bucket(band.key, entries.count { band.test(it.constant) }, band.color) }
                .filter { it.count > 0 }
            if (standard.size >= 2) return standard
            // A low-rated profile can sit entirely inside "< 13.5"; fall back to bands anchored
            // on its own ceiling so the bar still says something.
            val ceiling = ceil(entries.maxOf { it.constant }).toInt()
            val edges = intArrayOf(ceiling - 1, ceiling - 2, ceiling - 3)
            val bands = listOf(
                ConstantBand("${edges[0]}.0–${edges[0]}.9", { it >= edges[0] }, LOW_CONSTANT_COLORS[0]),
                ConstantBand("${edges[1]}.0–${edges[1]}.9", { it >= edges[1] && it < edges[0] }, LOW_CONSTANT_COLORS[1]),
                ConstantBand("${edges[2]}.0–${edges[2]}.9", { it >= edges[2] && it < edges[1] }, LOW_CONSTANT_COLORS[2]),
                ConstantBand("< ${edges[2]}.0", { it < edges[2] }, LOW_CONSTANT_COLORS[3]),
            )
            return bands
                .map { band -> Bucket(band.key, entries.count { band.test(it.constant) }, band.color) }
                .filter { it.count > 0 }
        }

        // --- Text -----------------------------------------------------------------------------

        /**
         * Draws [value] and returns the width it occupied, including tracking.
         *
         * Canvas 2D's `letterSpacing` adds the tracking after every character (so it counts
         * toward `measureText`), which is what the right-aligned numbers below rely on.
         */
        private fun drawText(
            canvas: Canvas,
            value: String,
            x: Float,
            baseline: Float,
            size: Float,
            color: Int,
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
            val left = if (align == Paint.Align.RIGHT) x - width else if (align == Paint.Align.CENTER) x - width / 2f else x
            drawWithTracking(canvas, text, left, baseline, tracking)
            return width
        }

        private fun drawStripedText(canvas: Canvas, value: String, x: Float, baseline: Float, size: Float, weight: Int): Float {
            applyText(size, Color.WHITE, weight)
            val width = paint.measureText(value)
            paint.shader = LinearGradient(x, 0f, x + max(width, 1f), 0f, ULTIMA_COLORS, ULTIMA_POSITIONS, Shader.TileMode.CLAMP)
            canvas.drawText(value, x, baseline, paint)
            paint.shader = null
            return width
        }

        private fun drawWithTracking(canvas: Canvas, text: String, left: Float, baseline: Float, tracking: Float) {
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

        private fun measure(value: String, size: Float, weight: Int, tracking: Float = 0f): Float {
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
        private fun inkAscent(text: String, size: Float, weight: Int): Float = -inkBounds(text, size, weight).top.toFloat()

        /** Glyph ink below the baseline, like Canvas 2D's `actualBoundingBoxDescent`. */
        private fun inkDescent(text: String, size: Float, weight: Int): Float = inkBounds(text, size, weight).bottom.toFloat()

        /** Vertical centre of the glyph ink relative to the baseline. */
        private fun inkMid(text: String, size: Float, weight: Int): Float {
            val bounds = inkBounds(text, size, weight)
            return (-bounds.top - bounds.bottom) / 2f
        }

        private fun applyText(size: Float, color: Int, weight: Int) {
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

        // --- Shapes and paints ----------------------------------------------------------------

        private fun fillRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, paint)
        }

        private fun fillRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, shader: Shader) {
            paint.style = Paint.Style.FILL
            paint.shader = shader
            canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, paint)
            paint.shader = null
        }

        private fun strokeRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, color: Int, strokeWidth: Float = 0.8f) {
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.color = color
            paint.strokeWidth = strokeWidth
            canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, paint)
            paint.style = Paint.Style.FILL
        }

        private fun fillCircle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            canvas.drawCircle(x, y, radius, paint)
        }

        private fun strokeLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, strokeWidth: Float = 1f) {
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.color = color
            paint.strokeWidth = strokeWidth
            canvas.drawLine(x1, y1, x2, y2, paint)
            paint.style = Paint.Style.FILL
        }

        /** Repeated black/crimson bands, built like the app's repeated ULTIMA linear gradient. */
        private fun stripeShader(x: Float, y: Float, width: Float, height: Float): Shader =
            LinearGradient(x, y + height, x + max(width, height), y, ULTIMA_COLORS, ULTIMA_POSITIONS, Shader.TileMode.CLAMP)

        private fun centerCropSource(width: Int, height: Int): Rect = if (width > height) {
            val offset = (width - height) / 2
            Rect(offset, 0, offset + height, height)
        } else {
            val offset = (height - width) / 2
            Rect(0, offset, width, offset + width)
        }

        // --- Palette and formatting -----------------------------------------------------------

        private class Palette(dark: Boolean) {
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
            val jacketOverlay = if (dark) 0xDB121214.toInt() else 0xD4222222.toInt()
            val rankOnJacket = 0xFFF3DDB0.toInt()
            val rankOnJacketSoft = 0xFFF3E8CF.toInt()
        }

        private data class PosterSection(
            val title: String,
            val badge: String,
            val caption: String,
            val entries: List<BestTableShareEntry>,
            val slotCount: Int,
            val accent: Int,
        )

        private data class SectionMetrics(
            val averageConstant: Double,
            val averageScore: Double,
        )

        private data class Bucket(val key: String, val count: Int, val color: Int)

        private data class LegendItem(val text: String, val color: Int, val offset: Float, val row: Int)

        private fun formatGrouped(value: Double): String = String.format(Locale.ROOT, "%,d", value.roundToInt())

        private fun formatGrouped(value: Int): String = String.format(Locale.ROOT, "%,d", value)

        private fun fixed(value: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", value)

        private fun withAlpha(color: Int, alpha: Float): Int =
            Color.argb((alpha * 255f).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

        private fun difficultyOrder(value: String): Int = DIFFICULTY_ORDER.indexOf(value)

        private fun difficultyColor(value: String): Int = DIFFICULTY_COLORS[value] ?: DIFFICULTY_COLORS.getValue("master")

        private fun ratingTierColor(value: Double): Int = when {
            value >= 13.25 -> 0xFFA8ADB2.toInt()
            value >= 12.0 -> 0xFFB08356.toInt()
            value >= 10.0 -> 0xFFA98AC4.toInt()
            value >= 7.0 -> 0xFFC2837F.toInt()
            value >= 4.0 -> 0xFFC69552.toInt()
            else -> 0xFF85A878.toInt()
        }

        private fun ratingGradientColors(value: Double): IntArray = when {
            value >= 16.0 -> intArrayOf(0xFFD4808D.toInt(), 0xFFC5A76B.toInt(), 0xFF91AF70.toInt(), 0xFF71AAA0.toInt(), 0xFF7F9DB9.toInt(), 0xFFAB8EAE.toInt())
            value >= 15.25 -> intArrayOf(0xFF9DAFBB.toInt(), 0xFFDFE7EC.toInt(), 0xFF8E9DAA.toInt())
            value >= 14.5 -> intArrayOf(0xFFB7944C.toInt(), 0xFFD2B478.toInt(), 0xFFAE8B41.toInt())
            else -> intArrayOf(ratingTierColor(value), ratingTierColor(value))
        }

        private fun lampTone(type: ClearType): Pair<Int, Int> = when (type) {
            ClearType.Catastrophy -> 0xFFA97CC4.toInt() to 0xFFB48CCB.toInt()
            ClearType.Absolute -> 0xFF7F9BC9.toInt() to 0xFF87A3CF.toInt()
            ClearType.Brave -> 0xFF7FA87F.toInt() to 0xFF87AF87.toInt()
            ClearType.Hard -> 0xFFBD9455.toInt() to 0xFFC39A63.toInt()
            ClearType.Clear -> 0xFF86B2C0.toInt() to 0xFF8CB6C3.toInt()
            ClearType.Failed -> 0xFFC98A86.toInt() to 0xFFC9938F.toInt()
        }

        /** AJC orange → AJ gold → FC green, the strength order CHUNITHM players read. */
        private fun comboTone(type: FullComboType): Pair<Int, Int> = when (type) {
            FullComboType.AllJusticeCritical -> 0xFFC2682F.toInt() to 0xFFCA763C.toInt()
            FullComboType.AllJustice -> 0xFFB89B3C.toInt() to 0xFFC0A44E.toInt()
            FullComboType.FullCombo -> 0xFF6FA578.toInt() to 0xFF7CAB84.toInt()
        }

        private fun chainTone(type: FullChainType): Pair<Int, Int> = when (type) {
            FullChainType.FullChain -> 0xFF93A3B6.toInt() to 0xFFA3B2C4.toInt()
            FullChainType.FullChain2 -> 0xFFB09155.toInt() to 0xFFBDA569.toInt()
        }
    }

    // --- Canvas geometry (DESIGN.md §2) ------------------------------------------------------

    private const val OUTPUT_WIDTH = 3840
    private const val LOGICAL_WIDTH = 1460f
    private const val OUTPUT_SCALE = OUTPUT_WIDTH / LOGICAL_WIDTH
    private const val PADDING = 44f
    private const val RIGHT_EDGE = LOGICAL_WIDTH - PADDING
    private const val COLUMNS = 5
    private const val CARD_SPACING = 12f
    private const val CARD_HEIGHT = 108f
    private const val CARD_WIDTH = (LOGICAL_WIDTH - PADDING * 2 - CARD_SPACING * (COLUMNS - 1)) / COLUMNS
    private const val ROW_HEIGHT = CARD_HEIGHT + CARD_SPACING
    private const val JACKET_SIZE = 80f
    private const val AVATAR_TARGET_PX = 256
    private const val WEBP_QUALITY = 90
    private const val HEADER_CONTENT_HEIGHT = 220f
    private const val FILTER_TOP = 228f
    private const val HEADER_HEIGHT = 292f
    private const val SECTION_GAP = 24f
    private const val SECTION_HEADER_HEIGHT = 76f
    private const val SECTION_BOTTOM_PADDING = 12f
    private const val FOOTER_HEIGHT = 100f
    private const val EMPTY_STATE_HEIGHT = 240f
    /** Axis shared by the N/B pills and the two distribution bars: (165 + 228) / 2. */
    private const val ROW_CENTRE = (165f + FILTER_TOP) / 2f
    private const val DISTRIBUTION_WIDTH = 415f
    private const val LABEL_BASELINE = 180f
    private const val BAR_TOP = 187f
    private const val BAR_HEIGHT = 8f

    private val RING_RADII = floatArrayOf(259f, 298f, 344f)
    private val RING_ALPHAS = floatArrayOf(0.25f, 0.16f, 0.1f)

    // --- Palette (DESIGN.md §5) --------------------------------------------------------------

    /** Rose = the current version ("new"), green = everything older. */
    private const val NEW_ACCENT = 0xFFCB907D.toInt()
    private const val OLD_ACCENT = 0xFF75A18E.toInt()

    private const val SORA_ASSET = "fonts/Sora.ttf"

    private val ULTIMA_COLORS = ULTIMA_STRIPE_STOPS.map { it.second.toArgb() }.toIntArray()
    private val ULTIMA_POSITIONS = ULTIMA_STRIPE_STOPS.map { it.first }.toFloatArray()

    private val DIFFICULTY_ORDER = listOf("basic", "advanced", "expert", "master", "ultima")

    /** The poster uses maimaid's muted difficulty scale, not the app's saturated one. */
    private val DIFFICULTY_COLORS = mapOf(
        "basic" to 0xFF4EAE79.toInt(),
        "advanced" to 0xFFE2A142.toInt(),
        "expert" to 0xFFE27782.toInt(),
        "master" to 0xFF9D7BCC.toInt(),
        "ultima" to 0xFFBD4B62.toInt(),
    )

    private val RANK_ORDER = listOf("SSS+", "SSS", "SS+", "SS", "S+", "S", "AAA", "AA", "A", "BBB", "BB", "B", "C", "D")

    private val RANK_COLORS = intArrayOf(
        0xFFC28A9E.toInt(), 0xFFC3A164.toInt(), 0xFFA08ABB.toInt(), 0xFF829FC0.toInt(), 0xFF74A79D.toInt(),
        0xFF94A57B.toInt(), 0xFFB39C83.toInt(), 0xFF9D99AD.toInt(), 0xFF879AA8.toInt(), 0xFFA3978F.toInt(),
        0xFF99929E.toInt(), 0xFF878592.toInt(), 0xFF7D8087.toInt(), 0xFF686C74.toInt(),
    )

    private val CONSTANT_BANDS = listOf(
        ConstantBand("15.5+", { it >= 15.5 }, 0xFFC08D7A.toInt()),
        ConstantBand("15.0–15.4", { it >= 15.0 && it < 15.5 }, 0xFFC2A469.toInt()),
        ConstantBand("14.5–14.9", { it >= 14.5 && it < 15.0 }, 0xFF9AA87E.toInt()),
        ConstantBand("14.0–14.4", { it >= 14.0 && it < 14.5 }, 0xFF7FA1A3.toInt()),
        ConstantBand("13.5–13.9", { it >= 13.5 && it < 14.0 }, 0xFF8A9BC0.toInt()),
        ConstantBand("< 13.5", { it < 13.5 }, 0xFF9D98AD.toInt()),
    )

    private val LOW_CONSTANT_COLORS = intArrayOf(0xFFC08D7A.toInt(), 0xFFC2A469.toInt(), 0xFF9AA87E.toInt(), 0xFF7FA1A3.toInt())

    private data class ConstantBand(val key: String, val test: (Double) -> Boolean, val color: Int)
}
