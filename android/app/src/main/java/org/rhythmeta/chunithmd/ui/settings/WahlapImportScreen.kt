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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.runBlocking
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.importing.WahlapImportController
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import org.rhythmeta.chunithmd.wahlap.NetLinks
import org.rhythmeta.chunithmd.wahlap.WahlapCapture
import org.rhythmeta.chunithmd.wahlap.WahlapCapture.Phase
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
    val phase by WahlapCapture.phase.collectAsStateWithLifecycle()
    val ready = state.eligible && state.profileId == profile?.id && catalogReady
    val waitingForWeChat = phase == Phase.VpnActive && !state.busy && state.result == null && state.error == null
    var captureError by remember(profile?.id) { mutableStateOf<String?>(null) }
    var copied by remember(phase) { mutableStateOf(false) }
    var permissionProfile by remember { mutableStateOf<String?>(null) }

    fun stop() {
        controller.cancel()
        WahlapCapture.stop(context)
    }

    fun start() {
        val id = profile?.id ?: return
        if (!ready || phase != Phase.Off) return
        controller.disconnect()
        captureError = null
        WahlapCapture.start(
            context, controller.state,
            authUrlSupplier = { runBlocking { controller.authorizationUrl() } },
            onAuthCaptured = { url ->
                controller.captureAuthUrl(id, url)
                controller.importScores()
            },
            onError = { message ->
                captureError = message
                stop()
            },
        )
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (permissionProfile == profile?.id && it.resultCode == Activity.RESULT_OK) start()
        else captureError = tr("未授予 VPN 权限，无法启动服务。")
        permissionProfile = null
    }
    DisposableEffect(controller, profile?.id, profile?.server) {
        onDispose { stop() }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
    ) {
        importHeader(profile, rating, Icons.Rounded.VpnLock, tr("从 NET 导入"), tr("通过微信授权导入国服最佳成绩"))
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (captureError ?: state.error)?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                ImportSection(tr("本地服务")) {
                    Text(when {
                        !state.eligible -> tr("需要启用一个国服档案。")
                        !catalogReady -> tr("请先下载静态歌曲数据。")
                        state.busy -> tr("已获取 {0}/{1} 页", state.page, state.totalPages)
                        phase == Phase.VpnActive && (state.result != null || state.error != null) -> tr("正在停止服务…")
                        phase == Phase.VpnActive -> tr("本地 VPN 已启动，等待微信授权。")
                        phase == Phase.Starting -> tr("正在启动…")
                        else -> tr("导入期间将临时启用本地 VPN，结束后自动关闭。")
                    })
                    if (phase == Phase.Off) {
                        ImportPrimaryButton(tr("启动服务"), false, ready && permissionProfile == null, {
                            if (context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT) == null) {
                                captureError = tr("无法打开微信，请确认已安装微信。")
                            } else {
                                val intent = WahlapCapture.prepareIntent(context)
                                if (intent == null) start() else {
                                    permissionProfile = profile?.id
                                    permission.launch(intent)
                                }
                            }
                        }, Icons.Rounded.VpnLock)
                    } else {
                        if (state.busy) LinearProgressIndicator(
                            progress = state.page.toFloat() / state.totalPages.coerceAtLeast(1),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                                backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
                            ),
                        )
                        if (waitingForWeChat) {
                            Text(
                                tr("如果微信提示连接超时，请点「停止服务」关闭本地 VPN。"),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        TextButton(if (state.busy) tr("取消") else tr("停止服务"), onClick = ::stop,
                            modifier = Modifier.fillMaxWidth())
                    }
                }
                if (waitingForWeChat && ready) {
                    ImportSection(tr("微信授权")) {
                        Text(tr("将链接发给微信文件传输助手，点击链接完成授权。成绩将自动导入。"))
                        Text(NetLinks.ENTRY, color = MiuixTheme.colorScheme.primary)
                        Button(onClick = {
                            if (WahlapCapture.phase.value != Phase.VpnActive) return@Button
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("NET", NetLinks.ENTRY))
                            copied = true
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (copied) tr("已复制") else tr("复制授权链接"))
                        }
                        ImportPrimaryButton(tr("打开微信"), false, true, {
                            if (WahlapCapture.phase.value == Phase.VpnActive) {
                                runCatching {
                                    context.startActivity(checkNotNull(context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT)))
                                }.onFailure {
                                    captureError = tr("无法打开微信，请确认已安装微信。")
                                    stop()
                                }
                            }
                        }, Icons.AutoMirrored.Rounded.OpenInNew)
                    }
                }
                Text(tr("仅导入各难度最佳成绩，本地更好的成绩会保留。"),
                    style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                state.result?.let { result ->
                    ImportResultCard(result)
                    if (result.skippedTitles.isNotEmpty()) {
                        ImportSection(tr("跳过")) {
                            Text(result.skippedTitles.joinToString("\n"), style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
            }
        }
    }
}
