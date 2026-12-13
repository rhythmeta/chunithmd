package org.rhythmeta.chunithmd.ui.profile

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.lerp as lerpTextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.awaitCancellation
import kotlin.math.roundToInt
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ProfileSwitcherActionSize = 48.dp

@Composable
internal fun HomeProfileCard(
    profile: UserProfile?,
    displayRating: Double?,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenSwitcher: (() -> Unit)? = null,
    compact: Boolean = false,
    isCurrent: Boolean = false,
    showSwitchButton: Boolean = onOpenSwitcher != null,
    expansionFraction: Float = if (compact) 0f else 1f,
    showRatingDot: Boolean = false,
    ratingExpansion: Float = 1f,
    onLongPressSwitcher: (() -> Unit)? = onOpenSwitcher,
    isHeldByDrag: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val padding = lerp(12.dp, 16.dp, expansionFraction)
    val avatarSize = lerp(40.dp, 64.dp, expansionFraction)
    val titleStyle = lerpTextStyle(MiuixTheme.textStyles.body1, MiuixTheme.textStyles.title3, expansionFraction)
    val dragInteractions = if (compact) remember { MutableInteractionSource() } else null
    if (dragInteractions != null && isHeldByDrag) {
        LaunchedEffect(dragInteractions) {
            val press = PressInteraction.Press(Offset.Zero)
            dragInteractions.emit(press)
            try {
                awaitCancellation()
            } finally {
                dragInteractions.tryEmit(PressInteraction.Cancel(press))
            }
        }
    }
    val dragIndication = if (dragInteractions != null) {
        Modifier.indication(dragInteractions, LocalIndication.current)
    } else {
        Modifier
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .squircleBorder(
                width = 1.dp,
                color = colors.onSurface.copy(alpha = 0.05f),
                cornerRadius = 20.dp,
                extension = SquircleExtension,
            ),
        cornerRadius = 20.dp,
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        onClick = onClick,
        onLongPress = onLongPressSwitcher,
        showIndication = true,
    ) {
        Row(
            modifier = dragIndication.padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(padding),
        ) {
            ProfileAvatar(
                profile = profile,
                displayRating = displayRating,
                size = avatarSize,
                showRatingDot = showRatingDot,
                ratingExpansion = ratingExpansion,
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile?.name
                            ?.takeIf(String::isNotBlank)
                            ?: tr("我的档案"),
                        style = titleStyle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    profile?.let {
                        ServerBadge(server = it.server)
                    }
                }
                val title = profile?.title?.takeIf(String::isNotBlank)
                val subtitle = title ?: if (compact || onClick == null) null else tr("点击编辑")
                val subtitleFraction = if (title != null) 1f else expansionFraction
                if (subtitle != null && subtitleFraction > 0f) {
                    Spacer(Modifier.height(4.dp * subtitleFraction))
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (subtitleFraction < 1f) {
                            Modifier.layout { measurable, constraints ->
                                val line = measurable.measure(constraints)
                                layout(line.width, (line.height * subtitleFraction).roundToInt()) {
                                    line.placeRelative(0, 0)
                                }
                            }.alpha(subtitleFraction)
                        } else {
                            Modifier
                        },
                    )
                }
            }

            when {
                isCurrent -> Box(
                    modifier = Modifier.size(ProfileSwitcherActionSize),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = tr("当前档案"),
                        modifier = Modifier.size(20.dp),
                        tint = MiuixTheme.colorScheme.primary,
                    )
                }
                showSwitchButton -> IconButton(
                    onClick = { onOpenSwitcher?.invoke() },
                    enabled = onOpenSwitcher != null,
                    minWidth = minOf(avatarSize, ProfileSwitcherActionSize),
                    minHeight = minOf(avatarSize, ProfileSwitcherActionSize),
                    backgroundColor = MiuixTheme.colorScheme.surface,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = tr("切换档案"),
                        modifier = Modifier.size(20.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
                !compact && onClick != null -> Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.5f),
                )
            }
        }
    }
}

@Composable
private fun ProfileAvatar(
    profile: UserProfile?,
    displayRating: Double?,
    size: Dp,
    showRatingDot: Boolean,
    ratingExpansion: Float,
) {
    Box(Modifier.size(size)) {
        AvatarImage(profile?.avatarPath, size - 4.dp)
        if (displayRating != null || showRatingDot) {
            ProfileRatingBadge(
                displayRating,
                Modifier.align(Alignment.BottomEnd).wrapContentSize(Alignment.BottomEnd, unbounded = true),
                expansion = ratingExpansion,
            )
        }
    }
}
