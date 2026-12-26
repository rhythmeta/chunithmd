package org.rhythmeta.chunithmd.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Download
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.rhythmeta.chunithmd.score.ScoreRepository
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.UserProfile
import org.rhythmeta.chunithmd.shared.importing.ArchiveImportPolicy
import org.rhythmeta.chunithmd.shared.importing.InvalidArchive
import org.rhythmeta.chunithmd.shared.importing.ScoreImportResult
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun ContentResolver.fileName(uri: Uri): String =
    runCatching {
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')

@Composable
fun ArchiveImportScreen(
    profile: UserProfile?,
    rating: Double,
    scores: ScoreRepository,
    catalog: CatalogBundle?,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
) = key(profile?.id) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ScoreImportResult?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selected = uri
            name = ""
            error = null
            result = null
        }
    }
    LaunchedEffect(selected) {
        val uri = selected ?: return@LaunchedEffect
        name = withContext(Dispatchers.IO) { resolver.fileName(uri) }
    }
    val ready = catalog?.catalog?.songs?.isNotEmpty() == true

    fun importFile() {
        val uri = selected ?: return
        val id = profile?.id ?: return
        val bundle = catalog ?: return
        if (busy) return
        busy = true
        result = null
        error = null
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw InvalidArchive()
                }
                val payload = ArchiveImportPolicy.decode(text)
                result = scores.importArchive(id, payload, bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (_: InvalidArchive) {
                error = tr("请选择有效的 CHUNITHM 存档 JSON 文件。")
            } catch (_: Exception) {
                error = tr("存档导入失败，请检查文件和网络连接。")
            } finally {
                busy = false
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = rememberTopBarLazyListState(),
        contentPadding = PaddingValues(16.dp, contentTopPadding + 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        importHeader(profile, rating, Icons.Rounded.FileOpen, tr("存档导入"),
            tr("将 JSON 存档中的游玩记录和最高成绩导入当前档案。"))
        item {
            ImportSection(tr("步骤 1 · 选择 JSON 文件")) {
                if (name.isNotBlank()) Text(name)
                Button(
                    onClick = { picker.launch(arrayOf("application/json", "text/json", "text/plain")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("选择 JSON 文件")) }
            }
        }
        item {
            ImportSection(tr("步骤 2 · 导入")) {
                ImportPrimaryButton(
                    title = if (busy) tr("正在导入…") else tr("导入成绩"),
                    busy = busy,
                    enabled = ready && profile != null && selected != null,
                    onClick = ::importFile,
                    icon = Icons.Rounded.Download,
                )
                if (!ready) Text(tr("请先下载静态歌曲数据。"))
                error?.let { Text(it, color = MiuixTheme.colorScheme.error) }
            }
        }
        result?.let { item { ImportResultCard(it) } }
    }
}
