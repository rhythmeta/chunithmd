package org.rhythmeta.chunithmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

data class GridScoreBadgeLabel(val text: String, val color: Color)

/**
 * The tile corner a badge hugs; the tile clips it, so only the inner corner is rounded.
 * Callers place it with `Modifier.align(corner…)` matching the same corner.
 */
enum class GridScoreBadgeCorner(val alignsEnd: Boolean) {
    TopStart(false),
    TopEnd(true),
    BottomStart(false),
    BottomEnd(true),
}

/**
 * A tinted status panel in a corner of a cover tile, shared by the score query, plate progress
 * and constant table grids. The tile clips it, so the tile border keeps its rounded outline over it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GridScoreBadge(
    labels: List<GridScoreBadgeLabel>,
    compact: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    corner: GridScoreBadgeCorner = GridScoreBadgeCorner.BottomEnd,
) {
    if (labels.isEmpty()) return
    val tint = labels.first().color
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val background = tint.copy(alpha = 0.13f).compositeOver(MiuixTheme.colorScheme.surfaceContainer)
    val badgeStyle = MiuixTheme.textStyles.footnote2
    // Same sizes as the maimaid grid badge: five columns tighten up to 7sp so labels stay on one line.
    val textStyle = if (compact) {
        badgeStyle.copy(fontSize = 7.sp, lineHeight = 9.sp)
    } else {
        badgeStyle.copy(fontSize = 9.sp)
    }
    val shape = when (corner) {
        GridScoreBadgeCorner.BottomEnd -> RoundedCornerShape(topStart = 5.dp, bottomEnd = cornerRadius)
        GridScoreBadgeCorner.BottomStart -> RoundedCornerShape(topEnd = 5.dp, bottomStart = cornerRadius)
        GridScoreBadgeCorner.TopEnd -> RoundedCornerShape(bottomStart = 5.dp, topEnd = cornerRadius)
        GridScoreBadgeCorner.TopStart -> RoundedCornerShape(bottomEnd = 5.dp, topStart = cornerRadius)
    }
    FlowRow(
        modifier = modifier
            .clip(shape)
            .background(background)
            .padding(start = 4.dp, end = 5.dp, top = 2.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(
            if (compact) 3.dp else 5.dp,
            if (corner.alignsEnd) Alignment.End else Alignment.Start,
        ),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        labels.forEach { label ->
            Text(
                text = label.text,
                modifier = Modifier.alignByBaseline(),
                style = textStyle,
                fontWeight = FontWeight.Black,
                color = if (dark) label.color else Color(label.color.red * 0.6f, label.color.green * 0.6f, label.color.blue * 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

