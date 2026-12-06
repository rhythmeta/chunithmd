package org.rhythmeta.chunithmd.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.luminance
import coil.compose.AsyncImage
import java.io.File
import java.util.Locale
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.catalog.WORLDS_END_GRADIENT_COLORS
import org.rhythmeta.chunithmd.ui.catalog.SongCardTransitionContent
import org.rhythmeta.chunithmd.ui.catalog.difficultyColor
import org.rhythmeta.chunithmd.ui.catalog.rememberSongCoverNavigation
import org.rhythmeta.chunithmd.ui.catalog.ultimaStripedBrush
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ScoreEntryCard(
    songId: String,
    chartKey: String,
    title: String,
    imageName: String,
    difficulty: String?,
    rank: String?,
    score: Int?,
    value: String,
    caption: String,
    valueBrush: Brush,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    onClick: () -> Unit,
    missingScoreLabel: String = tr("未记录"),
    badges: @Composable () -> Unit,
) {
    val coverNavigation = rememberSongCoverNavigation(songId, onClick, 10.dp, key = chartKey, cardColor = MiuixTheme.colorScheme.surfaceContainer, cardCornerRadius = 16.dp)
    val accent = difficulty?.let(::difficultyColor) ?: MiuixTheme.colorScheme.onSurfaceVariantSummary
    val difficultyBrush = when {
        difficulty.equals("ultima", true) -> ultimaStripedBrush()
        difficulty.equals("world's end", true) -> Brush.verticalGradient(WORLDS_END_GRADIENT_COLORS)
        else -> null
    }
    val imageModel = remember(imageName, jacketBaseUrl, localJacketPath) {
        if (imageName.isBlank()) return@remember null
        localJacketPath(imageName)?.let(::File)
            ?: jacketBaseUrl.trimEnd('/').takeIf { it.isNotBlank() }?.let { "$it/${imageName.trimStart('/')}" }
    }
    Card(
        modifier = Modifier.fillMaxWidth().then(coverNavigation.cardModifier).clip(RoundedCornerShape(16.dp)).clickable(onClick = coverNavigation::open),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(start = 8.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        SongCardTransitionContent(coverNavigation) { showCover ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .height(52.dp)
                        .width(4.dp)
                        .then(
                            if (difficultyBrush != null) {
                                Modifier.clip(RoundedCornerShape(2.dp)).background(difficultyBrush)
                            } else {
                                Modifier.squircleSurface(
                                    color = accent,
                                    cornerRadius = 2.dp,
                                    extension = SquircleExtension,
                                )
                            },
                        ),
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(56.dp).then(if (showCover) coverNavigation.modifier else Modifier).squircleSurface(
                        color = if (showCover) MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f) else Color.Transparent,
                        cornerRadius = 10.dp,
                        extension = SquircleExtension,
                    ),
                ) {
                    if (showCover) {
                        if (imageModel == null) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.align(Alignment.Center))
                        } else {
                            AsyncImage(imageModel, placeholder = coverNavigation.source.painter, error = coverNavigation.source.painter, onSuccess = { coverNavigation.onPainter(it.painter) }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().fadingMarquee())
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = score?.let { String.format(Locale.ROOT, "%,d", it) } ?: missingScoreLabel,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (score != null && rank != null) ScoreEntryRankBadge(rank)
                    }
                    FlowRow(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        content = { badges() },
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.padding(end = 14.dp), horizontalAlignment = Alignment.End) {
                    Text(value, style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.Black, brush = valueBrush),
                        color = Color.Unspecified, maxLines = 1)
                    Text(caption, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
}

@Composable
internal fun ScoreEntryRankBadge(rank: String, label: String = rank, fontSize: TextUnit = 9.sp) {
    val tint = rankColor(rank).takeUnless { it == Color.Unspecified } ?: MiuixTheme.colorScheme.onSurfaceVariantSummary
    val textColor = if (MiuixTheme.colorScheme.background.luminance() < 0.5f) tint
        else Color(tint.red * 0.62f, tint.green * 0.62f, tint.blue * 0.62f)
    ScoreEntryBadge(label, tint, fontSize, textColor)
}

@Composable
internal fun ScoreEntryBadge(text: String, color: Color, fontSize: TextUnit = 9.sp, textColor: Color = color) {
    Box(
        modifier = Modifier
            .heightIn(min = with(LocalDensity.current) { (fontSize.value + 7).sp.toDp() })
            .squircleSurface(color.copy(alpha = 0.13f), 4.dp, SquircleExtension)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = fontSize, lineHeight = (fontSize.value + 3).sp),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = textColor,
        )
    }
}

internal fun rankColor(rank: String): Color = when (rank.uppercase(Locale.ROOT)) {
    "SSS+", "SSS" -> Color(0xFFFFD900)
    "SS+", "SS" -> Color(0xFFFFBF00)
    "S+", "S" -> Color(0xFFFF9900)
    "AAA" -> Color(0xFFCC99FF)
    "AA" -> Color(0xFF99CCFF)
    "A" -> Color(0xFF80E680)
    else -> Color.Unspecified
}
