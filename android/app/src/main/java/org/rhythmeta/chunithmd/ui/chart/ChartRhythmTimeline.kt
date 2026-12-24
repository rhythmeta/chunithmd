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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
 * heads are dropped and the space they leave shows the live BPM, but a hold or slide keeps its
 * duration line until the tail passes, so the line runs its full length instead of vanishing with
 * the head. Holds trail above the dot with the last stretch dashed, slides below it with solid travel.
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
    val durationLineWidth = with(density) { 3.dp.toPx() }
    val dotCenterY = with(density) { 21.dp.toPx() }
    val holdLineY = with(density) { 6.dp.toPx() }
    val slideLineY = with(density) { 36.dp.toPx() }
    // Keep the numbers from touching once the dots get close; follows the font scale.
    val numberGap = with(density) { 12.dp.toPx() }.coerceAtLeast(numberSize * 1.4f)
    val bpmCaptionBaseline = with(density) { 16.dp.toPx() }
    val bpmValueBaseline = with(density) { 36.dp.toPx() }
    val bpmGap = with(density) { 16.dp.toPx() }
    val bpmFlash = remember(data) { BpmChangeFlash() }
    val dashEffect = remember(density) {
        PathEffect.dashPathEffect(
            with(density) { floatArrayOf(4.dp.toPx(), 3.dp.toPx()) },
        )
    }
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
                val tailMs = step.timeMs + step.durationMs
                // Keep the step around until its tail passes so the line runs to completion.
                if (tailMs < position) continue
                if (xAt(step.timeMs) > width + chordRingRadius) break
                val color = step.kind.color()

                if (step.durationMs > 0.0 && step.lineSide != DurationLineSide.NONE) {
                    val lineY = if (step.lineSide == DurationLineSide.ABOVE) holdLineY else slideLineY
                    drawDurationLine(
                        step = step,
                        position = position,
                        lineY = lineY,
                        color = color.copy(alpha = 0.55f),
                        strokeWidth = durationLineWidth,
                        dashEffect = dashEffect,
                        xAt = ::xAt,
                        clipLeft = anchorX,
                        clipRight = width,
                    )
                }

                // The dot belongs to the head only; once judged, just the line is left.
                if (step.timeMs < position) continue
                val x = xAt(step.timeMs)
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

/**
 * Draws the duration line of one step, clipped to the playhead and to the lane edge.
 *
 * Holds are solid and end with a dashed tail; slides have no launch delay.
 */
private fun DrawScope.drawDurationLine(
    step: RhythmStep,
    position: Double,
    lineY: Float,
    color: Color,
    strokeWidth: Float,
    dashEffect: PathEffect,
    xAt: (Double) -> Float,
    clipLeft: Float,
    clipRight: Float,
) {
    val startMs = step.timeMs.coerceAtLeast(position)
    val endMs = step.timeMs + step.durationMs
    if (endMs <= startMs) return

    when (step.lineSide) {
        // Hold: solid body, dashed release.
        DurationLineSide.ABOVE -> {
            val splitMs = (endMs - HOLD_TAIL_DASH_MS).coerceAtLeast(step.timeMs)
            drawSegment(xAt(startMs), xAt(splitMs), lineY, color, strokeWidth, clipLeft, clipRight)
            drawSegment(
                xAt(splitMs),
                xAt(endMs),
                lineY,
                color,
                strokeWidth,
                clipLeft,
                clipRight,
                dashEffect,
            )
        }
        DurationLineSide.BELOW ->
            drawSegment(xAt(startMs), xAt(endMs), lineY, color, strokeWidth, clipLeft, clipRight)
        DurationLineSide.NONE -> Unit
    }
}

/** One horizontal piece of a duration line; a non-null [dashEffect] draws it dashed. */
private fun DrawScope.drawSegment(
    startX: Float,
    endX: Float,
    lineY: Float,
    color: Color,
    strokeWidth: Float,
    clipLeft: Float,
    clipRight: Float,
    dashEffect: PathEffect? = null,
) {
    val from = startX.coerceAtLeast(clipLeft)
    val to = endX.coerceAtMost(clipRight)
    if (to <= from) return
    if (dashEffect == null) {
        drawLine(
            color = color,
            start = Offset(from, lineY),
            end = Offset(to, lineY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        return
    }
    val path = Path().apply {
        moveTo(from, lineY)
        lineTo(to, lineY)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt, pathEffect = dashEffect),
    )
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

/** The last stretch of a hold is dashed so its release point is readable. */
private const val HOLD_TAIL_DASH_MS = 200.0


/** Latin acronym, matching the stage HUD; not localized on purpose. */
private const val BPM_CAPTION = "BPM"

/** Yellow ring that marks a chord (双押). */
private val CHORD_RING_COLOR = Color(0xFFFFD400)
