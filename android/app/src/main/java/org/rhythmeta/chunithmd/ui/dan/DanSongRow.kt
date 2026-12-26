package org.rhythmeta.chunithmd.ui.dan

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Shuffle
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
import coil.compose.AsyncImage
import java.io.File
import java.util.Locale
import org.rhythmeta.chunithmd.shared.CatalogSong
import org.rhythmeta.chunithmd.shared.DanTrack
import org.rhythmeta.chunithmd.shared.DanPool
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.shared.poolSummary
import org.rhythmeta.chunithmd.shared.poolTitle
import org.rhythmeta.chunithmd.ui.catalog.SongCardTransitionContent
import org.rhythmeta.chunithmd.ui.catalog.WORLDS_END_GRADIENT_COLORS
import org.rhythmeta.chunithmd.ui.catalog.ultimaStripedBrush
import org.rhythmeta.chunithmd.ui.catalog.difficultyColor
import org.rhythmeta.chunithmd.ui.catalog.rememberSongCoverNavigation
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.fadingMarquee
import org.rhythmeta.chunithmd.ui.components.squircleShape
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun DanSongRow(
    track: DanTrack,
    pool: DanPool?,
    song: CatalogSong?,
    score: Int?,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    onOpenSong: (String) -> Unit,
    onExpand: (() -> Unit)?,
) {
    val colors = MiuixTheme.colorScheme
    val random = pool != null
    val available = random || song != null
    val accent = if (random) colors.primary else difficultyColor(track.difficulty)
    val stripe = remember(track.difficulty) {
        when {
            track.isWorldsEnd -> Brush.verticalGradient(WORLDS_END_GRADIENT_COLORS)
            track.difficulty.equals("ultima", true) -> ultimaStripedBrush()
            else -> null
        }
    }
    val border = accent.copy(alpha = if (available) 0.12f else 0.08f)
    val navigation = rememberSongCoverNavigation(
        songId = song?.songId ?: track.title,
        onClick = { song?.let { onOpenSong(it.songId) } },
        cornerRadius = 12.dp, key = track, enabled = song != null && onExpand == null,
        cardColor = colors.surfaceContainerHigh, cardBorderColor = border,
        cardBorderWidth = 1.dp, cardCornerRadius = 15.dp,
    )
    val model = remember(song?.imageName, jacketBaseUrl, localJacketPath) {
        song?.imageName?.takeIf(String::isNotBlank)?.let { name ->
            localJacketPath(name)?.let(::File)
                ?: jacketBaseUrl.trimEnd('/').takeIf(String::isNotBlank)?.let { "$it/${name.trimStart('/')}" }
        }
    }
    SongCardTransitionContent(navigation) { showCover ->
        Row(
            modifier = Modifier.fillMaxWidth().height(76.dp)
                .then(if (showCover) navigation.cardModifier else Modifier)
                .clip(squircleShape(15.dp))
                .clickable(enabled = showCover && available) {
                    if (onExpand != null) onExpand() else navigation.open()
                }
                .squircleSurface(if (showCover) colors.surfaceContainerHigh else Color.Transparent, 15.dp, SquircleExtension)
                .squircleBorder(1.dp, if (showCover) border else Color.Transparent, 15.dp, SquircleExtension)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.width(4.dp).fillMaxHeight().padding(vertical = 6.dp).clip(RoundedCornerShape(2.dp))
                    .then(
                        if (stripe != null) Modifier.background(stripe)
                        else Modifier.background(if (available) accent else accent.copy(alpha = 0.5f)),
                    ),
            )
            Box(
                modifier = Modifier.size(50.dp).then(if (showCover) navigation.modifier else Modifier)
                    .squircleSurface(if (showCover) colors.onSurface.copy(alpha = 0.05f) else Color.Transparent, 12.dp, SquircleExtension),
                contentAlignment = Alignment.Center,
            ) {
                if (showCover) {
                    if (model != null) {
                        AsyncImage(
                            model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                            placeholder = navigation.source.painter, error = navigation.source.painter,
                            onSuccess = { navigation.onPainter(it.painter) },
                        )
                    } else {
                        val icon = when {
                            random -> Icons.Rounded.Shuffle
                            song == null -> Icons.Rounded.QuestionMark
                            else -> Icons.Rounded.MusicNote
                        }
                        Icon(icon, null, Modifier.size(18.dp), tint = if (random) accent else colors.onSurfaceVariantSummary)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    pool?.poolTitle() ?: track.displayTitle ?: track.title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip,
                    color = if (available) colors.onSurface else colors.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().fadingMarquee(spacing = MarqueeSpacing(24.dp)),
                )
                if (pool != null) {
                    Text(pool.poolSummary(), style = MiuixTheme.textStyles.footnote1, color = accent)
                } else {
                    ChartInfo(track, accent, stripe)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onExpand == null) {
                    Text(
                        when {
                            song == null -> tr("未收录")
                            score == null -> tr("暂无成绩")
                            else -> String.format(Locale.ROOT, "%,d", score)
                        },
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp),
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        color = if (score == null) colors.onSurfaceVariantSummary else colors.onSurface,
                        modifier = if (score == null) Modifier else Modifier
                            .squircleSurface(accent.copy(alpha = 0.12f), 50.dp, SquircleExtension)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
                if (available) {
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariantActions.copy(alpha = 0.5f))
                } else {
                    Spacer(Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ChartInfo(track: DanTrack, accent: Color, stripe: Brush?) {
    val textBrush = if (track.isWorldsEnd) Brush.horizontalGradient(WORLDS_END_GRADIENT_COLORS) else stripe
    Row(
        Modifier.fillMaxWidth().fadingMarquee(spacing = MarqueeSpacing(24.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            if (track.isWorldsEnd) track.level else track.difficulty,
            style = MiuixTheme.textStyles.footnote1.copy(brush = textBrush),
            color = if (textBrush == null) accent else Color.Unspecified,
            fontWeight = FontWeight.Bold, maxLines = 1,
        )
        if (!track.isWorldsEnd) {
            Text(
                "Lv." + track.level + (track.constant?.let { " ($it)" } ?: ""),
                style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1,
            )
        }
    }
}
