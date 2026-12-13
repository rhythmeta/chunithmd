package org.rhythmeta.chunithmd.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import org.rhythmeta.chunithmd.ui.components.openInAppBrowser
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LxnsImportScreen(
    profile: UserProfile?,
    rating: Double,
    scores: ScoreRepository,
    catalog: CatalogBundle?,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val client = (context.applicationContext as ChunithmdApplication).lxnsClient
    val scope = rememberCoroutineScope()
    val latestCatalog by rememberUpdatedState(catalog)
    val controller = remember(client, scores, scope) {
        LxnsImportController(client, scope) { id, payload ->
            scores.importLxns(id, payload, latestCatalog ?: throw LxnsException("catalog_empty"))
        }
    }
    val state by controller.state.collectAsStateWithLifecycle()
    var browserError by remember { mutableStateOf(false) }
    LaunchedEffect(profile?.id) { browserError = false; controller.selectProfile(profile?.id) }
    DisposableEffect(controller) { onDispose { controller.cancel() } }
    val ready = profile != null && profile.id == state.profileId && catalog?.catalog?.songs?.isNotEmpty() == true

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        importHeader(
            profile, rating,
            icon = if (state.connected) Icons.Rounded.CheckCircle else Icons.Rounded.Link,
            title = if (state.connected) tr("已连接 LXNS") else tr("连接 LXNS"),
            summary = if (state.connected) tr("刷新 Token 已安全保存在本机。")
                else tr("授权 chunithmd 直接导入当前档案，保留各项更优成绩。"),
        )
        if (state.connected) {
            item {
                ImportSection(tr("LXNS 账户")) {
                    ImportPrimaryButton(
                        title = tr("快速导入"),
                        icon = Icons.Rounded.Refresh,
                        busy = state.busy,
                        enabled = ready,
                        onClick = controller::importScores,
                    )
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
                        Text(tr("解除 LXNS 绑定"))
                    }
                }
            }
        } else {
            item {
                ImportSection(tr("第 1 步 · 授权")) {
                    Button(
                        onClick = {
                            browserError = false
                            controller.beginAuthorization()
                            scope.launch {
                                val result = controller.state.first { !it.busy }
                                if (result.profileId == profile?.id && result.error == null) {
                                    result.authorizationUrl?.let { browserError = !context.openInAppBrowser(it) }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = ready && !state.busy,
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("打开 LXNS 授权页面"))
                    }
                }
            }
            item {
                Text(
                    text = tr("在浏览器中完成授权，然后将页面显示的授权码填入下方。"),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            item {
                ImportSection(tr("第 2 步 · 导入")) {
                    TextField(
                        value = state.code,
                        onValueChange = controller::setCode,
                        enabled = !state.busy,
                        colors = TextFieldDefaults.textFieldColors(
                            backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                            labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            borderColor = MiuixTheme.colorScheme.primary,
                        ),
                        label = tr("授权码"),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                    ImportPrimaryButton(
                        title = tr("连接并导入"),
                        icon = Icons.AutoMirrored.Rounded.Login,
                        busy = state.busy,
                        enabled = ready && state.authorizationUrl != null && state.code.isNotBlank(),
                        onClick = controller::exchangeAndImport,
                    )
                }
            }
        }
        if (state.busy) item {
            TextButton(text = tr("取消"), onClick = controller::cancel, modifier = Modifier.fillMaxWidth())
        }
        if (catalog?.catalog?.songs.isNullOrEmpty()) item {
            Text(tr("请先下载静态歌曲数据。"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (browserError) item { Text(tr("无法打开浏览器，请安装浏览器后重试。"), color = MiuixTheme.colorScheme.error) }
        state.error?.let { error -> item { Text(error, color = MiuixTheme.colorScheme.error) } }
        state.result?.let { result -> item { ImportResultCard(result) } }
    }
}
