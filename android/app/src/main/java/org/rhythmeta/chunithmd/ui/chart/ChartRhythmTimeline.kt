package org.rhythmeta.chunithmd.ui.chart

import org.rhythmeta.chunithmd.shared.chart.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import org.rhythmeta.chunithmd.ui.components.NoteColors
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import org.rhythmeta.chunithmd.shared.localization.tr
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun RhythmStepKind.color(): Color = when (this) {
    RhythmStepKind.TAP -> NoteColors.tap
    RhythmStepKind.HOLD -> NoteColors.hold
    RhythmStepKind.SLIDE -> NoteColors.slide
    RhythmStepKind.AIR -> NoteColors.air
    RhythmStepKind.FLICK -> NoteColors.flick
}

/**
 * Rhythm lane under the density timeline: the upcoming notes, each carrying the measure divisor it
 * belongs to inside its dot, so the subdivision pattern of the chart can be read at a glance.
 *
 * The lane is a zoomed look-ahead window rather than a whole-song overview: at full width a dense
 * chart puts several notes on the same pixel, which would make the divisors unreadable. Judged
 * heads are dropped while the independent input windows continue scrolling.
 */
@Composable
internal fun ChartRhythmTimeline(
      modifier: Modifier = Modifier,
    data: ChartAnalysis,
    positionMs: () -> Double,
    speedScale: Double = 1.0,
    isPlaying: Boolean = true,
) {
    if (data.steps.isEmpty()) return
    val density = LocalDensity.current
    val primary = MiuixTheme.colorScheme.primary
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val active = MiuixTheme.colorScheme.onSurface
    val measureTick = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val description = tr("节奏解析")
    val numberSize = with(density) { 8.sp.toPx() }
    val bpmCaptionSize = with(density) { 8.sp.toPx() }
    val bpmValueSize = with(density) { 13.sp.toPx() }
    val dotRadius = with(density) { 9.dp.toPx() }
    val chordRingRadius = with(density) { 11.dp.toPx() }
    val ringWidth = with(density) { 1.5.dp.toPx() }
    val chordRingWidth = with(density) { 2.dp.toPx() }
    val currentRingWidth = with(density) { 2.8.dp.toPx() }
    val durationLineWidth = with(density) { 2.5.dp.toPx() }
    val dotCenterY = with(density) { 21.dp.toPx() }
    // Keep the numbers from touching once the dots get close; follows the font scale.
    val numberGap = with(density) { 12.dp.toPx() }.coerceAtLeast(numberSize * 1.4f)
    val bpmCaptionBaseline = with(density) { 16.dp.toPx() }
    val bpmValueBaseline = with(density) { 36.dp.toPx() }
    val bpmGap = with(density) { 16.dp.toPx() }
    val bpmFlash = remember(data) { BpmChangeFlash() }
    val numberPaint = remember(numberSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = numberSize
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val bpmCaptionPaint = remember(bpmCaptionSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = bpmCaptionSize
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }
    val bpmValuePaint = remember(bpmValueSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = bpmValueSize
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .semantics { contentDescription = description },
    ) {
        val width = size.width
        val anchorX = width * RHYTHM_ANCHOR_FRACTION
        val pxPerMs = (width / RHYTHM_WINDOW_MS * speedScale.coerceIn(0.1, 5.0)).toFloat()
        val position = positionMs()
        fun xAt(timeMs: Double): Float =
            anchorX + ((timeMs - position) * pxPerMs).toFloat()

        for (tickMs in data.measureTicks) {
            val x = xAt(tickMs)
            if (x !in 0f..width) continue
            drawLine(measureTick, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        }
        drawLine(primary, Offset(anchorX, 0f), Offset(anchorX, size.height), 2.dp.toPx())

        // Clip after laying out the dashes, so crossing the playhead never
        // resets their phase. Separate rows keep simultaneous inputs readable.
        clipRect(left = anchorX, right = width) {
            for (line in data.lines) {
                if (line.endMs <= position) continue
                val start = xAt(line.startMs)
                if (start >= width) break
                val y = when (line.lane) {
                    RhythmLane.ACTION -> 1.5.dp
                    RhythmLane.HOLD -> 5.dp
                    RhythmLane.AIR_HOLD -> 8.5.dp
                    RhythmLane.SLIDE -> 35.dp
                    RhythmLane.AIR_SLIDE -> 39.dp
                }.toPx()
                val color = line.lane.kind.color()
                val split = xAt(line.dashMs)
                val end = xAt(line.endMs)
                if (split > start) {
                    drawLine(color.copy(alpha = .65f), Offset(start, y), Offset(split, y), durationLineWidth)
                }
                if (end <= split) continue
                // Fit at least two marks into a short release. Align the last
                // mark with the actual endpoint even when the view clips it.
                val length = ((line.endMs - line.dashMs) * pxPerMs).toFloat()
                val count = (length / 5.dp.toPx()).roundToInt().coerceAtLeast(2)
                val unit = length / (count * 2 - 1)
                val dashColor = color.copy(alpha = .85f)
                val first = ((anchorX - split) / (2 * unit)).toInt().coerceAtLeast(0)
                for (i in first until count) {
                    val x = split + i * 2 * unit
                    if (x >= width) break
                    drawLine(dashColor, Offset(x, y), Offset(x + unit, y), durationLineWidth)
                }
            }
        }

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas

            // Left of the playhead: live BPM instead of notes that were already judged.
            val textRight = anchorX - bpmGap
            if (textRight > 0f) {
                bpmCaptionPaint.color = muted.toArgb()
                native.drawText(BPM_CAPTION, textRight, bpmCaptionBaseline, bpmCaptionPaint)
                val currentBpm = data.bpmAt(position)
                bpmValuePaint.color = bpmFlash.colorFor(currentBpm, isPlaying, active.toArgb()) ?: active.toArgb()
                native.drawText(
                    formatBpm(currentBpm),
                    textRight,
                    bpmValueBaseline,
                    bpmValuePaint,
                )
            }

            // Centre the divisor inside the dot: the baseline sits half the text height below it.
            val numberBaseline = dotCenterY - (numberPaint.ascent() + numberPaint.descent()) / 2f
            var lastNumberX = Float.NEGATIVE_INFINITY
            var currentTaken = false
            for (step in data.steps) {
                if (step.timeMs < position) continue
                val x = xAt(step.timeMs)
                if (x > width + chordRingRadius) break
                val color = step.kind.color()
                val isCurrent = !currentTaken
                if (isCurrent) currentTaken = true

                drawCircle(
                    color = color,
                    radius = dotRadius,
                    center = Offset(x, dotCenterY),
                )
                if (step.noteCount > 1) {
                    // Chord: the ring sits outside the fill so the yellow stays readable even on a
                    // yellow tap dot.
                    drawCircle(
                        color = CHORD_RING_COLOR,
                        radius = chordRingRadius,
                        center = Offset(x, dotCenterY),
                        style = Stroke(if (isCurrent) currentRingWidth else chordRingWidth),
                    )
                } else {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = dotRadius,
                        center = Offset(x, dotCenterY),
                        style = Stroke(if (isCurrent) currentRingWidth else ringWidth),
                    )
                }

                if (isCurrent || x >= lastNumberX + numberGap) {
                    numberPaint.color = contrastOn(color).toArgb()
                    native.drawText(formatDivisor(step.divisor), x, numberBaseline, numberPaint)
                    lastNumberX = x
                }
            }
        }
    }
}

/** Dark numerals on light fills, white on dark ones, so every note colour stays readable. */
private fun contrastOn(background: Color): Color {
    val luminance = 0.299f * background.red + 0.587f * background.green + 0.114f * background.blue
    return if (luminance > 0.5f) Color.Black.copy(alpha = 0.85f) else Color.White
}

/** Divisors are whole numbers in practice; keep a decimal only when the chart really uses one. */
private fun formatDivisor(divisor: Double): String {
    val rounded = divisor.roundToInt()
    return if (abs(divisor - rounded) < 0.01) rounded.toString() else divisor.toString()
}

/** BPM readout: whole values stay integral, fractional charts keep one decimal. */
private fun formatBpm(bpm: Double): String {
    val rounded = bpm.roundToInt()
    if (abs(bpm - rounded) < 0.05) return rounded.toString()
    return (bpm * 10.0).roundToInt().div(10.0).toString()
}

/**
 * How much of the chart the rhythm lane shows ahead of the playhead. Kept short so consecutive
 * dots stay separated instead of overlapping in dense charts.
 */
private const val RHYTHM_WINDOW_MS = 2_000.0

/** Fraction of the lane width that sits at the playhead; the rest of the left side is BPM. */
private const val RHYTHM_ANCHOR_FRACTION = 0.15f

/** Latin acronym, matching the stage HUD; not localized on purpose. */
private const val BPM_CAPTION = "BPM"

/** Yellow ring that marks a chord (双押). */
private val CHORD_RING_COLOR = Color(0xFFFFD400)
