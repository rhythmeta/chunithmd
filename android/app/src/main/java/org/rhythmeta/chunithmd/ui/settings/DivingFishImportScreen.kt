package org.rhythmeta.chunithmd.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import org.rhythmeta.chunithmd.ui.components.openInAppBrowser
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.rhythmeta.chunithmd.ChunithmdApplication
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.score.ScoreRepository
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.importing.*
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DivingFishImportScreen(
    profile: UserProfile?,
    rating: Double,
    scores: ScoreRepository,
    catalog: CatalogBundle?,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val client = (context.applicationContext as ChunithmdApplication).divingFishClient
    val scope = rememberCoroutineScope()
    val latestCatalog by rememberUpdatedState(catalog)
    val controller = remember(client, scores, scope) {
        DivingFishImportController(client, scope) { profileId, payload ->
            scores.importDivingFish(profileId, payload, latestCatalog ?: throw DivingFishException("catalog_empty"))
        }
    }
    val state by controller.state.collectAsStateWithLifecycle()
    var browserError by remember(profile?.id) { mutableStateOf(false) }
    LaunchedEffect(profile?.id) { controller.selectProfile(profile?.id) }
    DisposableEffect(controller) { onDispose { controller.cancel() } }

    val ready = profile != null && profile.id == state.profileId && !catalog?.catalog?.songs.isNullOrEmpty()
    LaunchedEffect(state.authorizationUrl) {
        state.authorizationUrl?.let { browserError = !context.openInAppBrowser(it) }
    }

    LazyColumn(
        state = rememberTopBarLazyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        importHeader(
            profile, rating,
            icon = if (state.connected) Icons.Rounded.CheckCircle else Icons.Rounded.AccountCircle,
            title = if (state.connected) tr("已连接水鱼查分器") else tr("从水鱼导入"),
            summary = if (state.connected) tr("已通过 OAuth 安全连接。") else tr("授权水鱼，将成绩导入当前档案。"),
        )
        item {
            ImportSection(tr("水鱼 OAuth 授权")) {
                state.userCode?.let { code ->
                    SelectionContainer { Text(code, style = MiuixTheme.textStyles.title3) }
                }
                if (state.busy) {
                    Button(onClick = controller::cancel) { Text(tr("取消")) }
                }
                if (state.connected) {
                    ImportPrimaryButton(
                        title = tr("快速导入"),
                        icon = Icons.Rounded.Refresh,
                        busy = state.busy,
                        enabled = ready,
                        onClick = controller::importScores,
                    )
                }
                val url = state.authorizationUrl
                Button(
                    onClick = {
                        browserError = false
                        if (url == null) controller.authorizeAndImport()
                        else browserError = !context.openInAppBrowser(url)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = ready && (!state.busy || url != null),
                ) {
                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(when {
                        url != null -> tr("前往授权")
                        state.connected -> tr("重新连接账号")
                        else -> tr("连接并导入")
                    })
                }
                if (state.connected) {
                    Button(
                        onClick = controller::disconnect,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy,
                        colors = ButtonDefaults.buttonColors(
                            color = MiuixTheme.colorScheme.errorContainer,
                            contentColor = MiuixTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("断开水鱼连接"))
                    }
                }
            }
        }
        item {
            Text(
                tr("授权 chunithmd 直接导入当前档案，保留各项更优成绩。"),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (state.busy) item {
            Text(when (state.phase) {
                DivingFishImportPhase.Authorizing -> tr("正在获取授权码…")
                DivingFishImportPhase.Waiting -> tr("等待授权")
                else -> tr("正在导入…")
            })
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (catalog == null || catalog.catalog.songs.isEmpty()) item {
            Text(tr("请先下载静态歌曲数据。"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (browserError) item { Text(tr("无法打开浏览器，请安装浏览器后重试。"), color = MiuixTheme.colorScheme.error) }
        state.error?.let { error -> item { Text(error, color = MiuixTheme.colorScheme.error) } }
        state.result?.let { result -> item { ImportResultCard(result) } }
    }
}
