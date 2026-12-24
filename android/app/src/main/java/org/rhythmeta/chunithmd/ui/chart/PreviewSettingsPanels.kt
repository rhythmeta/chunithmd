package org.rhythmeta.chunithmd.ui.chart

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import org.rhythmeta.chunithmd.shared.chart.ChartMotion
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.rhythmeta.chunithmd.shared.localization.tr
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PreviewSettingsPanels(s: PreviewSettings, update: (PreviewSettings) -> Unit) {
    SettingsCard(tr("速度"), Icons.Rounded.Settings) {
        SettingSlider(tr("流速"), s.speedRow.toFloat(), 0f..ChartMotion.LAST_ROW.toFloat(),
            { ChartMotion.speedLabel(it.roundToInt()) }, { update(s.copy(speedRow = it.roundToInt())) })
        SettingSlider(tr("播放速度"), s.rate, .1f..2f,
            { "%.2f×".format(playbackRate(it)) }, { update(s.copy(rate = playbackRate(it))) },
            snapPoints = listOf(1f))
        SettingSlider(tr("节奏解析速度"), s.rhythmSpeed, .5f..2f,
            { "%.2f×".format(it) }, { update(s.copy(rhythmSpeed = rhythmSpeed(it))) })
        SwitchRow(tr("保持谱面流速"), s.keepSpeed) { update(s.copy(keepSpeed = it)) }
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard(tr("显示"), Icons.Rounded.DisplaySettings) {
        SwitchRow(tr("谱面镜像"), s.mirror) { update(s.copy(mirror = it)) }
        SwitchRow(tr("判定显示"), s.showJudge) { update(s.copy(showJudge = it)) }
        SwitchRow(tr("打击特效显示"), s.showHitEffects) { update(s.copy(showHitEffects = it)) }
        SettingChipRow(tr("判定显示位置"), listOf(tr("下") to 0, tr("中") to 1, tr("上") to 2, tr("天") to 3),
            s.judgePosition) { update(s.copy(judgePosition = it)) }
        SettingChipRow(tr("轨道分割线"), listOf(tr("关闭") to 0, "2" to 1, "4" to 2, "8" to 3, "16" to 4),
            s.divider) { update(s.copy(divider = it)) }
        SettingSlider(tr("挡板位置"), s.wall.toFloat(), 1f..17f,
            { it.roundToInt().toString() }, { update(s.copy(wall = it.roundToInt())) })
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard(tr("音频"), Icons.AutoMirrored.Rounded.VolumeUp) {
        SettingSlider(tr("音乐音量"), s.music, 0f..1f, ::percent, { update(s.copy(music = volume(it))) })
        SettingSlider(tr("音效音量"), s.effects, 0f..1f, ::percent, { update(s.copy(effects = volume(it))) })
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard(tr("杂项"), Icons.Rounded.Tune) {
        SwitchRow(tr("禁用全屏模式手势操作"), s.disableFullscreenGestures) {
            update(s.copy(disableFullscreenGestures = it))
        }
    }
}

private fun playbackRate(value: Float) = (value * 20).roundToInt() / 20f
private fun rhythmSpeed(value: Float) = (value * 100).roundToInt() / 100f
private fun volume(value: Float) = (value * 100).roundToInt() / 100f
private fun percent(value: Float) = "${(value * 100).roundToInt()}%"

@Composable
private fun SettingsCard(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val arrowRotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                label = "settings-chevron",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null)
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title4,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.rotate(arrowRotation),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    /** Values the handle sticks to, e.g. exactly 1x playback speed. */
    snapPoints: List<Float> = emptyList(),
    snapThreshold: Float = 0.04f,
) {
    var sliderValue by remember(value) { mutableFloatStateOf(value) }
    val haptics = LocalHapticFeedback.current
    // True while the handle sits exactly on a snap point; the buzz fires only on entering it.
    var onSnapPoint by remember(snapPoints) {
        mutableStateOf(snapPoints.any { abs(it - value) < SNAP_EPSILON })
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = format(sliderValue),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            value = sliderValue,
            onValueChange = { raw ->
                val snapped = snapSliderValue(raw, snapPoints, snapThreshold)
                val nowOnSnapPoint = snapPoints.any { abs(it - snapped) < SNAP_EPSILON }
                if (nowOnSnapPoint && !onSnapPoint) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onSnapPoint = nowOnSnapPoint
                sliderValue = snapped
            },
            onValueChangeFinished = { onCommit(sliderValue) },
            valueRange = range,
        )
    }
}

/** Tolerance used to decide that the slider sits exactly on a snap point. */
private const val SNAP_EPSILON = 1e-4f

/**
 * Pulls a slider value onto the nearest snap point when it is within [threshold], so a speed of
 * exactly 1x stays easy to hit. Kept pure so it can be unit tested without Compose.
 */
internal fun snapSliderValue(
    value: Float,
    snapPoints: List<Float>,
    threshold: Float,
): Float {
    if (snapPoints.isEmpty()) return value
    val nearest = snapPoints.minByOrNull { abs(it - value) } ?: return value
    return if (abs(nearest - value) <= threshold) nearest else value
}

@Composable
private fun <T> SettingChipRow(
    title: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (label, value) ->
                SettingChip(
                    label = label,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}

@Composable
private fun SettingChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val background = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    }
    val border = if (selected) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    }
    val foreground = if (selected) Color.White else MiuixTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .clip(CircleShape).background(background)
            .border(width = 1.dp, color = border, shape = CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MiuixTheme.textStyles.footnote1, color = foreground)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
