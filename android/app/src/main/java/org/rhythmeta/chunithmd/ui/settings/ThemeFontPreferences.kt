package org.rhythmeta.chunithmd.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.theme.AppFonts
import org.rhythmeta.chunithmd.ui.theme.CjkFont
import org.rhythmeta.chunithmd.ui.theme.LocalAppFontRepository
import org.rhythmeta.chunithmd.ui.theme.WesternFont
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference

@Composable
internal fun ThemeFontPreferences(
    selected: AppFonts,
    onChange: (AppFonts) -> Unit,
) {
    val repository = LocalAppFontRepository.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<AppFonts?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    val needsDownload = remember(selected, locale, repository.cacheRevision) { !repository.isCached(selected, locale) }

    fun choose(fonts: AppFonts) {
        if (repository.isCached(fonts, locale)) {
            onChange(fonts)
        } else {
            failed = false
            target = fonts
        }
    }

    Card(Modifier.fillMaxWidth()) {
        OverlayDropdownPreference(
            title = tr("拉丁字体"),
            items = listOf(tr("默认"), "Sora", "Nunito"),
            selectedIndex = selected.western.ordinal,
            startAction = { ThemeIcon(Icons.Rounded.TextFields) },
            onSelectedIndexChange = { choose(selected.copy(western = WesternFont.entries[it])) },
        )
        OverlayDropdownPreference(
            title = tr("CJK 字体"),
            items = listOf(tr("默认"), "Noto"),
            selectedIndex = selected.cjk.ordinal,
            startAction = { ThemeIcon(Icons.Rounded.Translate) },
            onSelectedIndexChange = { choose(selected.copy(cjk = CjkFont.entries[it])) },
        )
        if (needsDownload) {
            TextButton(text = tr("下载字体"), onClick = { choose(selected) }, modifier = Modifier.fillMaxWidth())
        }
    }

    OverlayDialog(
        show = target != null,
        title = tr("下载字体"),
        summary = when {
            downloading -> null
            failed -> tr("下载失败，请检查网络后重试。")
            else -> tr("该字体需要下载后才能使用（中文字体较大，建议在 Wi-Fi 下进行）。")
        },
        onDismissRequest = if (downloading) null else { { target = null } },
    ) {
        if (downloading) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
                Text(
                    text = progress?.let { tr("下载中… {0}%", (it * 100).toInt()) } ?: tr("正在准备下载…"),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = tr("取消"), onClick = { target = null }, modifier = Modifier.weight(1f))
                TextButton(
                    text = if (failed) tr("重试") else tr("下载"),
                    onClick = {
                        val requested = target ?: return@TextButton
                        downloading = true
                        progress = null
                        scope.launch {
                            try {
                                repository.download(requested, locale) { progress = it }
                                onChange(requested)
                                target = null
                            } catch (_: IOException) {
                                failed = true
                            } finally {
                                downloading = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
