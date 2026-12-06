package org.rhythmeta.chunithmd.ui.profile

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.ratingTierBrush
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ProfileRatingBadge(rating: Double, modifier: Modifier = Modifier) {
    val pageBackground = MiuixTheme.colorScheme.surface
    val darkTheme = pageBackground.luminance() < 0.5f
    val borderColor = if (darkTheme) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.10f)
    val text = String.format(Locale.ROOT, "%.2f", rating)
    val label = tr("玩家 Rating")
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2.copy(
            fontWeight = FontWeight.Bold,
            brush = ratingTierBrush(rating, darkTheme),
        ),
        color = Color.Unspecified,
        maxLines = 1,
        modifier = modifier
            .squircleSurface(pageBackground, 50.dp, SquircleExtension)
            .squircleBorder(1.dp, borderColor, 50.dp, SquircleExtension)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clearAndSetSemantics { contentDescription = "$label $text" },
    )
}
