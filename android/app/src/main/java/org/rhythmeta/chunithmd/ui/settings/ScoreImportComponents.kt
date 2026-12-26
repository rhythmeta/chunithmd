package org.rhythmeta.chunithmd.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.importing.ScoreImportResult
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import org.rhythmeta.chunithmd.ui.profile.HomeProfileCard
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ImportList(
    modifier: Modifier,
    topPadding: Dp,
    spacing: Dp = 12.dp,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, topPadding + 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
internal fun QuickImportButton(busy: Boolean, ready: Boolean, onClick: () -> Unit) {
    ImportPrimaryButton(tr("快速导入"), busy, ready, onClick, Icons.Rounded.Refresh)
}

@Composable
internal fun DisconnectButton(label: String, busy: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(
            color = MiuixTheme.colorScheme.errorContainer,
            contentColor = MiuixTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

internal fun LazyListScope.importFeedback(
    catalog: CatalogBundle?, browserError: Boolean, error: String?, result: ScoreImportResult?,
) {
    if (catalog?.catalog?.songs.isNullOrEmpty()) item {
        Text(tr("请先下载静态歌曲数据。"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
    if (browserError) item { Text(tr("无法打开浏览器，请安装浏览器后重试。"), color = MiuixTheme.colorScheme.error) }
    if (error != null) item { Text(error, color = MiuixTheme.colorScheme.error) }
    if (result != null) item { ImportResultCard(result) }
}

internal fun LazyListScope.importHeader(
    profile: UserProfile?,
    rating: Double,
    icon: ImageVector,
    title: String,
    summary: String,
) {
    item {
        Card(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(20.dp),
            cornerRadius = 20.dp,
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = MiuixTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MiuixTheme.textStyles.title3)
                    Text(summary, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
    item {
        Column {
            SmallTitle(text = tr("你正在操作："), insideMargin = PaddingValues(horizontal = 4.dp, vertical = 6.dp))
            if (profile != null) HomeProfileCard(profile, rating) else Text(tr("无档案"))
        }
    }
}

@Composable
internal fun ImportSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        SmallTitle(
            text = title,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(14.dp),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
internal fun ImportResultCard(result: ScoreImportResult) {
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp), cornerRadius = 20.dp,
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
        Text(if (result.updated > 0) tr("成绩导入完成") else tr("没有需要更新的成绩"), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(20.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ImportCount(tr("获取"), result.fetched, Modifier.weight(1f))
            ImportCount(tr("更新"), result.updated, Modifier.weight(1f), highlighted = true)
            ImportCount(tr("跳过"), result.skipped, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ImportCount(label: String, count: Int, modifier: Modifier, highlighted: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            count.toString(),
            style = MiuixTheme.textStyles.title2,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        )
        Text(label, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun ImportPrimaryButton(
    title: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled && !busy,
        colors = ButtonDefaults.buttonColorsPrimary(),
    ) {
        if (busy) {
            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(title)
    }
}
