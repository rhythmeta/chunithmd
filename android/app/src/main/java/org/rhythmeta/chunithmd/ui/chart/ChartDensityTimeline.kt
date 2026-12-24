package org.rhythmeta.chunithmd.ui.chart

import org.rhythmeta.chunithmd.shared.chart.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.rhythmeta.chunithmd.ui.components.NoteColors
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import android.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max

/**
 * Bar geometry for the density timeline, rebuilt only when the canvas width changes.
 *
 * Drawing hundreds of tiny rects every frame showed up in the frame time, so the static bars are
 * accumulated into one filled path per note type.
 */
private class DensityBarPaths {
    val paths = Array(5) { Path() }
    var width: Float = -1f
        private set

    fun rebuild(
        data: ChartDensityData,
        width: Float,
        barsBottom: Float,
        barsHeight: Float,
        minBarHeight: Float,
        minBarWidth: Float,
    ) {
        for (path in paths) path.rewind()
        this.width = width
        val duration = data.durationMs
        if (duration <= 0) return
        val bucketWidth = max(minBarWidth, (ChartDensityData.BUCKET_MS / duration * width).toFloat())
        for (bucket in data.buckets) {
            if (bucket.total == 0) continue
            val left = (bucket.startMs / duration * width).toFloat()
            val barHeight = max(minBarHeight, bucket.total / data.maxCount.toFloat() * barsHeight)
            var y = barsBottom
            fun segment(index: Int, count: Int) {
                if (count == 0) return
                val segmentHeight = barHeight * count / bucket.total
                paths[index].addRect(left, y - segmentHeight, left + bucketWidth, y, Path.Direction.CW)
                y -= segmentHeight
            }
            segment(0, bucket.tap)
            segment(1, bucket.hold)
            segment(2, bucket.slide)
            segment(3, bucket.air)
            segment(4, bucket.flick)
        }
    }
}

@Composable
internal fun ChartDensityTimeline(
    data: ChartDensityData,
    positionMs: () -> Double,
    onScrubStart: (Double) -> Unit,
    onScrub: (Double) -> Unit,
    onScrubEnd: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onDarkBackground: Boolean = false,
) {
    if (data.buckets.isEmpty()) return
    val density = LocalDensity.current
    val primary = MiuixTheme.colorScheme.primary
    val muted = if (onDarkBackground) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val border = if (onDarkBackground) Color.White.copy(alpha = .28f) else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val labelTextSize = with(density) { 9.sp.toPx() }
    val badgeTextSize = with(density) { 10.sp.toPx() }
    val labelPaint = remember(labelTextSize, muted) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = labelTextSize
            color = muted.toArgb()
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val badgePaint = remember(badgeTextSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = badgeTextSize
            color = Color.White.toArgb()
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val dash = remember(density) {
        PathEffect.dashPathEffect(with(density) { floatArrayOf(2.dp.toPx(), 2.dp.toPx()) })
    }
    val barPaths = remember(data) { DensityBarPaths() }
    val barPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val barColors = remember {
        listOf(
            NoteColors.tap,
            NoteColors.hold,
            NoteColors.slide,
            NoteColors.air,
            NoteColors.flick,
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .pointerInput(data, enabled) {
                if (!enabled || data.durationMs <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun seek(x: Float): Double =
                        (x / size.width.toFloat()).coerceIn(0f, 1f) * data.durationMs
                    onScrubStart(seek(down.position.x))
                    try {
                        drag(down.id) { change ->
                            onScrub(seek(change.position.x))
                            change.consume()
                        }
                    } finally {
                        onScrubEnd()
                    }
                }
            },
    ) {
        val width = size.width
        val height = size.height
        val barsTop = 14.dp.toPx()
        val barsHeight = 32.dp.toPx()
        val barsBottom = barsTop + barsHeight
        val markerTop = 12.dp.toPx()
        val markerIntervalMs = 30_000.0
        val duration = data.durationMs

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            // 30 s grid lines.
            var markerMs = markerIntervalMs
            while (markerMs < duration) {
                val x = (markerMs / duration * width).toFloat()
                drawLine(
                    color = border,
                    start = Offset(x, markerTop),
                    end = Offset(x, height),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
                markerMs += markerIntervalMs
            }

            // Stacked bars, bottom-up: tap, hold, slide, air, flick. The geometry is static for a
            // given width, so it lives in five paths instead of hundreds of per-frame rect draws.
            if (barPaths.width != width) {
                barPaths.rebuild(
                    data = data,
                    width = width,
                    barsBottom = barsBottom,
                    barsHeight = barsHeight,
                    minBarHeight = 2.dp.toPx(),
                    minBarWidth = 1.dp.toPx(),
                )
            }
            for (index in barColors.indices) {
                barPaint.color = barColors[index].toArgb()
                native.drawPath(barPaths.paths[index], barPaint)
            }

            // Time labels, edge-clamped like the reference.
            var labelMs = 0.0
            while (labelMs <= duration) {
                val text = formatDensityTime(labelMs)
                val textWidth = labelPaint.measureText(text)
                val rawX = (labelMs / duration * width).toFloat()
                val x = when {
                    labelMs == 0.0 -> 0f
                    labelMs >= duration -> width - textWidth
                    else -> rawX - textWidth / 2f
                }
                native.drawText(text, x, 10.dp.toPx(), labelPaint)
                labelMs += markerIntervalMs
            }

            // Playhead + current-time badge.
            val playhead = positionMs().coerceIn(0.0, duration)
            val x = (playhead / duration * width).toFloat()
            drawLine(
                color = primary,
                start = Offset(x, markerTop),
                end = Offset(x, height),
                strokeWidth = 2.dp.toPx(),
            )
            val badgeText = formatDensityTime(playhead)
            val badgeWidth = badgePaint.measureText(badgeText) + 8.dp.toPx()
            val badgeHeight = 16.dp.toPx()
            val badgeLeft = (x - badgeWidth / 2f).coerceIn(0f, (width - badgeWidth).coerceAtLeast(0f))
            drawRoundRect(
                color = primary,
                topLeft = Offset(badgeLeft, 0f),
                size = Size(badgeWidth, badgeHeight),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            native.drawText(
                badgeText,
                badgeLeft + badgeWidth / 2f,
                badgeHeight / 2f - (badgePaint.descent() + badgePaint.ascent()) / 2f,
                badgePaint,
            )
        }
    }
}

@Composable
internal fun ChartDensityLegend(modifier: Modifier = Modifier) {
    // Note-type names stay in English in every locale, matching the reference legend.
    val items = listOf(
        NoteColors.tap to "Tap",
        NoteColors.hold to "Hold",
        NoteColors.slide to "Slide",
        NoteColors.air to "Air",
        NoteColors.flick to "Flick",
    )
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (color, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

private fun formatDensityTime(timeMs: Double): String {
    val totalSeconds = (timeMs / 1000.0).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

private fun Color.toArgb(): Int =
    android.graphics.Color.argb(
        (alpha * 255).toInt(),
        (red * 255).toInt(),
        (green * 255).toInt(),
        (blue * 255).toInt(),
    )
