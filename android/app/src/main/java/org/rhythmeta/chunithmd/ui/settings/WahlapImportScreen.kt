package org.rhythmeta.chunithmd.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.runBlocking
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.importing.WahlapImportController
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import org.rhythmeta.chunithmd.wahlap.WahlapCapture
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Wahlap (CN) score import: a local VPN captures the WeChat OAuth callback,
 * then the shared controller fetches the best-score pages and imports them.
 */
@Composable
fun WahlapImportScreen(
    controller: WahlapImportController,
    profile: UserProfile?,
    rating: Double,
    catalogReady: Boolean,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val state by controller.state.collectAsStateWithLifecycle()
    val captureRunning by WahlapCapture.isRunning.collectAsStateWithLifecycle()
    var captureError by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val ready = state.eligible && state.profileId == profile?.id && catalogReady

    fun startCapture() {
        val profileId = profile?.id ?: return
        captureError = null
        copied = false
        WahlapCapture.start(
            context,
            // Invoked on the hook-server thread; blocking there is expected.
            authUrlSupplier = { runBlocking { controller.authorizationUrl() } },
            onAuthCaptured = { url ->
                controller.captureAuthUrl(profileId, url)
                // The OAuth code is short-lived (exchange answers 404 once
                // it expires), so sync immediately like the original
                // InterceptHandler instead of waiting for a manual tap.
                // Keep the VPN up during the sync: stopping it first
                // leaves fake-DNS answers cached in the system resolver,
                // the first connect times out, and the code expires.
                // Through the tunnel, wahlap 443 traffic is forwarded to
                // the real server; capture stops when the import ends.
                controller.importScores()
            },
            onError = { message -> captureError = message },
        )
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) startCapture()
        else captureError = tr("未授予 VPN 权限，无法捕获授权。")
    }

    DisposableEffect(controller) {
        onDispose {
            controller.cancel()
            WahlapCapture.stop(context)
        }
    }
    LaunchedEffect(state.result, state.error) {
        if (state.result != null || state.error != null) WahlapCapture.stop(context)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
    ) {
        importHeader(
            profile, rating, Icons.Rounded.VpnLock,
            tr("从华立导入"), tr("通过微信授权捕获导入中二节奏最佳成绩"),
        )
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ImportSection(tr("步骤 1 · 启动捕获")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when {
                                !state.eligible -> Icons.Rounded.ErrorOutline
                                state.connected -> Icons.Rounded.CheckCircle
                                else -> Icons.Rounded.VpnLock
                            },
                            contentDescription = null,
                            tint = if (state.connected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                !state.eligible -> tr("需要国服档案")
                                state.connected -> tr("已获取登录信息")
                                captureRunning -> tr("捕获服务运行中")
                                else -> tr("捕获服务未启动")
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (captureRunning) {
                            IconButton(
                                onClick = { WahlapCapture.stop(context) },
                                enabled = !state.busy,
                            ) {
                                Icon(Icons.Rounded.LinkOff, contentDescription = tr("停止捕获服务"))
                            }
                        }
                    }
                    Text(
                        tr("本地 VPN 只用于捕获华立微信授权回跳，成绩抓取完成后会自动停止。"),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = {
                            val intent = WahlapCapture.prepareIntent(context)
                            if (intent != null) vpnPermissionLauncher.launch(intent) else startCapture()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = ready && !captureRunning && !state.busy,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("启动捕获服务"))
                    }
                    captureError?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                }
                ImportSection(tr("步骤 2 · 微信授权")) {
                    Text(
                        tr("复制下方链接，发送到微信任意聊天窗口后点击打开并完成授权。"),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        WahlapCapture.hookUrl(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = {
                            // Re-copying means a fresh attempt; unlock any abandoned one.
                            WahlapCapture.clearHooking()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("wahlap-hook", WahlapCapture.hookUrl()))
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = ready && captureRunning && !state.busy,
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (copied) tr("已复制") else tr("复制授权链接"))
                    }
                }
                ImportSection(tr("步骤 3 · 同步")) {
                    val progress = tr("已获取 {0}/{1} 页", state.page, state.totalPages)
                    ImportPrimaryButton(
                        title = when {
                            state.busy && state.totalPages > 0 -> progress
                            state.busy -> tr("正在同步…")
                            else -> tr("同步成绩")
                        },
                        icon = Icons.Rounded.CloudDownload,
                        busy = state.busy,
                        enabled = ready && state.connected,
                        onClick = {
                            // Sync through the capture tunnel (see
                            // onAuthCaptured); it stops when done.
                            controller.importScores()
                        },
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
                    state.diagnostics?.let { diag ->
                        Text(
                            diag,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                    state.result?.let { result ->
                        Text(
                            if (result.updated > 0) tr("成绩导入完成") else tr("没有需要更新的成绩"),
                            color = MiuixTheme.colorScheme.primary,
                        )
                        Text(
                            "${tr("获取")} ${result.fetched} · ${tr("更新")} ${result.updated} · ${tr("跳过")} ${result.skipped}",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (result.skippedTitles.isNotEmpty()) {
                            Text(
                                result.skippedTitles.joinToString("\n"),
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
                Text(
                    if (catalogReady) tr("仅导入各难度最佳成绩，本地更好的成绩会保留。")
                    else tr("请先下载静态歌曲数据。"),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}
