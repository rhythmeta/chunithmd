package org.rhythmeta.chunithmd.ui.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.ratingTierBrush
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val RatingBadgeDotSize = 7.dp

@Composable
internal fun ProfileRatingBadge(rating: Double?, modifier: Modifier = Modifier, expansion: Float = 1f) {
    val pageBackground = MiuixTheme.colorScheme.surface
    val darkTheme = pageBackground.luminance() < 0.5f
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.10f)
    Box(
        modifier = modifier
            .squircleSurface(pageBackground, 50.dp, SquircleExtension)
            .squircleBorder(1.dp, borderColor, 50.dp, SquircleExtension),
    ) {
        if (rating == null) {
            Spacer(Modifier.size(RatingBadgeDotSize))
        } else {
            val text = String.format(Locale.ROOT, "%.2f", rating)
            val label = tr("玩家 Rating")
            val reveal = if (expansion < 1f) {
                Modifier.layout { measurable, constraints ->
                    val badge = measurable.measure(constraints)
                    val dot = RatingBadgeDotSize.roundToPx()
                    val heightFraction = (expansion * 2.5f).coerceAtMost(1f)
                    val width = (dot + (badge.width - dot) * expansion).roundToInt()
                    val height = (dot + (badge.height - dot) * heightFraction).roundToInt()
                    layout(width, height) {
                        badge.placeRelative((width - badge.width) / 2, (height - badge.height) / 2)
                    }
                }.alpha(((expansion - 0.4f) / 0.6f).coerceIn(0f, 1f))
            } else {
                Modifier
            }
            Text(
                text = text,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontWeight = FontWeight.Bold,
                    brush = ratingTierBrush(rating, darkTheme),
                ),
                color = Color.Unspecified,
                maxLines = 1,
                modifier = reveal.padding(horizontal = 6.dp, vertical = 2.dp)
                    .clearAndSetSemantics { contentDescription = "$label $text" },
            )
        }
    }
}
