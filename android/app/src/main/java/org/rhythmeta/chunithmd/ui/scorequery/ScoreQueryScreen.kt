package org.rhythmeta.chunithmd.ui.scorequery

import org.rhythmeta.chunithmd.ui.catalog.rememberSongCoverNavigation
import org.rhythmeta.chunithmd.ui.catalog.SongCoverDecorations

import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.shared.FullChainType
import org.rhythmeta.chunithmd.ui.components.chainStatusColor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.ClearType
import org.rhythmeta.chunithmd.shared.ProfileServer
import org.rhythmeta.chunithmd.shared.ScoreQueryEntry
import org.rhythmeta.chunithmd.shared.ScoreQueryFilterSettings
import org.rhythmeta.chunithmd.shared.ScoreQueryResponse
import org.rhythmeta.chunithmd.shared.ScoreQuerySortMode
import org.rhythmeta.chunithmd.shared.CatalogQuery
import org.rhythmeta.chunithmd.shared.CatalogVersionFormatter
import org.rhythmeta.chunithmd.shared.ScoreQueryDimension
import org.rhythmeta.chunithmd.shared.calculateScoreQuerySummary
import org.rhythmeta.chunithmd.shared.normalizeScoreQueryChartType
import org.rhythmeta.chunithmd.ui.components.GridScoreBadge
import org.rhythmeta.chunithmd.ui.components.GridScoreBadgeLabel
import org.rhythmeta.chunithmd.ui.components.ScoreEntryCard
import org.rhythmeta.chunithmd.ui.components.ScoreEntryBadge
import org.rhythmeta.chunithmd.ui.components.ratingTierBrush
import org.rhythmeta.chunithmd.shared.ScoreRecord
import org.rhythmeta.chunithmd.shared.buildScoreQueryResponse
import org.rhythmeta.chunithmd.shared.displayFullChain
import org.rhythmeta.chunithmd.shared.displayFullCombo
import org.rhythmeta.chunithmd.shared.filterAndSortScoreQueryEntries
import org.rhythmeta.chunithmd.ui.catalog.CatalogPhotoGridState
import org.rhythmeta.chunithmd.ui.catalog.rememberCatalogPhotoGridState
import org.rhythmeta.chunithmd.ui.catalog.CoverGridPage
import org.rhythmeta.chunithmd.ui.components.TrackTopBarContentScroll
import org.rhythmeta.chunithmd.ui.components.ZoomableCoverImage
import org.rhythmeta.chunithmd.ui.components.ZoomableCoverGrid
import org.rhythmeta.chunithmd.ui.components.rememberDebouncedSearch
import org.rhythmeta.chunithmd.ui.catalog.difficultyColor
import org.rhythmeta.chunithmd.ui.catalog.ultimaStripedBrush
import org.rhythmeta.chunithmd.ui.catalog.WORLDS_END_GRADIENT_COLORS
import org.rhythmeta.chunithmd.ui.catalog.CatalogDifficultyFilter
import org.rhythmeta.chunithmd.ui.components.ExpandableBottomSheet
import org.rhythmeta.chunithmd.ui.components.SquircleExtension
import org.rhythmeta.chunithmd.ui.components.clearStatusColor
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
fun ScoreQueryScreen(
    bundle: CatalogBundle?,
    activeServer: ProfileServer,
    records: List<ScoreRecord>,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    contentTopPadding: Dp,
    searchScrollConnection: androidx.compose.ui.input.nestedscroll.NestedScrollConnection,
    topBarScrollConnection: androidx.compose.ui.input.nestedscroll.NestedScrollConnection,
    searchText: String,
    searchExpanded: Boolean,
    filterSettings: ScoreQueryFilterSettings,
    displayMode: org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode,
    sortMode: ScoreQuerySortMode,
    ascending: Boolean,
    filterOpen: Boolean,
    summaryDimension: ScoreQueryDimension,
    onSummaryDimensionChange: (ScoreQueryDimension) -> Unit,
    onFilterSettingsChange: (ScoreQueryFilterSettings) -> Unit,
    onFilterDismiss: () -> Unit,
    onOpenSong: (String) -> Unit,
) {
    val debouncedSearch by rememberDebouncedSearch(searchText)
    val appliedSearch = if (searchExpanded) debouncedSearch else ""
    val browsingGridState = rememberCatalogPhotoGridState(CoverGridPage.ScoreQuery)
    val searchGridState = rememberSaveable(saver = CatalogPhotoGridState.Saver) { CatalogPhotoGridState() }
    val browsingListState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val gridState = if (searchExpanded) searchGridState else browsingGridState
    val listState = if (searchExpanded) searchListState else browsingListState
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) searchGridState.zoom = browsingGridState.zoom
    }
    LaunchedEffect(searchExpanded, appliedSearch, filterSettings) {
        if (searchExpanded) {
            searchListState.requestScrollToItem(0)
            searchGridState.requestScrollToItem(0)
        }
    }
    if (bundle == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val response by produceState<ScoreQueryResponse?>(null, bundle, records, activeServer) {
        value = withContext(Dispatchers.Default) { buildScoreQueryResponse(bundle, records, activeServer) }
    }
    ScoreQueryFilterSheet(filterOpen, bundle, filterSettings, onFilterSettingsChange, onFilterDismiss)
    if (searchExpanded && (searchText.isBlank() || appliedSearch != searchText)) return
    if (response == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val entries = remember(response, appliedSearch, filterSettings, sortMode, ascending) {
        filterAndSortScoreQueryEntries(response!!.entries, appliedSearch, filterSettings, sortMode, ascending)
    }
    val summary = remember(entries, summaryDimension) { calculateScoreQuerySummary(entries, summaryDimension) }
    val summaryContent: @Composable () -> Unit = {
        ScoreQuerySummaryCard(summary, summaryDimension, onSummaryDimensionChange)
    }
    val scrollModifier = if (searchExpanded) {
        Modifier
    } else {
        Modifier.nestedScroll(searchScrollConnection).nestedScroll(topBarScrollConnection)
    }
    if (displayMode == org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.Grid) {
        ScoreQueryGrid(entries, summaryContent, gridState, listState,
            contentTopPadding, jacketBaseUrl, localJacketPath, scrollModifier, onOpenSong)
    } else {
        ScoreQueryList(entries, summaryContent, listState,
            contentTopPadding, jacketBaseUrl, localJacketPath, scrollModifier, onOpenSong)
    }
}

@Composable
fun ScoreQueryToolbarActions(
    displayMode: org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode,
    sortMode: ScoreQuerySortMode,
    ascending: Boolean,
    filterActive: Boolean,
    onDisplayModeChange: (org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode) -> Unit,
    onSortModeChange: (ScoreQuerySortMode) -> Unit,
    onAscendingChange: (Boolean) -> Unit,
    onFilter: () -> Unit,
) {
    IconButton(onClick = {
        onDisplayModeChange(
            if (displayMode == org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.Grid) {
                org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.List
            } else {
                org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.Grid
            },
        )
    }) {
        Icon(
            if (displayMode == org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.Grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
            contentDescription = if (displayMode == org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode.Grid) tr("列表视图") else tr("网格视图"),
        )
    }
    var sortOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { sortOpen = !sortOpen }) { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = tr("排序")) }
        WindowListPopup(show = sortOpen, alignment = PopupPositionProvider.Align.End, enableWindowDim = true, onDismissRequest = { sortOpen = false }) {
            ListPopupColumn {
                ScoreQuerySortMode.entries.forEachIndexed { index, option ->
                    DropdownImpl(
                        text = when (option) {
                            ScoreQuerySortMode.Rating -> "Rating"
                            ScoreQuerySortMode.Score -> tr("分数")
                            ScoreQuerySortMode.Level -> tr("定数")
                        },
                        optionSize = ScoreQuerySortMode.entries.size,
                        isSelected = option == sortMode,
                        index = index,
                        onSelectedIndexChange = { onSortModeChange(option); sortOpen = false },
                    )
                }
                Row(Modifier.fillMaxWidth().clickable {
                    onAscendingChange(!ascending)
                    sortOpen = false
                }.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (ascending) "↑" else "↓", style = MiuixTheme.textStyles.title3, color = MiuixTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(if (ascending) tr("升序") else tr("降序"), style = MiuixTheme.textStyles.body1)
                }
            }
        }
    }
    IconButton(onClick = onFilter) {
        Icon(Icons.Rounded.FilterList, contentDescription = tr("筛选"), tint = if (filterActive) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ScoreQueryGrid(
    entries: List<ScoreQueryEntry>,
    summaryContent: @Composable () -> Unit,
    state: CatalogPhotoGridState,
    listState: LazyListState,
    contentTopPadding: Dp,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    scrollModifier: Modifier,
    onOpenSong: (String) -> Unit,
) {
    if (entries.isEmpty()) {
        ScoreQueryList(entries, summaryContent, listState, contentTopPadding, jacketBaseUrl, localJacketPath,
            scrollModifier, onOpenSong)
        return
    }
    ZoomableCoverGrid(
        modifier = Modifier.fillMaxSize().then(scrollModifier),
        contentTopPadding = contentTopPadding,
        contentBottomPadding = 32.dp,
        items = entries,
        state = state,
        itemKey = ScoreQueryEntry::sheetKey,
        header = {
            Box(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.background)
                .padding(horizontal = 12.dp, vertical = 8.dp)) {
                summaryContent()
            }
        },
    ) { entry, columns, imageSize, filler ->
        ScoreQueryGridCell(entry, jacketBaseUrl, localJacketPath, filler,
            columns, imageSize, state.transforming) { onOpenSong(entry.songId) }
    }
}

@Composable
private fun ScoreQueryGridCell(
    entry: ScoreQueryEntry,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    filler: Boolean,
    columns: Int,
    imageSize: Int,
    animateCoverChanges: Boolean,
    onClick: () -> Unit,
) {
    val accent = difficultyColor(if (entry.type.equals("we", true)) "world's end" else entry.difficulty)
    val accentBrush = scoreDifficultyBrush(entry)
    val borderWidth = if (columns == 3) 2.dp else 1.dp
    val coverNavigation = rememberSongCoverNavigation(entry.songId, onClick, 8.dp, key = entry, enabled = !filler,
        cardColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f),
        cardBorderColor = accent,
        cardBorderBrush = accentBrush,
        cardBorderWidth = borderWidth)
    val model = remember(entry.imageName, jacketBaseUrl, localJacketPath) {
        localJacketPath(entry.imageName)?.let(::File)
            ?: jacketBaseUrl.trimEnd('/').takeIf { it.isNotBlank() }?.let { it + "/" + entry.imageName.trimStart('/') }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).then(coverNavigation.modifier)
            .squircleSurface(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f), 8.dp, extension = SquircleExtension)
            .clickable(enabled = !filler, onClick = coverNavigation::open)
            .then(if (filler) Modifier.clearAndSetSemantics {} else Modifier.semantics(mergeDescendants = true) {
                contentDescription = "${entry.title}, ${entry.difficulty}, ${entry.rank}"
            }),
    ) {
        ZoomableCoverImage(model, imageSize, animateCoverChanges,
            Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
            onPainterChanged = coverNavigation::onPainter, fallbackPainter = coverNavigation.source.painter)
        SongCoverDecorations(coverNavigation) {
            GridScoreBadge(
                labels = scoreQueryBadgeLabels(entry),
                compact = columns == 5,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
        Box(
            Modifier.fillMaxSize().then(
                if (accentBrush != null) Modifier.border(borderWidth, accentBrush, RoundedCornerShape(8.dp))
                else Modifier.squircleBorder(borderWidth, accent, 8.dp, extension = SquircleExtension),
            ),
        )
    }
}

@Composable
private fun scoreQueryBadgeLabels(entry: ScoreQueryEntry): List<GridScoreBadgeLabel> = buildList {
    add(GridScoreBadgeLabel(tr(entry.rank), rankColor(entry.rank)))
    displayFullCombo(entry.fullCombo)?.let { add(GridScoreBadgeLabel(tr(it), comboColor(it))) }
    displayFullChain(entry.fullChain)?.let { add(GridScoreBadgeLabel(tr(it), chainColor(it))) }
}

@Composable
private fun ScoreQueryList(
    entries: List<ScoreQueryEntry>,
    summaryContent: @Composable () -> Unit,
    listState: LazyListState,
    contentTopPadding: Dp,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    scrollModifier: Modifier,
    onOpenSong: (String) -> Unit,
) {
    TrackTopBarContentScroll(listState)
    LazyColumn(
        modifier = Modifier.fillMaxSize().then(scrollModifier),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, top = contentTopPadding + 8.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "stats") { summaryContent() }
        if (entries.isEmpty()) item(key = "empty") { ScoreQueryEmpty() }
        else items(entries, key = ScoreQueryEntry::sheetKey) { entry ->
            ScoreQueryListRow(entry, jacketBaseUrl, localJacketPath) { onOpenSong(entry.songId) }
        }
    }
}

@Composable
private fun ScoreQueryListRow(
    entry: ScoreQueryEntry,
    jacketBaseUrl: String,
    localJacketPath: (String) -> String?,
    onClick: () -> Unit,
) {
    ScoreEntryCard(
        songId = entry.songId,
        chartKey = entry.sheetKey,
        title = entry.title,
        imageName = entry.imageName,
        difficulty = if (entry.type.equals("we", true)) "world's end" else entry.difficulty,
        rank = entry.rank,
        score = entry.score,
        value = if (entry.hasRating) String.format(Locale.ROOT, "%.2f", entry.rating) else "—",
        caption = if (entry.hasRating) tr("定数 {0}", String.format(Locale.ROOT, "%.1f", entry.level)) else tr("WORLD'S END"),
        valueBrush = if (entry.hasRating) {
            ratingTierBrush(entry.rating, MiuixTheme.colorScheme.background.luminance() < 0.5f)
        } else {
            SolidColor(MiuixTheme.colorScheme.onSurfaceVariantSummary)
        },
        jacketBaseUrl = jacketBaseUrl,
        localJacketPath = localJacketPath,
        onClick = onClick,
    ) {
        ClearType.displayName(entry.clear)?.let { ScoreEntryBadge(tr(it), clearStatusColor(entry.clear)) }
        displayFullCombo(entry.fullCombo)?.let { ScoreEntryBadge(tr(it), comboColor(it)) }
        displayFullChain(entry.fullChain)?.let { ScoreEntryBadge(tr(it), chainColor(it)) }
    }
}

private fun scoreDifficultyBrush(entry: ScoreQueryEntry): Brush? = when {
    entry.type.equals("we", ignoreCase = true) -> {
        Brush.horizontalGradient(WORLDS_END_GRADIENT_COLORS)
    }
    entry.difficulty.equals("ultima", ignoreCase = true) -> ultimaStripedBrush()
    else -> null
}

@Composable
private fun ScoreQueryEmpty() {
    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
        Text(tr("没有符合条件的成绩"), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun ScoreQueryFilterSheet(
    visible: Boolean,
    bundle: CatalogBundle,
    settings: ScoreQueryFilterSettings,
    onSettingsChange: (ScoreQueryFilterSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val categories = remember(bundle) { CatalogQuery.availableCategories(bundle) }
    val versions = remember(bundle) { CatalogQuery.availableVersions(bundle).asReversed() }
    val types = remember(bundle) { CatalogQuery.availableTypes(bundle).map(::normalizeScoreQueryChartType).distinct() }
    ExpandableBottomSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        expandActionLabel = tr("展开"),
        collapseActionLabel = tr("收起到半屏"),
        expandedStateDescription = tr("已全屏展开"),
        halfExpandedStateDescription = tr("半屏"),
        header = {
            IconButton(onClick = { onSettingsChange(ScoreQueryFilterSettings()) }, modifier = Modifier.align(Alignment.CenterStart)) { Icon(Icons.Rounded.RestartAlt, contentDescription = tr("重置筛选")) }
            Text(tr("筛选"), style = MiuixTheme.textStyles.title3, modifier = Modifier.align(Alignment.Center))
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) { Icon(Icons.Rounded.Check, contentDescription = tr("完成"), tint = MiuixTheme.colorScheme.primary) }
        },
    ) { topInset ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, top = topInset + 12.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                CatalogDifficultyFilter(
                    difficulties = settings.difficulties,
                    minLevel = settings.minLevel,
                    maxLevel = settings.maxLevel,
                    onDifficultyChange = { onSettingsChange(settings.copy(difficulties = it)) },
                    onRangeChange = { min, max -> onSettingsChange(settings.copy(minLevel = min, maxLevel = max)) },
                )
            }
            item {
                ScoreFilterGroup(tr("分类"), categories, settings.categories, { MiuixTheme.colorScheme.primary }) {
                    onSettingsChange(settings.copy(categories = settings.categories.toggle(it)))
                }
            }
            item {
                ScoreFilterGroup(tr("版本"), versions, settings.versions, { MiuixTheme.colorScheme.primary },
                    labelFor = CatalogVersionFormatter::badge) {
                    onSettingsChange(settings.copy(versions = settings.versions.toggle(it)))
                }
            }
            if (types.size > 1) item {
                ScoreFilterGroup(tr("谱面类型"), types, settings.types, { MiuixTheme.colorScheme.primary },
                    labelFor = { if (it == "we") tr("WORLD'S END") else it.uppercase(Locale.ROOT) }) {
                    onSettingsChange(settings.copy(types = settings.types.toggle(it)))
                }
            }
            item { ScoreFilterGroup(tr("评级"), RankOptions, settings.ranks, ::rankColor) { onSettingsChange(settings.copy(ranks = settings.ranks.toggle(it))) } }
            item {
                ScoreFilterGroup(
                    title = tr("CLEAR"),
                    options = ClearOptions,
                    selected = settings.clears,
                    colorFor = { label -> clearStatusColor(ClearType.entries.firstOrNull { it.displayName == label }?.wireValue) },
                ) { onSettingsChange(settings.copy(clears = settings.clears.toggle(it))) }
            }
            item { ScoreFilterGroup(tr("Full Combo"), ComboOptions, settings.fullCombos, ::comboColor) { onSettingsChange(settings.copy(fullCombos = settings.fullCombos.toggle(it))) } }
            item { ScoreFilterGroup(tr("Full Chain"), ChainOptions, settings.fullChains, ::chainColor) { onSettingsChange(settings.copy(fullChains = settings.fullChains.toggle(it))) } }
        }
    }
}

@Composable
private fun ScoreFilterGroup(
    title: String,
    options: List<String>,
    selected: Set<String>,
    colorFor: @Composable (String) -> Color,
    labelFor: (String) -> String = { tr(it) },
    onToggle: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(start = 4.dp))
        Card(Modifier.fillMaxWidth(), cornerRadius = 16.dp, insideMargin = PaddingValues(14.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                options.forEach { option ->
                    ScoreFilterChip(
                        title = labelFor(option),
                        selected = option in selected,
                        color = colorFor(option),
                        onClick = { onToggle(option) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreFilterChip(
    title: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    val background = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val borderColor = if (selected) color.copy(alpha = 0.55f) else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val contentColor = if (selected) Color.White else MiuixTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .squircleSurface(if (selected) color else background, 50.dp, extension = SquircleExtension)
            .border(1.dp, borderColor, CircleShape)
            .toggleable(selected, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = MiuixTheme.textStyles.footnote1, color = contentColor, maxLines = 1)
    }
}

@Composable
fun ScoreQueryHomeCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(modifier.height(140.dp), cornerRadius = 16.dp, insideMargin = PaddingValues(16.dp), colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer), onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ViewList, contentDescription = null, modifier = Modifier.size(30.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("成绩查询"), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
            Text(tr("查询歌曲成绩"), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 2)
        }
    }
}

private fun Set<String>.toggle(value: String): Set<String> = if (value in this) this - value else this + value
private val RankOptions = listOf("SSS+", "SSS", "SS+", "SS", "S+", "S", "AAA", "AA", "A", "BBB", "BB", "B", "C", "D")
private val ComboOptions = listOf("FC", "AJ", "AJC")
private val ChainOptions = FullChainType.entries.map(FullChainType::displayName)
private val ClearOptions = ClearType.entries.map(ClearType::displayName)

@Composable internal fun rankColor(value: String): Color = when (value) {
    "SSS+", "SSS" -> Color(0xFFFFD900)
    "SS+", "SS" -> Color(0xFFFFB300)
    "S+", "S" -> Color(0xFFFF8F00)
    "AAA" -> Color(0xFFB66DDB)
    "AA" -> Color(0xFF5B9BD5)
    "A" -> Color(0xFF5DAE68)
    else -> MiuixTheme.colorScheme.primary
}
@Composable internal fun comboColor(value: String): Color = when (value) {
    "AJC" -> Color(0xFFE2B93B)
    "AJ" -> Color(0xFFF0A64A)
    else -> Color(0xFF56A6D9)
}
@Composable internal fun chainColor(value: String): Color = chainStatusColor(value)
