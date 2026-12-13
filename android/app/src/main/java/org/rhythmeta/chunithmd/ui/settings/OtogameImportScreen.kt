package org.rhythmeta.chunithmd.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.importing.OtogameImportController
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun OtogameImportScreen(
    controller: OtogameImportController,
    profile: UserProfile?,
    rating: Double,
    catalogReady: Boolean,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    DisposableEffect(controller) { onDispose { controller.cancel() } }
    val ready = state.eligible && state.profileId == profile?.id && catalogReady
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
    ) {
        importHeader(
            profile, rating, Icons.Rounded.AccountCircle,
            tr("从 Otogame 导入"), tr("将 Otogame 的近期游玩记录导入当前档案。"),
        )
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OtogameStep(tr("步骤 1 · 授权")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when {
                                !state.eligible -> Icons.Rounded.ErrorOutline
                                state.connected -> Icons.Rounded.CheckCircle
                                else -> Icons.AutoMirrored.Rounded.Login
                            },
                            contentDescription = null,
                            tint = if (state.connected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                !state.eligible -> tr("需要日服档案")
                                state.connected -> tr("已检测到 Otogame 登录状态")
                                else -> tr("请在下方登录 Otogame")
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (state.connected) {
                            IconButton(onClick = controller::disconnect, enabled = !state.busy) {
                                Icon(Icons.Rounded.LinkOff, contentDescription = tr("断开连接"))
                            }
                        }
                    }
                    Button(onClick = onLogin, modifier = Modifier.fillMaxWidth(), enabled = ready && !state.busy) {
                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("打开 Otogame 登录页面"))
                    }
                }
                OtogameStep(tr("步骤 2 · 导入")) {
                    val progress = tr("已获取 {0}/{1} 页", state.page, state.totalPages)
                    ImportPrimaryButton(
                        title = when {
                            state.busy && state.totalPages > 0 -> progress
                            state.busy -> tr("正在同步…")
                            else -> tr("同步游玩记录")
                        },
                        icon = Icons.Rounded.CloudDownload,
                        busy = state.busy,
                        enabled = ready && state.connected,
                        onClick = controller::importScores,
                    )
                    if (state.busy && state.totalPages > 0) {
                        LinearProgressIndicator(
                            progress = (state.page.toFloat() / state.totalPages).coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                                backgroundColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.16f),
                            ),
                        )
                        Text(progress, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (state.busy) TextButton(tr("取消"), onClick = controller::cancel, modifier = Modifier.fillMaxWidth())
                    state.error?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                    state.result?.let { result ->
                        Text(
                            if (result.updated > 0) tr("游玩记录已导入") else tr("没有新的游玩记录"),
                            color = MiuixTheme.colorScheme.primary,
                        )
                        Text(
                            "${tr("获取")} ${result.fetched} · ${tr("更新")} ${result.updated} · ${tr("跳过")} ${result.skipped}",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                Text(
                    if (catalogReady) tr("仅导入最近四页游玩记录") else tr("请先下载静态歌曲数据。"),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun OtogameStep(title: String, content: @Composable ColumnScope.() -> Unit) {
    SmallTitle(text = title, insideMargin = PaddingValues(horizontal = 4.dp, vertical = 6.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(16.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
