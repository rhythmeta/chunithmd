package org.rhythmeta.chunithmd.ui.dan

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.DanCourse
import org.rhythmeta.chunithmd.shared.DanSongIndex
import org.rhythmeta.chunithmd.shared.DanTrack
import org.rhythmeta.chunithmd.shared.ScoreRecord
import org.rhythmeta.chunithmd.shared.damageLabel
import org.rhythmeta.chunithmd.shared.danPools
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.shared.poolTitle
import org.rhythmeta.chunithmd.shared.recoveryLabel
import org.rhythmeta.chunithmd.ui.components.SongListScrollBar
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.TrackTopBarContentScroll
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayDialog

@Composable
internal fun DanHomeCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.height(140.dp),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(16.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        onClick = onClick,
    ) {
        Icon(Icons.Rounded.MilitaryTech, null, Modifier.size(30.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        Spacer(Modifier.height(12.dp))
        Text(tr("段位认定"), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
        Caption(tr("历代课程与曲目"))
    }
}

private data class DanChoices(val title: String, val charts: List<DanTrack>)

@Composable
internal fun DanScreen(
    padding: PaddingValues,
    connection: NestedScrollConnection,
    version: String? = null,
    className: String? = null,
    bundle: CatalogBundle?,
    onOpenResources: () -> Unit,
    scores: Map<String, ScoreRecord> = emptyMap(),
    jacketBaseUrl: String = "",
    localJacketPath: (String) -> String? = { null },
    onOpenSong: (String) -> Unit = {},
    onOpenClass: (String, String) -> Unit = { _, _ -> },
) {
    val data = bundle?.dan
    if (data == null) {
        Column(
            Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Caption(tr("请更新静态数据以查看段位。"))
            TextButton(tr("静态数据"), onClick = onOpenResources)
        }
        return
    }
    val state = rememberLazyListState()
    TrackTopBarContentScroll(state)
    val index = remember(bundle, version) { if (version == null) null else DanSongIndex(bundle.catalog.songs) }
    val courses = remember(data, version, className) {
        data.versions.find { it.name == version }?.classes?.find { it.name == className }?.courses.orEmpty()
    }
    val pools = remember(bundle, version, courses) {
        if (version == null) emptyMap() else bundle.danPools(version, courses)
    }
    // Save only the source slot, not the entire pool, when navigation unloads this entry.
    val tracks = remember(courses) { courses.flatMap { it.tracks } }
    var selectedSlot by rememberSaveable(version, className) { mutableIntStateOf(-1) }
    val selected = remember(selectedSlot, tracks, pools, index) {
        tracks.getOrNull(selectedSlot)?.let { track ->
            val pool = track.poolId?.let(pools::get)
            if (pool != null) DanChoices(pool.poolTitle(), pool.charts)
            else index?.resolve(track)?.variants?.takeIf { it.isNotEmpty() }?.let { DanChoices(track.title, it) }
        }
    }
    val songRow: @Composable (DanTrack) -> Unit = { track ->
        val match = remember(index, track) { index?.resolve(track) }
        val pool = track.poolId?.let(pools::get)
        val expandable = pool != null || !match?.variants.isNullOrEmpty()
        DanSongRow(
            track, pool, match?.song, match?.sheetKey?.let { scores[it]?.score },
            jacketBaseUrl, localJacketPath,
            onOpenSong = onOpenSong,
            onExpand = if (expandable) ({ selectedSlot = tracks.indexOf(track) }) else null,
        )
    }
    val top = padding.calculateTopPadding() + if (version == null) 0.dp else 10.dp
    val side = if (version == null) 16.dp else 14.dp
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().nestedScroll(connection),
            contentPadding = PaddingValues(start = side, end = side, top = top, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(if (version == null) 10.dp else 16.dp),
        ) {
            if (version == null) {
                data.versions.forEach { group ->
                    item { VersionTitle(group.name) }
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp, insideMargin = PaddingValues(0.dp)) {
                            group.classes.forEach { category ->
                                BasicComponent(
                                    title = category.name,
                                    summary = tr("{0} 个课程", category.courses.size),
                                    onClick = { onOpenClass(group.name, category.name) },
                                    endActions = { Chevron() },
                                )
                            }
                        }
                    }
                }
            } else {
                item { VersionTitle(version) }
                if (courses.isEmpty()) item { Caption(tr("段位数据不可用")) }
                items(courses) { course -> CourseCard(course, songRow) }
            }
        }
        SongListScrollBar(state, PaddingValues(top = top, bottom = 36.dp))
    }
    selected?.let { pool ->
        var showChoices by remember(selectedSlot) { mutableStateOf(true) }
        val poolState = rememberLazyListState()
        // Keep the card and its shared cover in the same navigation layer as the course.
        OverlayDialog(
            show = showChoices,
            renderInRootScaffold = false,
            title = pool.title,
            onDismissRequest = { showChoices = false },
            onDismissFinished = { selectedSlot = -1 },
        ) {
            LazyColumn(
                state = poolState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (pool.charts.isEmpty()) item { Caption(tr("没有符合条件的谱面")) }
                items(pool.charts) { chart -> songRow(chart) }
            }
        }
    }
}

@Composable
private fun VersionTitle(name: String) {
    SmallTitle(text = name, insideMargin = PaddingValues(start = 4.dp, top = 10.dp))
}

@Composable
private fun CourseCard(course: DanCourse, songRow: @Composable (DanTrack) -> Unit) {
    val advanced = course.tracks.any { it.difficulty in listOf("MASTER", "ULTIMA", "WE") }
    val accent = if (advanced) Color(0xFFA34EE4) else Color(0xFFE87500)
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(14.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                course.name, style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .squircleSurface(accent.copy(alpha = 0.11f), 14.dp, SquircleExtension)
                    .squircleBorder(1.dp, accent.copy(alpha = 0.16f), 14.dp, SquircleExtension)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Badge(tr("{0}血", course.life), Color(0xFFE75480))
                course.recoveryLabel()?.let { Badge(it, Color(0xFF2E9D61)) }
                Badge(tr("{0} 扣血", course.damageLabel()), Color(0xFFE87500))
            }
            if (course.note.isNotBlank()) Caption(course.note)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                course.tracks.forEach { songRow(it) }
            }
        }
    }
}

@Composable
private fun Badge(label: String, tint: Color) {
    Box(
        modifier = Modifier.fillMaxHeight()
            .squircleSurface(tint.copy(alpha = 0.1f), 50.dp, SquircleExtension)
            .squircleBorder(1.dp, tint.copy(alpha = 0.16f), 50.dp, SquircleExtension)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Bold, color = tint, maxLines = 1,
        )
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable
private fun Chevron() {
    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
}
