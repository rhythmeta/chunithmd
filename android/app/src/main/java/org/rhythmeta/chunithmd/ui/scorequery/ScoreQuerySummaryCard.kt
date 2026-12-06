package org.rhythmeta.chunithmd.ui.scorequery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.rhythmeta.chunithmd.shared.ClearType
import org.rhythmeta.chunithmd.shared.ScoreQueryBucket
import org.rhythmeta.chunithmd.shared.ScoreQueryDimension
import org.rhythmeta.chunithmd.shared.ScoreQuerySummary
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.shared.segmentWidths
import top.yukonga.miuix.kmp.squircle.squircleSurface
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.clearStatusColor
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ScoreQuerySummaryCard(
    summary: ScoreQuerySummary,
    dimension: ScoreQueryDimension,
    onDimensionChange: (ScoreQueryDimension) -> Unit,
) {
    val dimensions = ScoreQueryDimension.entries
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(16.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TabRowWithContour(
                tabs = dimensions.map { tr(it.label) },
                selectedTabIndex = dimension.ordinal,
                onTabSelected = { onDimensionChange(dimensions[it]) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                tr("共 {0} 条", summary.chartCount),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            val colors = summary.buckets.map { bucketColor(it, dimension) }
            BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
                if (summary.chartCount == 0) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight()
                            .squircleSurface(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f), 4.dp, SquircleExtension),
                    )
                } else {
                    val spacing = 3.dp
                    val gaps = summary.buckets.count { it.count > 0 } - 1
                    val available = (maxWidth - spacing * gaps.coerceAtLeast(0)).coerceAtLeast(0.dp)
                    val widths = summary.segmentWidths(available.value.toDouble(), 8.0)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        summary.buckets.forEachIndexed { index, bucket ->
                            if (bucket.count > 0) {
                                Box(Modifier.width(widths[index].dp).fillMaxHeight()
                                    .squircleSurface(colors[index], 4.dp, SquircleExtension))
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = 4.dp
                val minWidth = (maxWidth - gap * (summary.buckets.size - 1)) / summary.buckets.size
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    summary.buckets.forEachIndexed { index, bucket ->
                        Column(Modifier.widthIn(min = minWidth.coerceAtLeast(0.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).squircleSurface(colors[index], 3.5.dp, SquircleExtension))
                                Text(tr(bucket.label), style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
                            }
                            Text(bucket.count.toString(), style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun bucketColor(bucket: ScoreQueryBucket, dimension: ScoreQueryDimension): Color {
    if (bucket.other) return MiuixTheme.colorScheme.onSurfaceVariantSummary
    return when (dimension) {
        ScoreQueryDimension.Rank -> when (bucket.label) {
            "SSS" -> Color(0xFFFFE766)
            "SS" -> Color(0xFFFFD966)
            "S" -> Color(0xFFFFB966)
            else -> rankColor(bucket.label)
        }
        ScoreQueryDimension.Clear -> clearStatusColor(ClearType.entries.firstOrNull { it.displayName == bucket.label }?.wireValue)
        ScoreQueryDimension.Combo -> comboColor(bucket.label)
        ScoreQueryDimension.Chain -> chainColor(bucket.label)
    }
}
