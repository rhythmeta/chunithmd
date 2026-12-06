package org.rhythmeta.chunithmd.ui.constanttable

import org.rhythmeta.chunithmd.ui.catalog.rememberSongCoverNavigation
import org.rhythmeta.chunithmd.ui.catalog.SongCoverDecorations
import org.rhythmeta.chunithmd.ui.components.GridScoreBadge
import org.rhythmeta.chunithmd.ui.components.GridScoreBadgeCorner
import org.rhythmeta.chunithmd.ui.components.GridScoreBadgeLabel

import org.rhythmeta.chunithmd.shared.localization.tr

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.CatalogFilters
import org.rhythmeta.chunithmd.shared.ChunithmConstantTableRange
import org.rhythmeta.chunithmd.shared.ConstantTableEntry
import org.rhythmeta.chunithmd.shared.ConstantTableRangeValue
import org.rhythmeta.chunithmd.shared.ConstantTableResponse
import org.rhythmeta.chunithmd.shared.ConstantTableSection
import org.rhythmeta.chunithmd.shared.ConstantTableSettings
import org.rhythmeta.chunithmd.shared.ProfileServer
import org.rhythmeta.chunithmd.shared.ScoreRecord
import org.rhythmeta.chunithmd.shared.buildConstantTableResponse
import org.rhythmeta.chunithmd.shared.buildWeTableResponse
import org.rhythmeta.chunithmd.shared.constantTableRangeLabel
import org.rhythmeta.chunithmd.shared.constantTableRangeSections
import org.rhythmeta.chunithmd.shared.weTableSections
import org.rhythmeta.chunithmd.shared.filterConstantTableEntries
import org.rhythmeta.chunithmd.ui.best.BestTableImageShare
import org.rhythmeta.chunithmd.ui.catalog.WORLDS_END_GRADIENT_COLORS
import org.rhythmeta.chunithmd.ui.catalog.difficultyColor
import org.rhythmeta.chunithmd.ui.catalog.ultimaStripedBrush
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.TrackTopBarContentScroll
import org.rhythmeta.chunithmd.ui.components.squircleShape
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ConstantTableScreen(
    bundle: CatalogBundle?,
    activeServer: ProfileServer,
    records: List<ScoreRecord>,
    favoriteSongIds: Set<String>,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    contentTopPadding: Dp,
    topBarScrollConnection: NestedScrollConnection,
    filterSettings: CatalogFilters,
    filterOpen: Boolean,
    exportRequested: Boolean,
    onFilterSettingsChange: (CatalogFilters) -> Unit,
    onFilterDismiss: () -> Unit,
    onExportRequestHandled: () -> Unit,
    onOpenSong: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val darkTheme = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val preferences = remember(context) { ConstantTablePreferencesRepository(context) }
    val storedSettings by preferences.settings.collectAsState(initial = ConstantTableSettings())
    var includeScores by remember { mutableStateOf(storedSettings.includeScores) }
    var minConstant by remember { mutableStateOf(storedSettings.minConstant) }
    var maxConstant by remember { mutableStateOf(storedSettings.maxConstant) }
    var appliedMin by remember { mutableStateOf(storedSettings.minConstant) }
    var appliedMax by remember { mutableStateOf(storedSettings.maxConstant) }
    var previousMin by remember { mutableStateOf(storedSettings.minConstant) }
    var previousMax by remember { mutableStateOf(storedSettings.maxConstant) }
    var worldsEnd by remember { mutableStateOf(storedSettings.worldsEnd) }
    var settingsWritePending by remember { mutableIntStateOf(0) }
    var exportAction by remember { mutableStateOf<ConstantTableExportAction?>(null) }
    LaunchedEffect(storedSettings) {
        if (settingsWritePending == 0) {
            minConstant = storedSettings.minConstant
            maxConstant = storedSettings.maxConstant
            appliedMin = storedSettings.minConstant
            appliedMax = storedSettings.maxConstant
            includeScores = storedSettings.includeScores
            previousMin = storedSettings.minConstant
            previousMax = storedSettings.maxConstant
            worldsEnd = storedSettings.worldsEnd
        }
    }
    val response by produceState<ConstantTableResponse?>(null, bundle, records, activeServer, favoriteSongIds, worldsEnd) {
        value = bundle?.let { catalog ->
            withContext(Dispatchers.Default) {
                if (worldsEnd) buildWeTableResponse(catalog, records, activeServer, favoriteSongIds)
                else buildConstantTableResponse(catalog, records, activeServer, favoriteSongIds)
            }
        }
    }
    val tableFilterSettings = remember(filterSettings, worldsEnd) {
        if (worldsEnd) filterSettings.copy(categories = emptySet()) else filterSettings
    }
    val filteredEntries = remember(response, tableFilterSettings) {
        response?.let { loaded -> filterConstantTableEntries(loaded.entries, tableFilterSettings) }.orEmpty()
    }
    // Same 180 ms debounce as maimaid: the thumb and value stay immediate, but the expensive
    // sections/posters only follow after the drag settles; releasing applies without waiting.
    LaunchedEffect(minConstant, maxConstant) {
        if (minConstant == appliedMin && maxConstant == appliedMax) return@LaunchedEffect
        delay(180)
        appliedMin = minConstant
        appliedMax = maxConstant
    }
    val rangeLabel = remember(appliedMin, appliedMax, worldsEnd) {
        if (worldsEnd) "★1–5" else constantTableRangeLabel(appliedMin, appliedMax)
    }
    val sections = remember(filteredEntries, appliedMin, appliedMax, worldsEnd) {
        if (worldsEnd) weTableSections(filteredEntries)
        else constantTableRangeSections(filteredEntries, appliedMin, appliedMax)
    }
    val rangePending = !worldsEnd && (minConstant != appliedMin || maxConstant != appliedMax)
    val loadedResponse = response
    val catalogVersion = remember(bundle) { bundle?.catalog?.versions?.lastOrNull()?.version.orEmpty() }
    val serverLabel = when (activeServer) {
        ProfileServer.Jp -> tr("日服")
        ProfileServer.Intl -> tr("国际服")
        ProfileServer.Cn -> tr("国服")
    }
    val setRange: (Double, Double) -> Unit = { requestedMin, requestedMax ->
        val adjusted = ChunithmConstantTableRange.adjust(
            current = ConstantTableRangeValue(minConstant, maxConstant),
            minLevel = requestedMin,
            maxLevel = requestedMax,
            previous = ConstantTableRangeValue(previousMin, previousMax),
        )
        previousMin = requestedMin
        previousMax = requestedMax
        minConstant = adjusted.minimum
        maxConstant = adjusted.maximum
    }
    val persistRange: () -> Unit = {
        val requestedMin = minConstant
        val requestedMax = maxConstant
        appliedMin = requestedMin
        appliedMax = requestedMax
        settingsWritePending += 1
        scope.launch {
            try {
                preferences.setRange(requestedMin, requestedMax)
            } finally {
                settingsWritePending -= 1
            }
        }
    }
    val persistIncludeScores: (Boolean) -> Unit = { value ->
        includeScores = value
        settingsWritePending += 1
        scope.launch {
            try {
                preferences.setIncludeScores(value)
            } finally {
                settingsWritePending -= 1
            }
        }
    }
    val persistWorldsEnd: (Boolean) -> Unit = { value ->
        worldsEnd = value
        settingsWritePending += 1
        scope.launch {
            try {
                preferences.setWorldsEnd(value)
            } finally {
                settingsWritePending -= 1
            }
        }
    }
    suspend fun runExport(action: ConstantTableExportAction): String? = try {
        exportConstantTable(
            context = context,
            action = action,
            rangeLabel = rangeLabel,
            sections = sections,
            includeScores = includeScores,
            localJacketPath = localJacketPath,
            darkTheme = darkTheme,
            filterSettings = tableFilterSettings,
            version = if (worldsEnd) "" else catalogVersion,
            serverLabel = serverLabel,
            worldsEnd = worldsEnd,
        )
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        tr("无法生成图片")
    }
    val launchExport: (ConstantTableExportAction) -> Unit = { action ->
        if (exportAction == null && sections.isNotEmpty() && !rangePending) {
            exportAction = action
            scope.launch {
                val message = try { runExport(action) } finally { exportAction = null }
                if (message != null) snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(exportRequested, sections, rangeLabel, includeScores, worldsEnd, rangePending) {
        if (!exportRequested) return@LaunchedEffect
        if (sections.isEmpty() || exportAction != null || rangePending) {
            onExportRequestHandled()
            return@LaunchedEffect
        }
        exportAction = ConstantTableExportAction.Share
        val message = try { runExport(ConstantTableExportAction.Share) } finally { exportAction = null }
        if (message != null) snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        onExportRequestHandled()
    }

    Box(Modifier.fillMaxSize()) {
        if (response == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            TrackTopBarContentScroll(listState)
            LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(topBarScrollConnection),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, top = contentTopPadding + 12.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "settings") {
                ConstantTableSettingsCard(
                    minConstant = minConstant,
                    maxConstant = maxConstant,
                    includeScores = includeScores,
                    worldsEnd = worldsEnd,
                    chartCount = sections.sumOf { it.entries.size },
                    sectionCount = sections.size,
                    filtered = loadedResponse != null && filteredEntries.size != loadedResponse.entries.size,
                    // maimaid lets either thumb cross the other: the opposite endpoint follows,
                    // so min == max is not a dead stop.
                    onMinimumChange = { requested ->
                        setRange(requested, maxOf(requested, maxConstant))
                    },
                    onMaximumChange = { requested ->
                        setRange(minOf(requested, minConstant), requested)
                    },
                    onRangeChangeFinished = persistRange,
                    onIncludeScoresChange = persistIncludeScores,
                    onWorldsEndChange = persistWorldsEnd,
                )
            }
            item(key = "export") {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ConstantTableExportButton(
                        action = ConstantTableExportAction.SaveToGallery,
                        exportAction = exportAction,
                        enabled = sections.isNotEmpty() && !rangePending,
                        onAction = launchExport,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    ConstantTableExportButton(
                        action = ConstantTableExportAction.Share,
                        exportAction = exportAction,
                        enabled = sections.isNotEmpty() && !rangePending,
                        onAction = launchExport,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            if (sections.isEmpty()) {
                item(key = "empty") { ConstantTableEmpty(worldsEnd = worldsEnd) }
            } else {
                sections.forEachIndexed { index, section ->
                    item(key = "section-${section.constantLabel}") {
                        ConstantTableSectionView(
                            section = section,
                            index = index,
                            includeScores = includeScores,
                            jacketBaseUrl = jacketBaseUrl,
                            localJacketPath = localJacketPath,
                            onOpenSong = onOpenSong,
                        )
                    }
                }
            }
            }
        }
        SnackbarHost(
            state = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
        )
    }
    ConstantTableFilterSheet(
        visible = filterOpen,
        bundle = bundle,
        settings = filterSettings,
        onSettingsChange = onFilterSettingsChange,
        onDismiss = onFilterDismiss,
    )
}

@Composable
fun ConstantTableToolbarActions(
    filterActive: Boolean,
    onFilter: () -> Unit,
) {
    IconButton(onClick = onFilter) {
        Icon(
            Icons.Rounded.FilterList,
            contentDescription = tr("筛选"),
            tint = if (filterActive) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ConstantTableSettingsCard(
    minConstant: Double,
    maxConstant: Double,
    includeScores: Boolean,
    worldsEnd: Boolean,
    chartCount: Int,
    sectionCount: Int,
    filtered: Boolean,
    onMinimumChange: (Double) -> Unit,
    onMaximumChange: (Double) -> Unit,
    onRangeChangeFinished: () -> Unit,
    onIncludeScoresChange: (Boolean) -> Unit,
    onWorldsEndChange: (Boolean) -> Unit,
) {
    SmallTitle(text = tr("定数范围"), insideMargin = PaddingValues(horizontal = 4.dp, vertical = 6.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column {
            Column(
                modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConstantTableLevelSlider(
                    label = tr("最低定数"),
                    value = minConstant,
                    enabled = !worldsEnd,
                    onValueChange = onMinimumChange,
                    onValueChangeFinished = onRangeChangeFinished,
                )
                ConstantTableLevelSlider(
                    label = tr("最高定数"),
                    value = maxConstant,
                    enabled = !worldsEnd,
                    onValueChange = onMaximumChange,
                    onValueChangeFinished = onRangeChangeFinished,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("显示成绩徽标"), style = MiuixTheme.textStyles.body1)
                    Text(tr("在曲绘上显示 Rank、FC/AJ/AJC 和金 FC/铂 FC"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                Switch(checked = includeScores, onCheckedChange = onIncludeScoresChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (worldsEnd) tr("WE 定数表") else tr("普通谱面定数表"), style = MiuixTheme.textStyles.body1)
                    Text(
                        text = if (worldsEnd) {
                            tr("{0} 张 WE 谱面 · {1} 个星级组{2}", chartCount, sectionCount, if (filtered) tr(" · 已筛选") else "")
                        } else {
                            tr("{0} 张谱面 · {1} 个定数{2}", chartCount, sectionCount, if (filtered) tr(" · 已筛选") else "")
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Switch(checked = worldsEnd, onCheckedChange = onWorldsEndChange)
            }
        }
    }
}

@Composable
private fun ConstantTableLevelSlider(
    label: String,
    value: Double,
    enabled: Boolean,
    onValueChange: (Double) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.alpha(if (enabled) 1f else 0.38f)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MiuixTheme.textStyles.body1, modifier = Modifier.weight(1f))
            Text(
                text = String.format(Locale.getDefault(), "%.1f", value),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toDouble()) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 1f..16f,
            steps = 149,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).semantics { contentDescription = label },
        )
    }
}

@Composable
private fun ConstantTableExportButton(
    action: ConstantTableExportAction,
    exportAction: ConstantTableExportAction?,
    enabled: Boolean,
    onAction: (ConstantTableExportAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = exportAction == action
    Button(
        onClick = { onAction(action) },
        enabled = enabled && exportAction == null,
        modifier = modifier,
        colors = if (action == ConstantTableExportAction.SaveToGallery) {
            ButtonDefaults.buttonColors(
                color = MiuixTheme.colorScheme.secondaryContainer,
                contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            ButtonDefaults.buttonColorsPrimary()
        },
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 14.dp),
    ) {
        if (active) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = if (action == ConstantTableExportAction.SaveToGallery) Icons.Rounded.SaveAlt else Icons.Rounded.IosShare,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = if (active) tr("正在生成图片") else if (action == ConstantTableExportAction.SaveToGallery) tr("保存到相册") else tr("分享"),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun ConstantTableSectionView(
    section: ConstantTableSection,
    index: Int,
    includeScores: Boolean,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    onOpenSong: (String) -> Unit,
) {
    val levelColor = if (section.constantLabel.startsWith("★")) MiuixTheme.colorScheme.onSurface else constantLevelColor(section.constantLabel, index)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(section.constantLabel, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold, color = levelColor)
            Text(tr("{0} 张谱面", section.entries.size), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(start = 8.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .squircleSurface(
                    MiuixTheme.colorScheme.surfaceContainer.copy(alpha = if (index % 2 == 0) 0.82f else 0.62f),
                    14.dp,
                    extension = SquircleExtension,
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            section.entries.chunked(5).forEach { rowEntries ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowEntries.forEach { entry ->
                        Box(Modifier.weight(1f)) {
                            ConstantTableJacket(entry, includeScores, jacketBaseUrl, localJacketPath) { onOpenSong(entry.songId) }
                        }
                    }
                    repeat(5 - rowEntries.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ConstantTableJacket(
    entry: ConstantTableEntry,
    includeScores: Boolean,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    onClick: () -> Unit,
) {
    val accent = difficultyColor(if (entry.type.equals("we", true)) "world's end" else entry.difficulty)
    val brush = constantTableBrush(entry)
    val coverNavigation = rememberSongCoverNavigation(entry.songId, onClick, 9.dp, key = entry,
        cardBorderColor = accent,
        cardBorderBrush = brush,
        cardBorderWidth = 1.5.dp)
    val imageModel = remember(entry.imageName, jacketBaseUrl) {
        localJacketPath(entry.imageName)?.let(::File)
            ?: jacketBaseUrl.trimEnd('/').takeIf { it.isNotBlank() }?.let { "$it/${entry.imageName.trimStart('/')}" }
    }
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).then(coverNavigation.modifier).clip(squircleShape(9.dp)).clickable(onClick = coverNavigation::open),
    ) {
        if (imageModel != null) {
            AsyncImage(imageModel, null, Modifier.fillMaxSize(), placeholder = coverNavigation.source.painter, error = coverNavigation.source.painter, onSuccess = { coverNavigation.onPainter(it.painter) }, contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surfaceVariant))
        }
        if (entry.type.equals("we", ignoreCase = true)) {
            Text(
                text = entry.difficulty,
                color = Color(0xFFE6A3C2),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                    .squircleSurface(Color(0xDD17191D), 3.dp, extension = SquircleExtension)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        SongCoverDecorations(coverNavigation) {
            if (includeScores) {
                entry.rank?.let {
                    GridScoreBadge(
                        labels = listOf(GridScoreBadgeLabel(tr(it), rankColor(it))),
                        compact = true,
                        cornerRadius = 9.dp,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
                entry.fullCombo?.let {
                    GridScoreBadge(
                        labels = listOf(GridScoreBadgeLabel(tr(it), comboColor(it))),
                        compact = true,
                        cornerRadius = 9.dp,
                        corner = GridScoreBadgeCorner.BottomStart,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
                entry.fullChain?.let {
                    GridScoreBadge(
                        labels = listOf(GridScoreBadgeLabel(tr(it), chainColor(it))),
                        compact = true,
                        cornerRadius = 9.dp,
                        corner = GridScoreBadgeCorner.TopEnd,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxSize().then(
                if (brush != null) Modifier.border(1.5.dp, brush, RoundedCornerShape(9.dp))
                else Modifier.squircleBorder(1.5.dp, accent, 9.dp, extension = SquircleExtension),
            ),
        )
    }
}

@Composable
private fun ConstantTableEmpty(worldsEnd: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.GridView, contentDescription = null, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(34.dp))
        Text(if (worldsEnd) tr("此筛选组合下暂无谱面") else tr("当前定数范围没有谱面"), style = MiuixTheme.textStyles.title3)
        Text(
            if (worldsEnd) tr("请先更新歌曲目录，或调整 WE 类型与筛选条件。") else tr("请先更新歌曲目录，或调整定数范围与筛选条件。"),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun ConstantTableFilterSheet(
    visible: Boolean,
    bundle: CatalogBundle?,
    settings: CatalogFilters,
    onSettingsChange: (CatalogFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    if (bundle == null) return
    org.rhythmeta.chunithmd.ui.catalog.CatalogFilterDialog(
        show = visible,
        bundle = bundle,
        settings = settings,
        onSettingsChange = onSettingsChange,
        onDismiss = onDismiss,
        includeDifficultyAndType = false,
    )
}

private fun constantTableBrush(entry: ConstantTableEntry): Brush? = when {
    entry.type.equals("we", true) -> Brush.horizontalGradient(WORLDS_END_GRADIENT_COLORS)
    entry.difficulty.equals("ultima", true) -> ultimaStripedBrush()
    else -> null
}

private enum class ConstantTableExportAction {
    SaveToGallery,
    Share,
}

private suspend fun exportConstantTable(
    context: Context,
    action: ConstantTableExportAction,
    rangeLabel: String,
    sections: List<ConstantTableSection>,
    includeScores: Boolean,
    localJacketPath: (String) -> String?,
    darkTheme: Boolean,
    filterSettings: CatalogFilters,
    version: String,
    serverLabel: String,
    worldsEnd: Boolean,
): String? {
    val file = ConstantTableImageExporter.renderToCache(
        context = context,
        rangeLabel = rangeLabel,
        sections = sections,
        includeScores = includeScores,
        localJacketPath = localJacketPath,
        darkTheme = darkTheme,
        filterSettings = filterSettings,
        version = version,
        serverLabel = serverLabel,
        worldsEnd = worldsEnd,
    ) ?: return tr("无法生成图片")
    return when (action) {
        ConstantTableExportAction.SaveToGallery -> try {
            BestTableImageShare.saveToGallery(context, file, prefix = if (worldsEnd) "we-constant-table" else "constant-table")
            tr("已保存到相册")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            tr("保存失败")
        }
        ConstantTableExportAction.Share -> {
            context.startActivity(BestTableImageShare.chooserIntent(context, file, label = if (worldsEnd) tr("WE 定数表") else tr("定数表")))
            null
        }
    }
}

private fun rankColor(value: String): Color = when (value.uppercase(Locale.ROOT)) {
    "SSS+", "SSS" -> Color(0xFFFFD900)
    "SS+", "SS" -> Color(0xFFFFB300)
    "S+", "S" -> Color(0xFFFF8F00)
    "AAA" -> Color(0xFFB66DDB)
    "AA" -> Color(0xFF5B9BD5)
    "A" -> Color(0xFF5DAE68)
    else -> Color(0xFF8E8E93)
}

private fun comboColor(value: String): Color = when (value) {
    "AJC" -> Color(0xFFE2B93B)
    "AJ" -> Color(0xFFF0A64A)
    else -> Color(0xFF56A6D9)
}

private fun chainColor(value: String): Color = if (value.startsWith("金")) Color(0xFFD5A62A) else Color(0xFF9EACBE)

private fun constantLevelColor(label: String, index: Int): Color = when (((label.toDoubleOrNull() ?: 0.0) * 10).toInt() % 10) {
    0, 5 -> Color(0xFFD34A63)
    1, 6 -> Color(0xFF4D78FF)
    2, 7 -> Color(0xFF3F9B74)
    3, 8 -> Color(0xFFB45BFF)
    else -> if (index % 2 == 0) Color(0xFFC84A7B) else Color(0xFF5489FF)
}

@Composable
fun ConstantTableHomeCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(16.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        onClick = onClick,
    ) {
        Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(30.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        Spacer(Modifier.size(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("定数表"), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
            Text(tr("按定数查看全部谱面"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 2)
        }
    }
}
