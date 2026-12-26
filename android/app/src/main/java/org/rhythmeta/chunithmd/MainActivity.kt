package org.rhythmeta.chunithmd

import org.rhythmeta.chunithmd.shared.localization.tr

import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.rhythmeta.chunithmd.collection.SongCollectionRepository
import org.rhythmeta.chunithmd.profile.ProfileAvatarStore
import org.rhythmeta.chunithmd.profile.ProfileRepository
import org.rhythmeta.chunithmd.score.ScoreRepository
import org.rhythmeta.chunithmd.shared.BestTablePreferences
import org.rhythmeta.chunithmd.shared.RatingChartEntry
import org.rhythmeta.chunithmd.shared.buildBestTableEntries
import org.rhythmeta.chunithmd.shared.calculatePlayerRating
import org.rhythmeta.chunithmd.shared.CatalogBundle
import org.rhythmeta.chunithmd.shared.CatalogFilters
import org.rhythmeta.chunithmd.shared.CatalogJson
import org.rhythmeta.chunithmd.shared.CatalogQuery
import org.rhythmeta.chunithmd.shared.CatalogRepository
import org.rhythmeta.chunithmd.shared.CatalogSongFormatter
import org.rhythmeta.chunithmd.shared.CatalogSort
import org.rhythmeta.chunithmd.shared.CatalogSyncStage
import org.rhythmeta.chunithmd.shared.CatalogSyncState
import org.rhythmeta.chunithmd.shared.ScoreQueryDisplayMode
import org.rhythmeta.chunithmd.shared.ScoreQueryPreferences
import org.rhythmeta.chunithmd.shared.ScoreQuerySortMode
import org.rhythmeta.chunithmd.shared.ScoreRecord
import org.rhythmeta.chunithmd.shared.latestPlayableVersion
import org.rhythmeta.chunithmd.shared.profileVersion
import org.rhythmeta.chunithmd.shared.standardPlayerRating
import org.rhythmeta.chunithmd.ui.best.BestTableExportAction
import org.rhythmeta.chunithmd.ui.best.BestTableExportMenu
import org.rhythmeta.chunithmd.ui.best.BestTableHomeCard
import org.rhythmeta.chunithmd.ui.best.BestTableScreen
import org.rhythmeta.chunithmd.ui.catalog.CatalogFilterDialog
import org.rhythmeta.chunithmd.ui.catalog.CatalogPreferencesRepository
import org.rhythmeta.chunithmd.ui.catalog.CatalogScreen
import org.rhythmeta.chunithmd.ui.catalog.CatalogSearchField
import org.rhythmeta.chunithmd.ui.components.rememberTopBarLazyListState
import org.rhythmeta.chunithmd.ui.components.rememberDebouncedSearch
import org.rhythmeta.chunithmd.ui.catalog.CatalogToolbarActions
import org.rhythmeta.chunithmd.ui.catalog.FavoriteSongRepository
import org.rhythmeta.chunithmd.ui.catalog.CatalogListTransitionSource
import org.rhythmeta.chunithmd.ui.catalog.SongCoverSource
import org.rhythmeta.chunithmd.ui.catalog.SongNavigationHost
import org.rhythmeta.chunithmd.ui.catalog.LocalSongNavigationHost
import org.rhythmeta.chunithmd.ui.catalog.CatalogCoverTransition
import org.rhythmeta.chunithmd.ui.catalog.CatalogContainerTransform
import org.rhythmeta.chunithmd.ui.catalog.LocalCatalogCoverTransition
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import org.rhythmeta.chunithmd.ui.catalog.SongDetailScreen
import org.rhythmeta.chunithmd.ui.collections.CollectionsHomeCard
import org.rhythmeta.chunithmd.ui.collections.CollectionsToolbarActions
import org.rhythmeta.chunithmd.ui.collections.SongCollectionsScreen
import org.rhythmeta.chunithmd.ui.collections.rememberCollectionsUiState
import org.rhythmeta.chunithmd.ui.components.AppPageScaffold
import org.rhythmeta.chunithmd.ui.components.LiquidGlassTab
import org.rhythmeta.chunithmd.ui.components.LiquidGlassTabBar
import org.rhythmeta.chunithmd.ui.constanttable.ConstantTableHomeCard
import org.rhythmeta.chunithmd.ui.constanttable.ConstantTablePreferencesRepository
import org.rhythmeta.chunithmd.ui.constanttable.ConstantTableScreen
import org.rhythmeta.chunithmd.ui.constanttable.ConstantTableToolbarActions
import org.rhythmeta.chunithmd.ui.dan.DanHomeCard
import org.rhythmeta.chunithmd.ui.dan.DanScreen
import org.rhythmeta.chunithmd.ui.plate.PlateProgressHomeCard
import org.rhythmeta.chunithmd.ui.plate.PlateProgressScreen
import org.rhythmeta.chunithmd.shared.bestRecordsBySheet
import org.rhythmeta.chunithmd.shared.OverPowerCalculator
import org.rhythmeta.chunithmd.shared.OverPowerSort
import org.rhythmeta.chunithmd.ui.components.AutoHidePageSwitcher
import org.rhythmeta.chunithmd.ui.components.rememberPageSwitcherScroll
import org.rhythmeta.chunithmd.ui.overpower.OverPowerSortMenu
import org.rhythmeta.chunithmd.ui.overpower.rememberOverPowerOrder
import org.rhythmeta.chunithmd.shared.OverPowerReport
import org.rhythmeta.chunithmd.ui.overpower.OverPowerHomeCard
import org.rhythmeta.chunithmd.ui.overpower.OverPowerLevelScreen
import org.rhythmeta.chunithmd.ui.overpower.OverPowerScreen
import org.rhythmeta.chunithmd.ui.profile.HomeProfileSwitcherHost
import org.rhythmeta.chunithmd.ui.profile.ProfileEditorSheet
import org.rhythmeta.chunithmd.ui.profile.ProfileScreen
import org.rhythmeta.chunithmd.ui.random.RandomSongHomeCard
import org.rhythmeta.chunithmd.ui.random.RandomSongScreen
import org.rhythmeta.chunithmd.ui.random.RandomSongSessionState
import org.rhythmeta.chunithmd.ui.recommendation.RecommendationHomeCard
import org.rhythmeta.chunithmd.ui.recommendation.RecommendationScreen
import org.rhythmeta.chunithmd.ui.scorequery.ScoreQueryHomeCard
import org.rhythmeta.chunithmd.ui.scorequery.ScoreQueryPreferencesRepository
import org.rhythmeta.chunithmd.ui.scorequery.ScoreQueryScreen
import org.rhythmeta.chunithmd.ui.scorequery.ScoreQueryToolbarActions
import org.rhythmeta.chunithmd.ui.settings.SettingsHome
import org.rhythmeta.chunithmd.ui.settings.StaticResourcesScreen
import org.rhythmeta.chunithmd.ui.settings.ThemeSettingsScreen
import org.rhythmeta.chunithmd.ui.theme.AppThemeSettings
import org.rhythmeta.chunithmd.ui.theme.ChunithmdTheme
import org.rhythmeta.chunithmd.ui.theme.DefaultAppThemeSettings
import org.rhythmeta.chunithmd.ui.theme.LocalEnableBlur
import org.rhythmeta.chunithmd.ui.theme.LocalEnableTopBarProgressiveBlur
import org.rhythmeta.chunithmd.ui.theme.LocalEnableFloatingBottomBar
import org.rhythmeta.chunithmd.ui.theme.LocalEnableFloatingBottomBarBlur
import org.rhythmeta.chunithmd.ui.theme.LocalEnablePredictiveBack
import org.rhythmeta.chunithmd.ui.theme.ThemePreferencesRepository
import org.rhythmeta.chunithmd.ui.theme.SongJacketTheme
import org.rhythmeta.chunithmd.ui.update.AppUpdateViewModel
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.kyant.backdrop.backdrops.layerBackdrop as kyantLayerBackdrop
import org.rhythmeta.chunithmd.shared.community.*
import org.rhythmeta.chunithmd.ui.community.CommunityAliasScreen
import org.rhythmeta.chunithmd.ui.community.CommunityAliasHomeCard
import com.kyant.backdrop.backdrops.rememberLayerBackdrop as rememberKyantLayerBackdrop
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Scaffold

@Serializable
internal sealed interface AppRoute : NavKey {
    @Serializable data object Home : AppRoute
    @Serializable data object Theme : AppRoute
    @Serializable data object Resources : AppRoute
    @Serializable data object Lxns : AppRoute
    @Serializable data object Otogame : AppRoute
    @Serializable data object OtogameLogin : AppRoute
    @Serializable data object Wahlap : AppRoute
    @Serializable data object Archive : AppRoute
    @Serializable data object DivingFish : AppRoute
    @Serializable data object Account : AppRoute
    @Serializable data object CommunityAliases : AppRoute
    @Serializable data object Profiles : AppRoute
    @Serializable data object BestTable : AppRoute
    @Serializable data object RandomSong : AppRoute
    @Serializable data object Recommendations : AppRoute
    @Serializable data object ScoreQuery : AppRoute
    @Serializable data object ConstantTable : AppRoute
    @Serializable data object OverPower : AppRoute
    @Serializable data class OverPowerLevel(val level: String, val hot: Boolean) : AppRoute
    @Serializable data object Dan : AppRoute
    @Serializable data class DanDetail(val version: String, val className: String) : AppRoute
    @Serializable data object PlateProgress : AppRoute
    @Serializable data object Collections : AppRoute
    @Serializable data class CollectionDetail(val collectionId: String) : AppRoute
    @Serializable data class ChartPreview(val songId: String, val chartType: String) : AppRoute
    @Serializable data class SongDetail(val songId: String) : AppRoute
    @Serializable data class CatalogSongDetail(val songId: String, val transitionId: String = "") : AppRoute
}

/** Keeps the decoded catalog across Activity recreation caused by rotation. */
class CatalogStateViewModel : ViewModel() {
    var bundle: CatalogBundle? by mutableStateOf(null)
    var manifest: org.rhythmeta.chunithmd.shared.StaticManifest? by mutableStateOf(null)
    var sync: CatalogSyncState by mutableStateOf(CatalogSyncState())
    var error: String? by mutableStateOf(null)
    /** Whole first-run download size published by the static manifest, once it has been seen. */
    var downloadTotalBytes: Long? by mutableStateOf(null)
        private set
    /** Jacket download progress; null whenever no image pass is running. */
    var imageSync: CatalogSyncState? by mutableStateOf(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var localLoadJob: Job? = null
    private var imageSyncObserver: Job? = null
    var localLoaded by mutableStateOf(false)
        private set
    var isRefreshing by mutableStateOf(false)
        private set

    fun loadLocal(repository: CatalogRepository) {
        if (localLoaded || localLoadJob?.isActive == true) return
        localLoadJob = scope.launch {
            try {
                val local = withContext(Dispatchers.IO) {
                    repository.loadLocal()?.let { it.manifest to CatalogJson.decodeBundle(it.bundleJson) }
                }
                if (local != null) {
                    manifest = local.first
                    bundle = local.second
                    downloadTotalBytes = local.first.sizes?.totalBytes?.takeIf { it > 0L }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A missing or invalid cache is recovered by the first-launch download.
            } finally {
                localLoaded = true
            }
        }
    }

    /** Resolves the whole-download size before the user taps, so onboarding can state it. */
    fun prefetchDownloadSize(repository: CatalogRepository) {
        if (downloadTotalBytes != null) return
        scope.launch {
            val sizes = runCatching { withContext(Dispatchers.IO) { repository.checkForUpdate().manifest.sizes } }
                .getOrNull()
            downloadTotalBytes = sizes?.totalBytes?.takeIf { it > 0L }
        }
    }

    /** Adopts the sizes of a manifest fetched elsewhere, e.g. by the settings screen's check. */
    fun adoptManifestSizes(manifest: org.rhythmeta.chunithmd.shared.StaticManifest) {
        manifest.sizes?.totalBytes?.takeIf { it > 0L }?.let { downloadTotalBytes = it }
    }

    /**
     * Downloads and applies the catalog bundle. The app becomes usable as soon as this returns;
     * jackets keep downloading in [org.rhythmeta.chunithmd.sync.CatalogAssetSyncService].
     */
    fun refresh(context: android.content.Context, repository: CatalogRepository) {
        if (isRefreshing) return
        isRefreshing = true
        error = null
        sync = CatalogSyncState(CatalogSyncStage.Downloading, tr("正在下载歌曲目录"))
        scope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    val snapshot = repository.downloadAndApply { state ->
                        scope.launch { if (isRefreshing) sync = state }
                    }
                    snapshot.manifest to CatalogJson.decodeBundle(snapshot.bundleJson)
                }
                manifest = downloaded.first
                bundle = downloaded.second
                downloadTotalBytes = downloaded.first.sizes?.totalBytes?.takeIf { it > 0L }
                sync = CatalogSyncState(CatalogSyncStage.Ready)
                startImageSync(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: tr("资源同步失败")
                sync = CatalogSyncState(CatalogSyncStage.Failed, error)
            } finally {
                isRefreshing = false
            }
        }
    }

    /**
     * Resumes the jacket pass when a previous run was interrupted, and mirrors its progress for the
     * static-data screen. The download itself lives in a foreground service so it survives the user
     * leaving the app.
     */
    fun startImageSync(context: android.content.Context) {
        val application = context.applicationContext as ChunithmdApplication
        val syncer = application.catalogAssetSyncer
        if (imageSyncObserver == null) {
            imageSyncObserver = scope.launch {
                syncer.progress.collect { imageSync = it }
            }
        }
        if (!syncer.isPending()) return
        // A background start is rejected by the platform on Android 12+; the pending marker keeps the
        // run recoverable on the next foreground launch instead of crashing.
        runCatching { org.rhythmeta.chunithmd.sync.CatalogAssetSyncService.start(context) }
    }

    override fun onCleared() {
        scope.cancel()
    }
}

private val SettingsDetailTransition = object : NavTransition by NavTransitions.MiuixDefault {
    override val motion: NavMotion = NavMotion(
        commit = NavTransitions.MiuixDefault.motion.commit,
        cancel = NavTransitions.MiuixDefault.motion.cancel,
        programmatic = NavSettleSpec.Tween(
            durationMillis = 400,
            easing = FastOutSlowInEasing,
        ),
    )
}

@Composable
private fun NavigationEventGate(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    val parent = LocalNavigationEventDispatcherOwner.current
    if (parent == null) {
        content()
        return
    }
    val dispatcher = remember(parent) {
        NavigationEventDispatcher(parent = parent.navigationEventDispatcher)
    }
    SideEffect { dispatcher.isEnabled = enabled }
    DisposableEffect(dispatcher) {
        onDispose { dispatcher.dispose() }
    }
    val owner = remember(dispatcher) {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher: NavigationEventDispatcher = dispatcher
        }
    }
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, content = content)
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(org.rhythmeta.chunithmd.localization.AndroidAppLanguage.localizedContext(newBase))
    }

    private var exportingLogs = false

    private fun sendLogs() {
        if (exportingLogs) return
        exportingLogs = true
        lifecycleScope.launch {
            try {
                val app = application as ChunithmdApplication
                val uri = org.rhythmeta.chunithmd.diagnostics.LogReportExporter.export(applicationContext, app.crashLogStore)
                val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newRawUri("chunithmd logs", uri)
                }
                startActivity(android.content.Intent.createChooser(share, tr("分享 chunithmd 日志")))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                android.widget.Toast.makeText(this@MainActivity, tr("无法生成或分享日志文件"), android.widget.Toast.LENGTH_LONG).show()
            } finally {
                exportingLogs = false
            }
        }
    }

    private var pendingNetReturn by mutableStateOf(false)
    private fun receiveNetReturn(intent: android.content.Intent?) {
        if (intent?.action == android.content.Intent.ACTION_VIEW &&
            intent.dataString == org.rhythmeta.chunithmd.wahlap.NetLinks.RETURN_URI
        ) {
            pendingNetReturn = true
            intent.data = null
        }
    }

    private var pendingCollectionLink by mutableStateOf<String?>(null)
    private fun receiveCollection(intent: android.content.Intent?) {
        val url = intent?.data?.takeIf { it.scheme == "chunithmd" && it.host == "collection" } ?: return
        pendingCollectionLink = url.toString()
    }

    private val accountClient by lazy { org.rhythmeta.chunithmd.shared.account.RhythmetaClient(org.rhythmeta.chunithmd.account.AndroidSecretStore(applicationContext)) }
    private fun receiveAuth(intent: android.content.Intent?) {
        val url = intent?.data?.takeIf { it.scheme == "chunithmd" && it.host == "auth" } ?: return
        lifecycleScope.launch {
            try { accountClient.handleCallback(url.toString()) }
            catch(error: Exception) { android.widget.Toast.makeText(this@MainActivity, error.message ?: tr("登录失败"), android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveAuth(intent)
        receiveCollection(intent)
        receiveNetReturn(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        window.isNavigationBarContrastEnforced = false
        val repository = (application as ChunithmdApplication).catalogRepository
        val profileRepository = ProfileRepository(applicationContext)
        val scoreRepository = ScoreRepository(applicationContext, profileRepository)
        val favoriteSongRepository = FavoriteSongRepository(applicationContext)
        val profileAvatarStore = ProfileAvatarStore(applicationContext)
        val bestTablePreferencesRepository = org.rhythmeta.chunithmd.ui.best.BestTablePreferencesRepository(applicationContext)
        val catalogPreferencesRepository = CatalogPreferencesRepository(applicationContext)
        val themeRepository = ThemePreferencesRepository(applicationContext)
        val catalogState = ViewModelProvider(this)[CatalogStateViewModel::class.java]
        val collectionRepository = SongCollectionRepository(applicationContext)
        val backupCoordinator = org.rhythmeta.chunithmd.shared.backup.BackupCoordinator(accountClient,
            org.rhythmeta.chunithmd.account.AndroidSnapshotStore(applicationContext, profileRepository, scoreRepository, collectionRepository, favoriteSongRepository))
        val appUpdateViewModel = ViewModelProvider(
            this,
            AppUpdateViewModel.Factory((application as ChunithmdApplication).appUpdateRepository),
        )[AppUpdateViewModel::class.java]
        receiveAuth(intent)
        receiveCollection(intent)
        receiveNetReturn(intent)
        setContent {
            var recovered by remember { mutableStateOf(false) }
            var recoveryError by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                try { backupCoordinator.recover(); recovered=true }
                catch(error: Exception) { recoveryError=error.message }
            }
            if (!recovered) {
                ChunithmdTheme(DefaultAppThemeSettings) {
                    top.yukonga.miuix.kmp.basic.Text(recoveryError ?: tr("正在恢复本地数据…"), modifier=Modifier.padding(32.dp))
                }
                return@setContent
            }
            val themeSettings by produceState(DefaultAppThemeSettings, themeRepository) {
                themeRepository.settings.collect { value = it }
            }
            ChunithmdTheme(themeSettings) {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density * themeSettings.pageScale, baseDensity.fontScale),
                ) {
                    // MIUIX overlays share a root host above pages and the floating tab bar.
                    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) {
                        org.rhythmeta.chunithmd.ui.onboarding.FirstLaunchGate(catalogState, repository) {
                            CatalogApp(repository, catalogPreferencesRepository, themeRepository, themeSettings, profileRepository, profileAvatarStore, scoreRepository, favoriteSongRepository, bestTablePreferencesRepository, catalogState, collectionRepository, accountClient, backupCoordinator, pendingNetReturn, { pendingNetReturn = false }, pendingCollectionLink, ::sendLogs, appUpdateViewModel) {
                                pendingCollectionLink = null
                                intent?.data = null
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogApp(
    repository: CatalogRepository,
    catalogPreferencesRepository: CatalogPreferencesRepository,
    themeRepository: ThemePreferencesRepository,
    themeSettings: AppThemeSettings,
    profileRepository: ProfileRepository,
    profileAvatarStore: ProfileAvatarStore,
    scoreRepository: ScoreRepository,
    favoriteSongRepository: FavoriteSongRepository,
    bestTablePreferencesRepository: org.rhythmeta.chunithmd.ui.best.BestTablePreferencesRepository,
    catalogState: CatalogStateViewModel,
    collectionRepository: SongCollectionRepository,
    accountClient: org.rhythmeta.chunithmd.shared.account.RhythmetaClient,
    backupCoordinator: org.rhythmeta.chunithmd.shared.backup.BackupCoordinator,
    pendingNetReturn: Boolean,
    onNetReturnConsumed: () -> Unit,
    pendingCollectionLink: String?,
    onSendLogs: () -> Unit,
    appUpdateViewModel: AppUpdateViewModel,
    onCollectionLinkConsumed: () -> Unit,
) {
    var catalogBundle by catalogState::bundle
    val communityContext = LocalContext.current.applicationContext
    val communityStore = remember(accountClient) {
        CommunityAliasStore(RhythmetaCommunityApi(accountClient), FileCommunityAliasCache(communityContext.filesDir.absolutePath))
    }
    val communityState by communityStore.state.collectAsState()
    val bundle = remember(catalogBundle, communityState.approvedAliases, communityState.personalAliases) {
        catalogBundle?.withCommunityAliases(communityState)
    }
    LaunchedEffect(communityStore) { communityStore.observeAccount() }
    LaunchedEffect(communityStore) { communityStore.syncApproved() }
    val collections by collectionRepository.collections.collectAsState(initial = emptyList())
    val collectionsUiState = rememberCollectionsUiState()
    var manifest by catalogState::manifest
    var sync by catalogState::sync
    var error by catalogState::error
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var animateRootTransition by remember { mutableStateOf(true) }
    val rootBackProgress = remember { Animatable(0f) }
    var rootBackSettling by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val debouncedSearch by rememberDebouncedSearch(search)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var catalogSearchFocusRequestToken by rememberSaveable { mutableIntStateOf(0) }
    var restoreCatalogSearchFocus by rememberSaveable { mutableStateOf(false) }
    var sort by remember { mutableStateOf(CatalogSort.Default) }
    var ascending by remember { mutableStateOf(true) }
    var filters by remember { mutableStateOf(CatalogFilters()) }
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var catalogGridMode by rememberSaveable { mutableStateOf(false) }
    var profileCreateRequested by remember { mutableStateOf(false) }
    var bestTableExportAction by remember { mutableStateOf<BestTableExportAction?>(null) }
    var bestTableSettingsRequested by remember { mutableStateOf(false) }
    var bestTableSelectedPage by rememberSaveable { mutableIntStateOf(0) }
    var communityAliasSelectedPage by rememberSaveable { mutableIntStateOf(0) }
    var communityAliasSwitcherVisible by rememberSaveable { mutableStateOf(true) }
    var bestTableSwitcherVisible by rememberSaveable { mutableStateOf(true) }
    var randomSongFilterRequested by remember { mutableStateOf(false) }
    var randomSongFilterActive by remember { mutableStateOf(false) }
    var recommendationSelectedPage by rememberSaveable { mutableIntStateOf(0) }
    var recommendationSwitcherVisible by rememberSaveable { mutableStateOf(true) }
    var scoreQuerySearch by rememberSaveable { mutableStateOf("") }
    var scoreQuerySearchFocusRequestToken by rememberSaveable { mutableIntStateOf(0) }
    var restoreScoreQuerySearchFocus by rememberSaveable { mutableStateOf(false) }
    val scoreQueryRepository = remember(communityContext) { ScoreQueryPreferencesRepository(communityContext) }
    val scoreQueryPreferences by produceState(ScoreQueryPreferences(), scoreQueryRepository) {
        scoreQueryRepository.settings.collect { value = it }
    }
    var scoreQueryFilterDraft by remember { mutableStateOf(scoreQueryPreferences.filters) }
    var scoreQueryDisplayMode by rememberSaveable { mutableStateOf(ScoreQueryDisplayMode.List) }
    var scoreQuerySortMode by rememberSaveable { mutableStateOf(ScoreQuerySortMode.Rating) }
    var scoreQueryAscending by rememberSaveable { mutableStateOf(false) }
    var scoreQueryFilterOpen by remember { mutableStateOf(false) }
    val scoreQueryFilterSettings = if (scoreQueryFilterOpen) scoreQueryFilterDraft else scoreQueryPreferences.filters
    var scoreQuerySearchVisible by remember { mutableStateOf(true) }
    var scoreQuerySearchExpanded by rememberSaveable { mutableStateOf(false) }
    val scoreQuerySearchInteractionSource = remember { MutableInteractionSource() }
    val scoreQuerySearchFocused by scoreQuerySearchInteractionSource.collectIsFocusedAsState()
    var constantTableFilterSettings by remember { mutableStateOf(CatalogFilters()) }
    var constantTableFilterOpen by remember { mutableStateOf(false) }
    var constantTableExportRequested by remember { mutableStateOf(false) }
    var quickEditProfile by remember { mutableStateOf<org.rhythmeta.chunithmd.shared.UserProfile?>(null) }
    val randomSongSessionState = remember { RandomSongSessionState() }
    val activeProfile by profileRepository.activeProfile.collectAsState(initial = null)
    val profileScores by scoreRepository.observeCurrentProfileRecords().collectAsState(initial = emptyList())
    val overPowerReport by key(activeProfile?.id, activeProfile?.server) {
        produceState<OverPowerReport?>(null, catalogBundle, profileScores) {
            val profile = activeProfile
            val catalog = catalogBundle
            value = if (catalog == null || profile == null) null else withContext(Dispatchers.Default) {
                OverPowerCalculator.calculate(catalog, profileScores, profile.id, profile.server)
            }
        }
    }
    val bestTablePreferences by bestTablePreferencesRepository.preferences.collectAsState(initial = BestTablePreferences())
    val gameVersions = remember(bundle) { bundle?.catalog?.versions.orEmpty().asReversed().map { it.version }.distinct() }
    val profileVersion = bundle?.profileVersion(activeProfile?.gameVersion)
    val profileRating by key(activeProfile?.id, profileVersion) {
        produceState(0.0, bundle, profileScores, activeProfile?.server) {
            val profile = activeProfile
            value = if (bundle == null || profile == null) 0.0 else withContext(Dispatchers.Default) {
                val entries = buildBestTableEntries(
                    bundle,
                    profileScores.filter { it.profileId == profile.id },
                    profile.server,
                    profileVersion,
                )
                standardPlayerRating(entries).displayedRating
            }
        }
    }
    val favoriteSongIds by favoriteSongRepository.favoriteSongIds.collectAsState(initial = emptySet())
    val scoresBySheetKey = remember(profileScores) {
        profileScores.bestRecordsBySheet()
    }
    val profileVersions = remember(bundle) {
        org.rhythmeta.chunithmd.shared.ProfileServer.entries.associateWith { server ->
            bundle?.latestPlayableVersion(server)
        }
    }
    val catalogListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val catalogGridState = org.rhythmeta.chunithmd.ui.catalog.rememberCatalogPhotoGridState(
        org.rhythmeta.chunithmd.ui.catalog.CoverGridPage.Catalog,
    )
    val catalogSearchListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val catalogSearchGridState = rememberSaveable(
        saver = org.rhythmeta.chunithmd.ui.catalog.CatalogPhotoGridState.Saver,
    ) { org.rhythmeta.chunithmd.ui.catalog.CatalogPhotoGridState() }
    val songCoverTransitions = remember { androidx.compose.runtime.mutableStateMapOf<String, CatalogCoverTransition>() }
    var catalogCoverTransition by remember { mutableStateOf<CatalogCoverTransition?>(null) }
    val navigationCornerRadius = rememberNavSystemCornerRadius()
    var navigationOrigin by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val constantTablePreferencesRepository = remember(communityContext) {
        ConstantTablePreferencesRepository(communityContext)
    }
    LaunchedEffect(constantTablePreferencesRepository) {
        constantTablePreferencesRepository.filters.collect { constantTableFilterSettings = it }
    }
    val latestOtogameCatalog by rememberUpdatedState(bundle)
    val otogameClient = (communityContext as ChunithmdApplication).otogameClient
    val otogameController = remember(otogameClient, scoreRepository, scope) {
        org.rhythmeta.chunithmd.shared.importing.OtogameImportController(otogameClient, scope) { id, payload ->
            scoreRepository.importOtogame(id, payload, latestOtogameCatalog
                ?: throw org.rhythmeta.chunithmd.shared.importing.OtogameException("catalog_empty"))
        }
    }
    LaunchedEffect(activeProfile?.id, activeProfile?.server) {
        otogameController.selectProfile(activeProfile?.id, activeProfile?.server)
    }
    DisposableEffect(otogameController) { onDispose { otogameController.disconnect() } }
    val latestWahlapCatalog by rememberUpdatedState(bundle)
    val wahlapClient = communityContext.wahlapClient
    val wahlapController = remember(wahlapClient, scoreRepository, scope) {
        org.rhythmeta.chunithmd.shared.importing.WahlapImportController(wahlapClient, scope) { id, payload ->
            scoreRepository.importWahlap(id, payload, latestWahlapCatalog
                ?: throw org.rhythmeta.chunithmd.shared.importing.WahlapException("catalog_empty"))
        }
    }
    LaunchedEffect(activeProfile?.id, activeProfile?.server) {
        wahlapController.selectProfile(activeProfile?.id, activeProfile?.server)
    }
    DisposableEffect(wahlapController) { onDispose { wahlapController.disconnect() } }
    val recommendationSwitcherShowThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    val recommendationSwitcherHideThreshold = with(LocalDensity.current) { 36.dp.toPx() }
    val bestTableSwitcherScrollConnection = rememberPageSwitcherScroll(bestTableSwitcherVisible) {
        bestTableSwitcherVisible = it
    }
    val communityAliasSwitcherShowThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    val communityAliasSwitcherHideThreshold = with(LocalDensity.current) { 36.dp.toPx() }
    val communityAliasSwitcherScrollConnection = remember(
        communityAliasSwitcherShowThreshold,
        communityAliasSwitcherHideThreshold,
    ) {
        object : NestedScrollConnection {
            private var downwardDistance = 0f
            private var upwardDistance = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return super.onPreScroll(available, source)
                when {
                    available.y > 0f -> {
                        upwardDistance = 0f
                        if (communityAliasSwitcherVisible) {
                            downwardDistance = 0f
                        } else {
                            downwardDistance += available.y
                            if (downwardDistance >= communityAliasSwitcherShowThreshold) {
                                communityAliasSwitcherVisible = true
                                downwardDistance = 0f
                            }
                        }
                    }
                    available.y < 0f -> {
                        downwardDistance = 0f
                        if (communityAliasSwitcherVisible) {
                            upwardDistance -= available.y
                            if (upwardDistance >= communityAliasSwitcherHideThreshold) {
                                communityAliasSwitcherVisible = false
                                upwardDistance = 0f
                            }
                        } else {
                            upwardDistance = 0f
                        }
                    }
                }
                return super.onPreScroll(available, source)
            }
        }
    }
    val recommendationSwitcherScrollConnection = remember(
        recommendationSwitcherShowThreshold,
        recommendationSwitcherHideThreshold,
    ) {
        object : NestedScrollConnection {
            private var downwardDistance = 0f
            private var upwardDistance = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return super.onPreScroll(available, source)
                when {
                    available.y > 0f -> {
                        upwardDistance = 0f
                        if (recommendationSwitcherVisible) {
                            downwardDistance = 0f
                        } else {
                            downwardDistance += available.y
                            if (downwardDistance >= recommendationSwitcherShowThreshold) {
                                recommendationSwitcherVisible = true
                                downwardDistance = 0f
                            }
                        }
                    }
                    available.y < 0f -> {
                        downwardDistance = 0f
                        if (recommendationSwitcherVisible) {
                            upwardDistance -= available.y
                            if (upwardDistance >= recommendationSwitcherHideThreshold) {
                                recommendationSwitcherVisible = false
                                upwardDistance = 0f
                            }
                        } else {
                            upwardDistance = 0f
                        }
                    }
                }
                return super.onPreScroll(available, source)
            }
        }
    }

    LaunchedEffect(catalogPreferencesRepository) {
        val saved = catalogPreferencesRepository.preferences.first()
        sort = saved.sort
        ascending = saved.ascending
        filters = saved.filters
    }
    LaunchedEffect(profileRepository) { profileRepository.ensureDefaultProfile() }
    LaunchedEffect(bestTablePreferencesRepository) { bestTablePreferencesRepository.clearLegacyVersion() }
    // Miuix's surface is the page canvas used by the reference navigation shell.
    val pageBackground = MiuixTheme.colorScheme.surface
    val enableBlur = LocalEnableBlur.current
    val navigationBackdrop = rememberKyantLayerBackdrop {
        drawRect(pageBackground)
        drawContent()
    }
    val homeTopBarScrollBehavior = MiuixScrollBehavior()
    var navigationBarHeightPx by remember { mutableIntStateOf(0) }
    val navigationBarBottomSpace = with(LocalDensity.current) { navigationBarHeightPx.toDp() } + 16.dp
    val catalogTopBarScrollBehavior = MiuixScrollBehavior()
    val settingsTopBarScrollBehavior = MiuixScrollBehavior()
    val themeTopBarScrollBehavior = MiuixScrollBehavior()
    val resourcesTopBarScrollBehavior = MiuixScrollBehavior()
    val bestTopBarScrollBehavior = MiuixScrollBehavior()
    val randomSongTopBarScrollBehavior = MiuixScrollBehavior()
    val recommendationTopBarScrollBehavior = MiuixScrollBehavior()
    val scoreQueryTopBarScrollBehavior = MiuixScrollBehavior()
    val constantTableTopBarScrollBehavior = MiuixScrollBehavior()
    val plateProgressTopBarScrollBehavior = MiuixScrollBehavior()
    val collectionsTopBarScrollBehavior = MiuixScrollBehavior()
    val collectionDetailTopBarScrollBehavior = MiuixScrollBehavior()
    val communityTopBarScrollBehavior = MiuixScrollBehavior()
    var searchVisible by remember { mutableStateOf(true) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val searchInteractionSource = remember { MutableInteractionSource() }
    val searchFocused by searchInteractionSource.collectIsFocusedAsState()
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) catalogSearchGridState.zoom = catalogGridState.zoom
    }
    LaunchedEffect(searchExpanded, debouncedSearch) {
        if (searchExpanded) {
            catalogSearchListState.requestScrollToItem(0)
            catalogSearchGridState.requestScrollToItem(0)
        }
    }
    fun cancelCatalogSearch() {
        restoreCatalogSearchFocus = false
        searchExpanded = false
        search = ""
        searchVisible = true
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    fun cancelScoreQuerySearch() {
        restoreScoreQuerySearchFocus = false
        scoreQuerySearchExpanded = false
        scoreQuerySearch = ""
        scoreQuerySearchVisible = true
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    val searchScrollConnection = remember {
        object : NestedScrollConnection {
            private var downDistance = 0f
            private var upDistance = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                when {
                    available.y < 0f -> {
                        downDistance = 0f
                        upDistance -= available.y
                        if (upDistance >= 36f) {
                            searchVisible = false
                            upDistance = 0f
                        }
                    }
                    available.y > 0f -> {
                        upDistance = 0f
                        downDistance += available.y
                        if (downDistance >= 24f) {
                            searchVisible = true
                            downDistance = 0f
                        }
                    }
                }
                return Offset.Zero
            }
        }
    }
    val scoreQuerySearchScrollConnection = remember {
        object : NestedScrollConnection {
            private var downDistance = 0f
            private var upDistance = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                when {
                    available.y < 0f -> {
                        downDistance = 0f
                        upDistance -= available.y
                        if (upDistance >= 36f) {
                            scoreQuerySearchVisible = false
                            upDistance = 0f
                        }
                    }
                    available.y > 0f -> {
                        upDistance = 0f
                        downDistance += available.y
                        if (downDistance >= 24f) {
                            scoreQuerySearchVisible = true
                            downDistance = 0f
                        }
                    }
                }
                return Offset.Zero
            }
        }
    }

    fun refresh() { catalogState.refresh(communityContext, repository) }

    val playableRegion = activeProfile?.server?.wireValue ?: "jp"
    val appliedSearch = if (searchExpanded) debouncedSearch else ""
    val songs = remember(bundle, appliedSearch, sort, ascending, filters, playableRegion, favoriteSongIds) {
        bundle?.let {
            CatalogQuery.filterAndSort(
                it,
                appliedSearch,
                sort,
                ascending,
                filters,
                playableRegion = playableRegion,
                favoriteSongIds = favoriteSongIds,
            )
        }.orEmpty()
    }
    val filterActive = filters.categories.isNotEmpty() || filters.versions.isNotEmpty() ||
        filters.difficulties.isNotEmpty() || filters.types.isNotEmpty() ||
        filters.minLevel != 1.0 || filters.maxLevel != 16.0 ||
        filters.playableOnly || filters.hideDeleted || filters.favoritesOnly
    // Keep the detail page in the same navigation state as the root pages so its
    // enter/exit transition is observable and back can return to Settings.
    val navBackStack = rememberNavBackStack<AppRoute>(AppRoute.Home)
    val currentRoute = navBackStack.lastOrNull()
    LaunchedEffect(currentRoute, selectedTab, restoreCatalogSearchFocus) {
        if (currentRoute == AppRoute.Home && selectedTab == 2 && restoreCatalogSearchFocus) {
            catalogSearchFocusRequestToken++
        }
    }
    LaunchedEffect(currentRoute, selectedTab, searchFocused, restoreCatalogSearchFocus) {
        if (currentRoute == AppRoute.Home && selectedTab == 2 && searchFocused && restoreCatalogSearchFocus) {
            withFrameNanos { }
            keyboardController?.show()
            restoreCatalogSearchFocus = false
        }
    }
    LaunchedEffect(currentRoute, restoreScoreQuerySearchFocus) {
        if (currentRoute == AppRoute.ScoreQuery && restoreScoreQuerySearchFocus) {
            scoreQuerySearchFocusRequestToken++
        }
    }
    LaunchedEffect(currentRoute, scoreQuerySearchFocused, restoreScoreQuerySearchFocus) {
        if (currentRoute == AppRoute.ScoreQuery && scoreQuerySearchFocused && restoreScoreQuerySearchFocus) {
            withFrameNanos { }
            keyboardController?.show()
            restoreScoreQuerySearchFocus = false
        }
    }
    val scannerActivity = androidx.activity.compose.LocalActivity.current
    val scannerVisible = selectedTab == 1 && navBackStack.lastOrNull() == AppRoute.Home
    LaunchedEffect(scannerActivity, scannerVisible) {
        // Keep scanner controls upright; camera orientation follows the physical sensor separately.
        scannerActivity?.requestedOrientation = if (scannerVisible) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun pushRoute(route: AppRoute) {
        if (route is AppRoute.SongDetail || route is AppRoute.CatalogSongDetail) {
            if (currentRoute == AppRoute.Home && selectedTab == 2 && searchFocused) {
                restoreCatalogSearchFocus = true
            }
            if (currentRoute == AppRoute.ScoreQuery && scoreQuerySearchFocused) {
                restoreScoreQuerySearchFocus = true
            }
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        if (route == AppRoute.Recommendations) recommendationSwitcherVisible = true
        if (route == AppRoute.BestTable) bestTableSwitcherVisible = true
        if (route == AppRoute.CommunityAliases) communityAliasSwitcherVisible = true
        if (navBackStack.lastOrNull() != route) {
            navBackStack.add(route)
        }
    }

    fun openSongWithCover(songId: String, bounds: androidx.compose.ui.geometry.Rect,
        painter: androidx.compose.ui.graphics.painter.Painter?, listSource: CatalogListTransitionSource? = null,
        genericSource: SongCoverSource? = null) {
        if (navBackStack.lastOrNull() is AppRoute.CatalogSongDetail || navBackStack.lastOrNull() is AppRoute.SongDetail) return
        val route = AppRoute.CatalogSongDetail(songId, java.util.UUID.randomUUID().toString())
        val transition = CatalogCoverTransition(songId, bounds.translate(-navigationOrigin), painter,
            navigationCornerRadius, isReturning = { route !in navBackStack }, navigationOrigin = { navigationOrigin })
            .also { it.listSource = listSource; it.genericSource = genericSource }
        songCoverTransitions[route.transitionId] = transition
        catalogCoverTransition = transition
        pushRoute(route)
    }

    // An external link can only navigate. It never starts a VPN or an import.
    LaunchedEffect(pendingNetReturn, activeProfile?.id, activeProfile?.server) {
        if (pendingNetReturn && activeProfile != null) {
            if (org.rhythmeta.chunithmd.shared.importing.WahlapImportPolicy.isEligible(activeProfile?.server)) {
                pushRoute(AppRoute.Wahlap)
            }
            onNetReturnConsumed()
        }
    }
    LaunchedEffect(pendingCollectionLink) {
        pendingCollectionLink?.let { link ->
            collectionsUiState.importValue = link
            collectionsUiState.importRequested = true
            pushRoute(AppRoute.Collections)
            onCollectionLinkConsumed()
        }
    }
    fun navigateToTab(index: Int) {
        if (selectedTab == 2 && index != selectedTab && searchExpanded) cancelCatalogSearch()
        animateRootTransition = true
        selectedTab = index
    }

    fun returnToHomeWithoutSecondTransition() {
        animateRootTransition = false
        selectedTab = 0
    }

    val catalogSearchBackEnabled = currentRoute == AppRoute.Home && selectedTab == 2 && searchExpanded
    val scoreQuerySearchBackEnabled = currentRoute == AppRoute.ScoreQuery && scoreQuerySearchExpanded
    val rootBackEnabled = currentRoute == AppRoute.Home && selectedTab != 0 && !catalogSearchBackEnabled
    val predictiveBackEnabled = LocalEnablePredictiveBack.current
    if (LocalEnablePredictiveBack.current) {
        PredictiveBackHandler(enabled = rootBackEnabled) { progress: Flow<BackEventCompat> ->
            try {
                progress.collect { event ->
                    rootBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
                rootBackSettling = true
                rootBackProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                )
                returnToHomeWithoutSecondTransition()
                rootBackProgress.snapTo(0f)
                withFrameNanos { }
                animateRootTransition = true
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    rootBackProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 1f, stiffness = 146f),
                    )
                }
                throw cancelled
            } finally {
                rootBackSettling = false
            }
        }
    } else {
        BackHandler(enabled = rootBackEnabled || catalogSearchBackEnabled) {
            if (catalogSearchBackEnabled) cancelCatalogSearch() else navigateToTab(0)
        }
    }

    @Composable
    fun Modifier.blockPoppedEntryTouches(): Modifier {
        val entryKey = LocalNavTransitionScope.current.entryKey
        return blockTouchesWhile { entryKey !in navBackStack }
    }

    @Composable
    fun AppFrame(
        page: Int,
        topBarScrollBehavior: ScrollBehavior,
        titleOverride: String? = null,
        toolbarActions: @Composable () -> Unit = {},
        toolbarBottom: @Composable () -> Unit = {},
        content: @Composable (PaddingValues, NestedScrollConnection) -> Unit,
    ) {
        val searching = when (page) {
            2 -> searchExpanded
            10 -> scoreQuerySearchExpanded
            else -> false
        }
        AppPageScaffold(
            title = titleOverride ?: when (page) { 22 -> tr("存档导入"); 21 -> tr("从 NET 导入"); 20 -> tr("登录 Otogame"); 19 -> tr("Otogame 游玩记录"); 18 -> tr("LXNS 成绩导入"); 17 -> tr("水鱼成绩导入"); 16 -> tr("社区别名"); 15 -> tr("云端账户"); 14, 13 -> tr("收藏夹"); 12 -> tr("牌子进度"); 11 -> tr("定数表"); 10 -> tr("成绩查询"); 9 -> tr("吃分推荐"); 8 -> tr("随机歌曲"); 7 -> tr("Best 表"); 6 -> tr("用户档案"); 5 -> tr("静态数据"); 4 -> tr("主题"); 3 -> tr("设置"); 0 -> tr("主页"); 1 -> tr("扫描"); else -> tr("歌曲") },
            largeTitle = page != 20,
            titleBarVisible = (!searching).takeIf { page == 2 || page == 10 },
            pageBackground = pageBackground,
            blurEnabled = enableBlur,
            progressiveBlurEnabled = LocalEnableTopBarProgressiveBlur.current,
            topBarScrollBehavior = topBarScrollBehavior,
            modifier = Modifier.blockPoppedEntryTouches(),
            navigationIcon = {
                if (page >= 4) MiuixIconButton(onClick = { navBackStack.removeLastOrNull() }) {
                    MiuixIcon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr("返回"))
                }
            },
            actions = {
                toolbarActions()
                if (page == 13 || page == 14) {
                    CollectionsToolbarActions(collectionsUiState, detail = page == 14)
                }
                if (page == 2 && bundle != null) {
                    CatalogToolbarActions(
                        gridMode = catalogGridMode,
                        onGridToggle = {
                            val lastIndex = songs.lastIndex.coerceAtLeast(0)
                            if (catalogGridMode) {
                                catalogListState.requestScrollToItem(catalogGridState.firstVisibleItemIndex.coerceAtMost(lastIndex))
                            } else {
                                catalogGridState.requestScrollToItem(catalogListState.firstVisibleItemIndex.coerceAtMost(lastIndex))
                            }
                            catalogGridMode = !catalogGridMode
                        },
                        sortOpen = sortOpen,
                        sort = sort,
                        ascending = ascending,
                        filterActive = filterActive,
                        onSortToggle = { sortOpen = !sortOpen },
                        onSort = {
                            sort = it
                            sortOpen = false
                            scope.launch { catalogPreferencesRepository.setSort(it) }
                        },
                        onAscending = {
                            ascending = !ascending
                            sortOpen = false
                            scope.launch { catalogPreferencesRepository.setAscending(ascending) }
                        },
                        onFilter = { filterOpen = true },
                    )
                }
                if (page == 6) {
                    MiuixIconButton(onClick = { profileCreateRequested = true }) {
                        MiuixIcon(Icons.Rounded.PersonAdd, contentDescription = tr("新建档案"))
                    }
                }
                if (page == 7) {
                    MiuixIconButton(onClick = { bestTableSettingsRequested = true }) {
                        MiuixIcon(Icons.Rounded.FilterList, contentDescription = tr("筛选"))
                    }
                    BestTableExportMenu(
                        exporting = bestTableExportAction != null,
                        onActionSelected = { bestTableExportAction = it },
                    )
                }
                if (page == 8) {
                    MiuixIconButton(onClick = { randomSongFilterRequested = true }) {
                        MiuixIcon(
                            Icons.Rounded.FilterList,
                            contentDescription = tr("筛选"),
                            tint = if (randomSongFilterActive) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (page == 10) {
                    ScoreQueryToolbarActions(
                        displayMode = scoreQueryDisplayMode,
                        sortMode = scoreQuerySortMode,
                        ascending = scoreQueryAscending,
                        filterActive = !scoreQueryFilterSettings.isEmpty,
                        onDisplayModeChange = { scoreQueryDisplayMode = it },
                        onSortModeChange = { scoreQuerySortMode = it },
                        onAscendingChange = { scoreQueryAscending = it },
                        onFilter = {
                            scoreQueryFilterDraft = scoreQueryPreferences.filters
                            scoreQueryFilterOpen = true
                        },
                    )
                }
                if (page == 11) {
                    ConstantTableToolbarActions(
                        filterActive = constantTableFilterSettings != CatalogFilters(),
                        onFilter = { constantTableFilterOpen = true },
                    )
                }
            },
            bottomContent = {
                toolbarBottom()
                if (page == 2 && bundle != null) {
                    CatalogSearchField(
                        search = search,
                        onSearchChange = { search = it },
                        visible = searchVisible || searchExpanded || restoreCatalogSearchFocus,
                        expanded = searchExpanded,
                        backEnabled = currentRoute == AppRoute.Home && selectedTab == 2,
                        onExpandedChange = { expanded ->
                            if (expanded) {
                                searchExpanded = true
                                searchVisible = true
                            } else cancelCatalogSearch()
                        },
                        interactionSource = searchInteractionSource,
                        focusRequestToken = catalogSearchFocusRequestToken,
                        onCancelSearch = ::cancelCatalogSearch,
                    )
                }
                if (page == 16) {
                    org.rhythmeta.chunithmd.ui.community.CommunityAliasPageSwitcher(
                        selectedPage = communityAliasSelectedPage,
                        visible = communityAliasSwitcherVisible,
                        onSelectedPageChange = { communityAliasSelectedPage = it },
                    )
                }
                if (page == 7) {
                    AutoHidePageSwitcher(
                        tabs = listOf(tr("新曲"), tr("旧曲")),
                        selectedPage = bestTableSelectedPage,
                        visible = bestTableSwitcherVisible,
                        onSelectedPageChange = { bestTableSelectedPage = it },
                    )
                }
                if (page == 9) {
                    org.rhythmeta.chunithmd.ui.recommendation.RecommendationPageSwitcher(
                        selectedPage = recommendationSelectedPage,
                        visible = recommendationSwitcherVisible,
                        onSelectedPageChange = { recommendationSelectedPage = it },
                    )
                }
                if (page == 10) {
                    CatalogSearchField(
                        search = scoreQuerySearch,
                        onSearchChange = { scoreQuerySearch = it },
                        visible = scoreQuerySearchVisible || scoreQuerySearchExpanded || restoreScoreQuerySearchFocus,
                        expanded = scoreQuerySearchExpanded,
                        backEnabled = currentRoute == AppRoute.ScoreQuery,
                        onExpandedChange = { expanded ->
                            if (expanded) {
                                scoreQuerySearchExpanded = true
                                scoreQuerySearchVisible = true
                            } else cancelScoreQuerySearch()
                        },
                        interactionSource = scoreQuerySearchInteractionSource,
                        focusRequestToken = scoreQuerySearchFocusRequestToken,
                        onCancelSearch = ::cancelScoreQuerySearch,
                    )
                }
            },
            content = content,
        )
    }

    @Composable
    fun RootPage(page: Int, modifier: Modifier = Modifier) {
        Box(modifier) {
            if (page == 1) {
                org.rhythmeta.chunithmd.scanner.ScannerScreen(
                    catalog = bundle, profile = activeProfile, profiles = profileRepository, scores = scoreRepository,
                    enabled = selectedTab == 1 && navBackStack.lastOrNull() == AppRoute.Home,
                    bottomPadding = navigationBarBottomSpace,
                    showBoxes = themeSettings.showScannerBoundingBoxes,
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(), localJacketPath = repository::localJacketPath,
                    modifier = Modifier.fillMaxSize(),
                )
                return@Box
            }
            val topBarScrollBehavior = when (page) {
                0 -> homeTopBarScrollBehavior
                2 -> catalogTopBarScrollBehavior
                8 -> randomSongTopBarScrollBehavior
                9 -> recommendationTopBarScrollBehavior
                10 -> scoreQueryTopBarScrollBehavior
                11 -> constantTableTopBarScrollBehavior
                else -> settingsTopBarScrollBehavior
            }
            // Home's Best card shows the counts the rating actually used, not the capacity setting.
            val homeBestSummary by produceState<org.rhythmeta.chunithmd.shared.PlayerRatingSummary?>(
                null,
                page,
                bundle,
                profileScores,
                activeProfile?.server,
                profileVersion,
                bestTablePreferences.bestCount,
                bestTablePreferences.newCount,
            ) {
                val catalog = bundle
                value = if (page != 0 || catalog == null) {
                    null
                } else {
                    withContext(Dispatchers.Default) {
                        val entries = buildBestTableEntries(
                            catalog,
                            profileScores,
                            activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                            profileVersion,
                        )
                        calculatePlayerRating(
                            entries.map { RatingChartEntry(it.chartId, it.songId, it.rating, it.isNew) },
                            bestSlotCount = bestTablePreferences.bestCount,
                            newSlotCount = bestTablePreferences.newCount,
                        )
                    }
                }
            }
            AppFrame(page, topBarScrollBehavior) { padding, topBarScrollConnection ->
            when (page) {
                0 -> HomeProfileSwitcherHost(
                    profile = activeProfile,
                    rating = profileRating,
                    repository = profileRepository,
                    onEdit = { activeProfile?.let { quickEditProfile = it } },
                ) { card, switcherVisible ->
                    LazyColumn(
                        state = rememberTopBarLazyListState(),
                        userScrollEnabled = !switcherVisible,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(topBarScrollConnection)
                            .then(if (switcherVisible) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier),
                        contentPadding = PaddingValues(
                            top = padding.calculateTopPadding(),
                            bottom = navigationBarBottomSpace,
                        ),
                    ) {
                        item {
                            Box(Modifier.padding(16.dp)) { card() }
                        }
                        item {
                            BestTableHomeCard(
                                bestCount = homeBestSummary?.best30?.size ?: bestTablePreferences.bestCount,
                                newCount = homeBestSummary?.new20?.size ?: bestTablePreferences.newCount,
                                onClick = { pushRoute(AppRoute.BestTable) },
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            ) {
                                RandomSongHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.RandomSong) },
                                )
                                RecommendationHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.Recommendations) },
                                )
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            ) {
                                ScoreQueryHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.ScoreQuery) },
                                )
                                ConstantTableHomeCard(
                                    modifier = Modifier.weight(1f).height(140.dp),
                                    onClick = { pushRoute(AppRoute.ConstantTable) },
                                )
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            ) {
                                OverPowerHomeCard(
                                    report = overPowerReport, modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.OverPower) },
                                )
                                PlateProgressHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.PlateProgress) },
                                )
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            ) {
                                CommunityAliasHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.CommunityAliases) },
                                )
                                CollectionsHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.Collections) },
                                )
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                            ) {
                                DanHomeCard(
                                    modifier = Modifier.weight(1f),
                                    onClick = { pushRoute(AppRoute.Dan) },
                                )
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                2 -> CompositionLocalProvider(LocalCatalogCoverTransition provides catalogCoverTransition) {
                CatalogScreen(
                    modifier = Modifier.fillMaxSize(),
                    contentTopPadding = padding.calculateTopPadding(),
                    bundle = bundle,
                    sync = sync,
                    error = error,
                    songs = songs,
                    scoresBySheetKey = scoresBySheetKey,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    listState = if (searchExpanded) catalogSearchListState else catalogListState,
                    gridState = if (searchExpanded) catalogSearchGridState else catalogGridState,
                    gridMode = catalogGridMode,
                    searchExpanded = searchExpanded,
                    searchText = search,
                    searchPending = appliedSearch != search,
                    searchScrollConnection = searchScrollConnection,
                    topBarScrollConnection = topBarScrollConnection,
                    onRetry = ::refresh,
                    onSongClick = { song -> pushRoute(AppRoute.SongDetail(song.songId)) },
                    onListTransitionClick = { song, source ->
                        source.coverBounds?.let { openSongWithCover(song.songId, it, source.painter, listSource = source) }
                    },
                    onGridCoverClick = { song, bounds, painter -> openSongWithCover(song.songId, bounds, painter) },
                )
                }
                else -> SettingsHome(
                    Modifier.fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface)
                        .nestedScroll(topBarScrollConnection),
                    { pushRoute(AppRoute.Theme) },
                    { pushRoute(AppRoute.Resources) },
                    { pushRoute(AppRoute.Profiles) },
                    { pushRoute(AppRoute.Account) },
                    accountClient = accountClient,
                    onSendLogs = onSendLogs,
                    onArchive = { pushRoute(AppRoute.Archive) },
                    onDivingFish = { pushRoute(AppRoute.DivingFish) },
                    onLxns = { pushRoute(AppRoute.Lxns) },
                    onOtogame = if (org.rhythmeta.chunithmd.shared.importing.OtogameImportPolicy.isEligible(activeProfile?.server)) {
                        { pushRoute(AppRoute.Otogame) }
                    } else null,
                    onWahlap = if (org.rhythmeta.chunithmd.shared.importing.WahlapImportPolicy.isEligible(activeProfile?.server)) {
                        { pushRoute(AppRoute.Wahlap) }
                    } else null,
                    onCheckUpdates = if (BuildConfig.UPDATE_URL.isBlank()) null else { { appUpdateViewModel.check() } },
                    showScannerBoundingBoxes = themeSettings.showScannerBoundingBoxes,
                    onShowScannerBoundingBoxesChange = { scope.launch { themeRepository.setShowScannerBoundingBoxes(it) } },
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
    }
    }

    if (!predictiveBackEnabled) {
        BackHandler(enabled = navBackStack.size > 1) {
            if (scoreQuerySearchBackEnabled) cancelScoreQuerySearch() else navBackStack.removeLastOrNull()
        }
    }

    @Composable
    fun SongDetailPage(songId: String, coverTransition: CatalogCoverTransition? = null) {
        var chartType by rememberSaveable(songId) { mutableStateOf<String?>(null) }
        var showTopTitle by rememberSaveable(songId) { mutableStateOf(false) }
        var songDetailBackground by remember(songId) { mutableStateOf<Color?>(null) }
        var jacketColor by remember(songId) { mutableStateOf<Color?>(null) }
        SongJacketTheme(seedColor = jacketColor) {
        val detailBackground = songDetailBackground ?: MiuixTheme.colorScheme.background
        CatalogContainerTransform(coverTransition, detailBackground) {
            val song = bundle?.catalog?.songs?.firstOrNull { it.songId == songId }
            val opBySheet = remember(overPowerReport, songId) {
                overPowerReport?.all?.songs?.firstOrNull { it.songId == songId }
                    ?.charts.orEmpty().associate { it.sheetKey to it.points }
            }
            AppPageScaffold(
                title = song?.let(CatalogSongFormatter::displayTitle) ?: tr("歌曲详情"),
                smallTitleVisible = song == null || showTopTitle,
                pageBackground = detailBackground,
                blurEnabled = enableBlur,
                progressiveBlurEnabled = LocalEnableTopBarProgressiveBlur.current,
                largeTitle = false,
                topBarScrollBehavior = MiuixScrollBehavior(),
                modifier = Modifier.blockPoppedEntryTouches(),
                navigationIcon = {
                    MiuixIconButton(onClick = { navBackStack.removeLastOrNull() }) {
                        MiuixIcon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr("返回"))
                    }
                },
                actions = {
                    if (song != null) {
                        MiuixIconButton(onClick = {
                            chartType?.let { pushRoute(AppRoute.ChartPreview(song.songId, it)) }
                        }) {
                            MiuixIcon(Icons.Rounded.Preview, contentDescription = tr("谱面预览"))
                        }
                        val isFavorite = song.songId in favoriteSongIds
                        MiuixIconButton(onClick = {
                            scope.launch { favoriteSongRepository.setFavorite(song.songId, !isFavorite) }
                        }) {
                            MiuixIcon(
                                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isFavorite) tr("取消喜爱") else tr("添加到喜爱"),
                                tint = if (isFavorite) Color(0xFFE85D5D) else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                },
            ) { padding, topBarScrollConnection ->
                SongDetailScreen(
                    song = song,
                    selectedType = chartType,
                    onTypeSelected = { chartType = it },
                    opBySheet = opBySheet,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    loading = bundle == null,
                    aliases = bundle?.aliases?.get(songId).orEmpty(),
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    communityStore = communityStore,
                    onOpenCommunity = { pushRoute(AppRoute.CommunityAliases) },
                    onLogin = { pushRoute(AppRoute.Account) },
                    onBackgroundChanged = { songDetailBackground = it },
                    onJacketColorChanged = { jacketColor = it },
                    onHeaderTitleHiddenChange = { showTopTitle = it },
                    scoreRepository = scoreRepository,
                    collectionRepository = collectionRepository,
                )
            }
        }
        }
    }

    val songNavigationHost = SongNavigationHost(catalogCoverTransition,
        openCover = { source -> source.bounds?.let { openSongWithCover(source.songId, it, source.painter, genericSource = source) } },
        openList = { songId, source -> source.coverBounds?.let { openSongWithCover(songId, it, source.painter, listSource = source) } })
    CompositionLocalProvider(LocalSongNavigationHost provides songNavigationHost) {
    NavigationEventGate(predictiveBackEnabled) {
    NavDisplay(
        backStack = navBackStack,
        modifier = Modifier.fillMaxSize().onGloballyPositioned { navigationOrigin = it.positionInRoot() },
        transition = NavTransitions.MiuixDefault,
        effects = NavDisplayEffects(cornerClipRadius = navigationCornerRadius),
        onBack = {
            if (catalogSearchBackEnabled) {
                cancelCatalogSearch()
                return@NavDisplay
            }
            if (scoreQuerySearchBackEnabled) {
                cancelScoreQuerySearch()
                return@NavDisplay
            }
            if (navBackStack.lastOrNull() == AppRoute.Archive || navBackStack.lastOrNull() == AppRoute.Wahlap || navBackStack.lastOrNull() == AppRoute.Otogame || navBackStack.lastOrNull() == AppRoute.OtogameLogin || navBackStack.lastOrNull() == AppRoute.Lxns || navBackStack.lastOrNull() == AppRoute.DivingFish || navBackStack.lastOrNull() == AppRoute.CommunityAliases || navBackStack.lastOrNull() == AppRoute.Account || navBackStack.lastOrNull() == AppRoute.Theme || navBackStack.lastOrNull() == AppRoute.Resources || navBackStack.lastOrNull() == AppRoute.Profiles || navBackStack.lastOrNull() == AppRoute.BestTable || navBackStack.lastOrNull() == AppRoute.RandomSong || navBackStack.lastOrNull() == AppRoute.Recommendations || navBackStack.lastOrNull() == AppRoute.ScoreQuery || navBackStack.lastOrNull() == AppRoute.ConstantTable || navBackStack.lastOrNull() == AppRoute.PlateProgress) {
                navBackStack.removeLastOrNull()
            } else if (currentRoute == AppRoute.Dan || currentRoute is AppRoute.DanDetail || currentRoute is AppRoute.ChartPreview || currentRoute == AppRoute.OverPower || currentRoute is AppRoute.OverPowerLevel || navBackStack.lastOrNull() is AppRoute.SongDetail || navBackStack.lastOrNull() is AppRoute.CatalogSongDetail || navBackStack.lastOrNull() == AppRoute.Collections || navBackStack.lastOrNull() is AppRoute.CollectionDetail) {
                navBackStack.removeLastOrNull()
            } else if (navBackStack.size > 1) {
                navBackStack.removeLastOrNull()
                selectedTab = 0
            }
        },
    ) {
        entry<AppRoute.Theme>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(4, themeTopBarScrollBehavior) { padding, topBarScrollConnection ->
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                    ThemeSettingsScreen(
                        settings = themeSettings,
                        contentTopPadding = padding.calculateTopPadding(),
                        onColorModeChange = { scope.launch { themeRepository.setColorMode(it) } },
                        onKeyColorChange = { scope.launch { themeRepository.setKeyColor(it) } },
                        onPaletteStyleChange = { scope.launch { themeRepository.setPaletteStyle(it) } },
                        onColorSpecChange = { scope.launch { themeRepository.setColorSpec(it) } },
                        onEnableBlurChange = { scope.launch { themeRepository.setBlur(it) } },
                        onEnableTopBarProgressiveBlurChange = {
                            scope.launch { themeRepository.setTopBarProgressiveBlur(it) }
                        },
                        onEnableFloatingBottomBarChange = { scope.launch { themeRepository.setFloatingBar(it) } },
                        onEnableFloatingBottomBarBlurChange = { scope.launch { themeRepository.setFloatingBarBlur(it) } },
                        onEnablePredictiveBackChange = { scope.launch { themeRepository.setPredictiveBack(it) } },
                        onPageScaleChange = { scope.launch { themeRepository.setPageScale(it) } },
                        onFontsChange = { western, cjk -> scope.launch { themeRepository.setFonts(western, cjk) } },
                        modifier = Modifier.nestedScroll(topBarScrollConnection),
                    )
                }
            }
        }
        entry<AppRoute.Resources>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(5, resourcesTopBarScrollBehavior) { padding, topBarScrollConnection ->
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                    StaticResourcesScreen(
                        modifier = Modifier.nestedScroll(topBarScrollConnection),
                        contentTopPadding = padding.calculateTopPadding(),
                        topAppBarScrollBehavior = resourcesTopBarScrollBehavior,
                        manifest = manifest,
                        sync = sync,
                        error = error,
                        imageSync = catalogState.imageSync,
                        onCheck = {
                            if (sync.stage !in setOf(
                                    CatalogSyncStage.Checking,
                                    CatalogSyncStage.Downloading,
                                    CatalogSyncStage.Validating,
                                    CatalogSyncStage.Applying,
                                )) {
                                scope.launch {
                                    error = null
                                    sync = CatalogSyncState(CatalogSyncStage.Checking)
                                    runCatching {
                                        withContext(Dispatchers.IO) { repository.checkForUpdate() }
                                    }
                                        .onSuccess { check ->
                                            catalogState.adoptManifestSizes(check.manifest)
                                            sync = CatalogSyncState(
                                                CatalogSyncStage.Idle,
                                                if (check.updateAvailable) tr("发现可用更新") else tr("已是最新静态数据"),
                                                updateAvailable = check.updateAvailable,
                                            )
                                        }
                                        .onFailure {
                                            error = it.message
                                            sync = CatalogSyncState(CatalogSyncStage.Failed, error)
                                        }
                                }
                            }
                        },
                        onDownload = ::refresh,
                    )
                }
            }
        }
        entry<AppRoute.CommunityAliases>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(16, communityTopBarScrollBehavior) { padding, connection ->
                CommunityAliasScreen(
                    store = communityStore,
                    songs = bundle?.catalog?.songs.orEmpty(),
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = connection,
                    selectedPage = communityAliasSelectedPage,
                    switcherScrollConnection = communityAliasSwitcherScrollConnection,
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                    onLogin = { pushRoute(AppRoute.Account) },
                )
            }
        }
        entry<AppRoute.Archive>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(22, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.ui.settings.ArchiveImportScreen(
                    activeProfile, profileRating, scoreRepository, bundle, Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.DivingFish>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(17, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.ui.settings.DivingFishImportScreen(
                    activeProfile, profileRating, scoreRepository, bundle, Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.Lxns>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(18, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.ui.settings.LxnsImportScreen(
                    activeProfile, profileRating, scoreRepository, bundle, Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.Account>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(15, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.account.RhythmetaScreen(
                    accountClient, backupCoordinator, Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.Otogame>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(19, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.ui.settings.OtogameImportScreen(
                    otogameController, activeProfile, profileRating, bundle?.catalog?.songs?.isNotEmpty() == true,
                    onLogin = { otogameController.disconnect(); pushRoute(AppRoute.OtogameLogin) },
                    modifier = Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.OtogameLogin>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(20, resourcesTopBarScrollBehavior) { padding, _ ->
                org.rhythmeta.chunithmd.ui.settings.OtogameLoginScreen(
                    otogameController, onDone = { navBackStack.removeLastOrNull() }, modifier = Modifier.padding(padding),
                )
            }
        }
        entry<AppRoute.Wahlap>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(21, resourcesTopBarScrollBehavior) { padding, connection ->
                org.rhythmeta.chunithmd.ui.settings.WahlapImportScreen(
                    wahlapController, activeProfile, profileRating, bundle?.catalog?.songs?.isNotEmpty() == true,
                    modifier = Modifier.nestedScroll(connection),
                    contentTopPadding = padding.calculateTopPadding(),
                )
            }
        }
        entry<AppRoute.Profiles>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(6, resourcesTopBarScrollBehavior) { padding, topBarScrollConnection ->
                ProfileScreen(
                    modifier = Modifier.nestedScroll(topBarScrollConnection),
                    contentTopPadding = padding.calculateTopPadding(),
                    repository = profileRepository,
                    avatarStore = profileAvatarStore,
                    currentVersionByServer = profileVersions,
                    gameVersions = gameVersions,
                    createRequested = profileCreateRequested,
                    onCreateRequestHandled = { profileCreateRequested = false },
                )
            }
        }
        entry<AppRoute.BestTable>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(7, bestTopBarScrollBehavior) { padding, topBarScrollConnection ->
                BestTableScreen(
                    profileVersion = profileVersion,
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    records = profileScores,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    selectedPage = bestTableSelectedPage,
                    switcherScrollConnection = bestTableSwitcherScrollConnection,
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                    preferencesRepository = bestTablePreferencesRepository,
                    profileName = activeProfile?.name,
                    profileAvatarPath = activeProfile?.avatarPath,
                    exportAction = bestTableExportAction,
                    onExportRequestHandled = { bestTableExportAction = null },
                    settingsRequested = bestTableSettingsRequested,
                    onSettingsRequestHandled = { bestTableSettingsRequested = false },
                )
            }
        }
        entry<AppRoute.RandomSong>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(8, randomSongTopBarScrollBehavior) { padding, topBarScrollConnection ->
                RandomSongScreen(
                    bundle = bundle,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    scores = profileScores,
                    favoriteSongIds = favoriteSongIds,
                    playableRegion = playableRegion,
                    sessionState = randomSongSessionState,
                    filterRequested = randomSongFilterRequested,
                    onFilterRequestHandled = { randomSongFilterRequested = false },
                    onFilterActiveChanged = { randomSongFilterActive = it },
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                )
            }
        }
        entry<AppRoute.Recommendations>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(9, recommendationTopBarScrollBehavior) { padding, topBarScrollConnection ->
                RecommendationScreen(
                    bundle = bundle,
                    records = profileScores,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    preferences = bestTablePreferences,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    switcherScrollConnection = recommendationSwitcherScrollConnection,
                    selectedPage = recommendationSelectedPage,
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                )
            }
        }
        entry<AppRoute.ScoreQuery>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled && !scoreQuerySearchExpanded) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(10, scoreQueryTopBarScrollBehavior) { padding, topBarScrollConnection ->
                ScoreQueryScreen(
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    records = profileScores,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    searchScrollConnection = scoreQuerySearchScrollConnection,
                    topBarScrollConnection = topBarScrollConnection,
                    searchText = scoreQuerySearch,
                    searchExpanded = scoreQuerySearchExpanded,
                    filterSettings = scoreQueryFilterSettings,
                    displayMode = scoreQueryDisplayMode,
                    sortMode = scoreQuerySortMode,
                    ascending = scoreQueryAscending,
                    filterOpen = scoreQueryFilterOpen,
                    onFilterSettingsChange = { scoreQueryFilterDraft = it },
                    summaryDimension = scoreQueryPreferences.dimension,
                    onSummaryDimensionChange = { dimension -> scope.launch { scoreQueryRepository.setDimension(dimension) } },
                    onFilterDismiss = {
                        val filters = scoreQueryFilterDraft
                        scope.launch {
                            try {
                                if (filters != scoreQueryPreferences.filters) scoreQueryRepository.setFilters(filters)
                            } finally {
                                scoreQueryFilterOpen = false
                            }
                        }
                    },
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                )
            }
        }
        entry<AppRoute.ConstantTable>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(11, constantTableTopBarScrollBehavior) { padding, topBarScrollConnection ->
                ConstantTableScreen(
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    records = profileScores,
                    favoriteSongIds = favoriteSongIds,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    filterSettings = constantTableFilterSettings,
                    filterOpen = constantTableFilterOpen,
                    exportRequested = constantTableExportRequested,
                    onFilterSettingsChange = { settings ->
                        constantTableFilterSettings = settings
                        scope.launch { constantTablePreferencesRepository.setFilters(settings) }
                    },
                    onFilterDismiss = { constantTableFilterOpen = false },
                    onExportRequestHandled = { constantTableExportRequested = false },
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                )
            }
        }
        entry<AppRoute.OverPower>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            var scopeIndex by rememberSaveable { mutableIntStateOf(0) }
            var breakdown by rememberSaveable { mutableIntStateOf(0) }
            var tabsVisible by rememberSaveable { mutableStateOf(true) }
            val tabScroll = rememberPageSwitcherScroll(tabsVisible) { tabsVisible = it }
            val songOrder = rememberOverPowerOrder(OverPowerSort.Remaining)
            val levelOrder = rememberOverPowerOrder(OverPowerSort.Level)
            val order = if (breakdown == 0) songOrder else levelOrder
            AppFrame(
                21, MiuixScrollBehavior(), titleOverride = "OVER POWER",
                toolbarActions = { OverPowerSortMenu(order, levels = breakdown == 1) },
                toolbarBottom = {
                    AutoHidePageSwitcher(listOf(tr("全曲"), tr("HOT·新曲")), scopeIndex, tabsVisible) { scopeIndex = it }
                },
            ) { padding, connection ->
                OverPowerScreen(
                    scopeIndex = scopeIndex, breakdown = breakdown, onBreakdownChange = { breakdown = it },
                    order = order.value,
                    report = overPowerReport, hasCatalog = catalogBundle != null,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(), localJacketPath = repository::localJacketPath,
                    modifier = Modifier.nestedScroll(tabScroll).nestedScroll(connection),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = 36.dp),
                    onOpenLevel = { level, hot -> pushRoute(AppRoute.OverPowerLevel(level, hot)) },
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                )
            }
        }
        entry<AppRoute.OverPowerLevel>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route ->
            val order = rememberOverPowerOrder(OverPowerSort.Name)
            AppFrame(22, MiuixScrollBehavior(), titleOverride = "Lv. " + route.level,
                toolbarActions = { OverPowerSortMenu(order) },
            ) { padding, connection ->
                OverPowerLevelScreen(
                    order = order.value,
                    report = overPowerReport, hasCatalog = catalogBundle != null, level = route.level, hot = route.hot,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(), localJacketPath = repository::localJacketPath,
                    modifier = Modifier.nestedScroll(connection),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 12.dp, bottom = 36.dp),
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                )
            }
        }
        entry<AppRoute.Dan>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(23, MiuixScrollBehavior(), titleOverride = tr("段位认定")) { padding, connection ->
                DanScreen(
                    padding, connection, bundle = catalogBundle,
                    onOpenResources = { pushRoute(AppRoute.Resources) },
                    onOpenClass = { version, name -> pushRoute(AppRoute.DanDetail(version, name)) },
                )
            }
        }
        entry<AppRoute.DanDetail>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route ->
            AppFrame(24, MiuixScrollBehavior(), titleOverride = route.className) { padding, connection ->
                DanScreen(
                    padding, connection, route.version, route.className,
                    onOpenResources = { pushRoute(AppRoute.Resources) },
                    bundle = catalogBundle,
                    scores = scoresBySheetKey,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                )
            }
        }
        entry<AppRoute.PlateProgress>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(12, plateProgressTopBarScrollBehavior) { padding, topBarScrollConnection ->
                PlateProgressScreen(
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    records = profileScores,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = topBarScrollConnection,
                    onOpenSong = { songId -> pushRoute(AppRoute.SongDetail(songId)) },
                )
            }
        }
        entry<AppRoute.Collections>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) {
            AppFrame(13, collectionsTopBarScrollBehavior) { padding, connection ->
                SongCollectionsScreen(
                    repository = collectionRepository,
                    uiState = collectionsUiState,
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    scoresBySheetKey = scoresBySheetKey,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = connection,
                    onOpenCollection = { pushRoute(AppRoute.CollectionDetail(it)) },
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                )
            }
        }
        entry<AppRoute.CollectionDetail>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route ->
            AppFrame(14, collectionDetailTopBarScrollBehavior, titleOverride = collections.firstOrNull { it.id == route.collectionId }?.name) { padding, connection ->
                SongCollectionsScreen(
                    repository = collectionRepository,
                    uiState = collectionsUiState,
                    collectionId = route.collectionId,
                    bundle = bundle,
                    activeServer = activeProfile?.server ?: org.rhythmeta.chunithmd.shared.ProfileServer.Jp,
                    scoresBySheetKey = scoresBySheetKey,
                    jacketBaseUrl = manifest?.assets?.jacketBaseUrl.orEmpty(),
                    localJacketPath = repository::localJacketPath,
                    contentTopPadding = padding.calculateTopPadding(),
                    topBarScrollConnection = connection,
                    onOpenCollection = { pushRoute(AppRoute.CollectionDetail(it)) },
                    onOpenSong = { pushRoute(AppRoute.SongDetail(it)) },
                )
            }
        }
        entry<AppRoute.ChartPreview>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route ->
            AppPageScaffold(
                title = tr("谱面预览"),
                pageBackground = MiuixTheme.colorScheme.background,
                blurEnabled = enableBlur,
                progressiveBlurEnabled = LocalEnableTopBarProgressiveBlur.current,
                modifier = Modifier.blockPoppedEntryTouches(),
                navigationIcon = {
                    MiuixIconButton(onClick = { navBackStack.removeLastOrNull() }) {
                        MiuixIcon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr("返回"))
                    }
                },
            ) { padding, connection ->
                org.rhythmeta.chunithmd.ui.chart.ChartPreviewScreen(
                    song = bundle?.catalog?.songs?.firstOrNull { it.songId == route.songId },
                    type = route.chartType,
                    playerName = activeProfile?.name.orEmpty(),
                    playerRating = profileRating,
                    localJacketPath = repository::localJacketPath,
                    modifier = Modifier.nestedScroll(connection),
                    contentPadding = padding,
                )
            }
        }
        entry<AppRoute.SongDetail>(
            transition = SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route -> SongDetailPage(route.songId) }
        entry<AppRoute.CatalogSongDetail>(
            transition = catalogCoverTransition?.transition ?: SettingsDetailTransition,
            swipeDismiss = if (predictiveBackEnabled) NavSwipeDirection.LeftToRight else NavSwipeDirection.None,
        ) { route ->
            val transition = songCoverTransitions[route.transitionId]
            DisposableEffect(route) {
                onDispose {
                    if (route !in navBackStack) {
                        songCoverTransitions.remove(route.transitionId)
                        if (catalogCoverTransition === transition) {
                            catalogCoverTransition = navBackStack.asReversed().filterIsInstance<AppRoute.CatalogSongDetail>()
                                .firstNotNullOfOrNull { songCoverTransitions[it.transitionId] }
                        }
                    }
                }
            }
            SongDetailPage(route.songId, transition)
        }
        entry<AppRoute.Home> {
            Box(
                Modifier.fillMaxSize()
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                // Keep Home in place if a tap opens a detail before the root return settles.
                if (selectedTab != 0 && (navBackStack.lastOrNull() == AppRoute.Home || rootBackSettling)) {
                    RootPage(
                        0,
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = -size.width * (1f - rootBackProgress.value)
                            }
                            .blockTouchesWhile { !rootBackSettling },
                    )
                }
                AnimatedContent(
                    targetState = selectedTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .kyantLayerBackdrop(navigationBackdrop)
                        .graphicsLayer {
                            translationX = size.width * rootBackProgress.value
                        },
                    transitionSpec = {
                        if (!animateRootTransition) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                        val animationSpec = tween<IntOffset>(
                            durationMillis = 360,
                            easing = FastOutSlowInEasing,
                        )
                        if (targetState > initialState) {
                            slideInHorizontally(animationSpec) { it } togetherWith
                                slideOutHorizontally(animationSpec) { -it }
                        } else {
                            slideInHorizontally(animationSpec) { -it } togetherWith
                                slideOutHorizontally(animationSpec) { it }
                        }
                        }
                    },
                    label = "root-page-transition",
                ) { page ->
                    RootPage(
                        page,
                        Modifier.fillMaxSize().blockTouchesWhile {
                            page != 0 && (selectedTab == 0 || rootBackSettling || rootBackProgress.value != 0f)
                        },
                    )
                }

                AppNavigationBar(
                    selectedTab = selectedTab,
                    backdrop = navigationBackdrop,
                    onSelected = { index -> if (index != selectedTab) navigateToTab(index) },
                    blurEnabled = LocalEnableFloatingBottomBarBlur.current,
                    floating = LocalEnableFloatingBottomBar.current,
                    blockTouches = { rootBackSettling || rootBackProgress.value != 0f },
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .onSizeChanged { navigationBarHeightPx = it.height },
                )
            }
        }
    }
    }

    }
    if (bundle != null) {
        CatalogFilterDialog(
            show = filterOpen,
            bundle = bundle,
            settings = filters,
            onSettingsChange = {
                filters = it
                scope.launch { catalogPreferencesRepository.setFilters(it) }
            },
            onDismiss = { filterOpen = false },
        )
    }

    ProfileEditorSheet(
        visible = quickEditProfile != null,
        gameVersions = gameVersions,
        profile = quickEditProfile,
        repository = profileRepository,
        avatarStore = profileAvatarStore,
        onDismiss = { quickEditProfile = null },
    )

    if (BuildConfig.UPDATE_URL.isNotBlank()) org.rhythmeta.chunithmd.ui.update.AppUpdateHost(
        viewModel = appUpdateViewModel,
        blocked = navBackStack.size > 1 || selectedTab !in listOf(0, 3) || filterOpen || sortOpen ||
            profileCreateRequested || bestTableExportAction != null || bestTableSettingsRequested || randomSongFilterRequested ||
            scoreQueryFilterOpen || constantTableFilterOpen || quickEditProfile != null,
    )

}

@Composable
private fun Modifier.blockTouchesWhile(shouldBlock: () -> Boolean): Modifier {
    val shouldBlockTouch by rememberUpdatedState(shouldBlock)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            var blockUntilRelease = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (blockUntilRelease || shouldBlockTouch()) {
                    event.changes.forEach { it.consume() }
                    blockUntilRelease = event.changes.any { it.pressed }
                }
            }
        }
    }
}

@Composable
private fun AppNavigationBar(
    selectedTab: Int,
    backdrop: com.kyant.backdrop.Backdrop,
    onSelected: (Int) -> Unit,
    blurEnabled: Boolean,
    floating: Boolean,
    blockTouches: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val inputModifier = Modifier.blockTouchesWhile(blockTouches)
    val tabs = listOf(
        LiquidGlassTab(Icons.Rounded.Home, tr("主页")),
        LiquidGlassTab(Icons.Rounded.DocumentScanner, tr("扫描")),
        LiquidGlassTab(Icons.Rounded.Search, tr("歌曲")),
        LiquidGlassTab(Icons.Rounded.Settings, tr("设置")),
    )
    if (floating) {
        // The full-width parent is only a transparent positioning surface. The
        // bar itself keeps its intrinsic capsule width and is centered like KernelSU.
        Box(modifier.fillMaxWidth()) {
            LiquidGlassTabBar(
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp)
                    .then(inputModifier),
                selectedIndex = selectedTab,
                onSelected = onSelected,
                backdrop = backdrop,
                tabs = tabs,
                isBlurEnabled = blurEnabled,
            )
        }
    } else {
        NavigationBar(modifier = modifier.then(inputModifier), color = MiuixTheme.colorScheme.surface) {
            tabs.forEachIndexed { index, tab ->
                NavigationItem(tab.icon, tab.label, index == selectedTab) { onSelected(index) }
            }
        }
    }
}

@Composable
private fun RowScope.NavigationItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = label,
        modifier = Modifier.weight(1f),
    )
}
