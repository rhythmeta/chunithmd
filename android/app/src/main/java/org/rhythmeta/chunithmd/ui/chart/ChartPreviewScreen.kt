package org.rhythmeta.chunithmd.ui.chart

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.rhythmeta.chunithmd.shared.CatalogSong
import org.rhythmeta.chunithmd.shared.chart.ChartDensityData
import org.rhythmeta.chunithmd.shared.chart.PreviewChart
import org.rhythmeta.chunithmd.shared.chart.PreviewSettings
import org.rhythmeta.chunithmd.shared.localization.tr
import org.rhythmeta.chunithmd.ui.chart.audio.ChartAudioState
import org.rhythmeta.chunithmd.ui.chart.audio.TrackDownloadProgress
import org.rhythmeta.chunithmd.ui.components.TrackTopBarContentScroll
import org.rhythmeta.chunithmd.ui.components.squircleShape
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Full-page chart preview. The page keeps a plain progress ring while it checks the mapping and
 * downloads/parses the selected chart (or shows a maimaid-style failure notice). Only once the
 * chart is parsed does it reveal the difficulty tabs, stage, timelines and every control together;
 * music can still stream in behind the stage's loading overlay.
 */
@Composable
internal fun ChartPreviewScreen(
    song: CatalogSong?,
    type: String,
    playerName: String,
    playerRating: Double,
    localJacketPath: (String) -> String?,
    contentPadding: PaddingValues,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    TrackTopBarContentScroll(scroll)
    Box(modifier.fillMaxSize().navigationBarsPadding()) {
        if (song == null) {
            Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Box
        }
        val viewModel: ChartPreviewViewModel = viewModel(
            key = "chart-preview-${song.songId}-$type",
            factory = ChartPreviewViewModel.Factory(song, type, context.applicationContext),
        )
        val state by viewModel.state.collectAsStateWithLifecycle()
        val audioState by viewModel.audioState.collectAsStateWithLifecycle()
        when (val current = state) {
            ChartPreviewUiState.Checking -> Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            is ChartPreviewUiState.Failure -> ChartPreviewFailureNotice(
                failure = current,
                onRetry = viewModel::load,
                modifier = Modifier.padding(contentPadding),
            )
            is ChartPreviewUiState.Ready -> ChartPreviewContent(
                ready = current,
                audioState = audioState,
                viewModel = viewModel,
                playerName = playerName,
                playerRating = playerRating,
                localJacketPath = localJacketPath,
                contentPadding = contentPadding,
                scroll = scroll,
            )
        }
    }
}

@Composable
private fun ChartPreviewContent(
    ready: ChartPreviewUiState.Ready,
    audioState: ChartAudioState,
    viewModel: ChartPreviewViewModel,
    playerName: String,
    playerRating: Double,
    localJacketPath: (String) -> String?,
    contentPadding: PaddingValues,
    scroll: androidx.compose.foundation.ScrollState,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val engine = viewModel.pcmEngine
    val prefs = remember { appContext.getSharedPreferences("chart-preview", 0) }
    var settings by remember { mutableStateOf(PreviewSettings.decode(prefs.getString("settings", null))) }
    var sfxMuted by rememberSaveable { mutableStateOf(false) }
    var speedBoostActive by remember { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var art by remember(ready.song.songId) { mutableStateOf<ChartArt?>(null) }
    LaunchedEffect(ready.song.songId) {
        art = withContext(Dispatchers.IO) {
            ChartArt.load(localJacketPath(ready.song.imageName)) { appContext.assets.open(it) }
        }
    }

    val chart = ready.chart
    val durationMs = chart.durationMs.toDouble()
    val analysis = remember(chart, durationMs) { chart.analysis(durationMs.toFloat()) }
    val clock = remember(chart) { PreviewClock() }
    val effectiveRate = settings.rate * if (speedBoostActive) BOOST_SPEED else 1f
    val scale = settings.speedScale(effectiveRate)
    val waitingForAudio = previewAudioPending(hasAudio = true, audioState = audioState)
    val waitingForStage = art == null

    val currentRate by rememberUpdatedState(effectiveRate)
    val currentDuration by rememberUpdatedState(durationMs)

    var downloadProgress by remember { mutableStateOf<TrackDownloadProgress?>(null) }
    LaunchedEffect(engine) {
        while (isActive) {
            downloadProgress = engine.downloadProgress()
            delay(DOWNLOAD_PROGRESS_POLL_MS)
        }
    }

    LaunchedEffect(effectiveRate) { engine.setPlaybackSpeed(effectiveRate) }
    LaunchedEffect(engine, settings.music) { engine.setMusicVolume(settings.music) }
    LaunchedEffect(engine, settings.effects, sfxMuted) {
        engine.setSfxVolume(if (sfxMuted) 0f else settings.effects)
        engine.setSfxEnabled(!sfxMuted)
    }

    // Rewind whenever another difficulty/chart is shown; the start effect below decides playback.
    LaunchedEffect(chart) {
        clock.position = 0.0
        if (engine.isReady) engine.seekTo(0.0, playAfterSeek = false)
        clock.isPlaying = false
    }
    // Hold the preview while the selected music track downloads/decodes. A failed track opens
    // the gate so the chart still plays silently while the status line reports the failure.
    LaunchedEffect(chart, waitingForAudio) {
        clock.isPlaying = !waitingForAudio
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, clock) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) clock.isPlaying = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Leaving Ready (difficulty switch while the next chart loads, or back navigation) must
    // stop the audio thread that belonged to this chart immediately.
    DisposableEffect(engine) {
        onDispose {
            engine.pause()
            engine.stopSfx()
        }
    }

    LaunchedEffect(clock, engine) {
        snapshotFlow { clock.isPlaying }.collectLatest { playing ->
            if (!playing) {
                engine.pause()
                engine.stopSfx()
                return@collectLatest
            }
            engine.play()
            var lastFrameNanos = 0L
            while (clock.isPlaying) {
                withFrameNanos { now ->
                    if (clock.isScrubbing) {
                        lastFrameNanos = now
                        return@withFrameNanos
                    }
                    val deltaMs = if (lastFrameNanos == 0L) 0.0 else (now - lastFrameNanos) / 1_000_000.0
                    val speed = currentRate.toDouble()
                    val position = if (engine.isReady) {
                        engine.chartPositionMs()
                    } else {
                        (clock.position + deltaMs * speed).coerceAtMost(currentDuration)
                    }
                    clock.position = position.coerceIn(0.0, currentDuration)
                    if (clock.position >= currentDuration && currentDuration > 0.0) {
                        clock.isPlaying = false
                        engine.pause()
                        engine.stopSfx()
                    }
                    lastFrameNanos = now
                }
            }
        }
    }

    val onSeekPreview: (Double) -> Unit = { positionMs ->
        if (!clock.isScrubbing) {
            clock.wasPlayingBeforeScrub = clock.isPlaying
            clock.isScrubbing = true
            if (clock.wasPlayingBeforeScrub) engine.pause()
        }
        clock.position = positionMs.coerceIn(0.0, durationMs)
    }
    val onSeekFinished: () -> Unit = {
        clock.isScrubbing = false
        if (engine.isReady) {
            engine.seekTo(clock.position, playAfterSeek = clock.isPlaying && clock.wasPlayingBeforeScrub)
        }
        clock.wasPlayingBeforeScrub = false
    }
    fun jump(previous: Boolean) {
        val target = analysis.jump(clock.position.toFloat(), previous).toDouble()
        onSeekPreview(target)
        onSeekFinished()
    }
    val onTogglePlay: () -> Unit = toggle@{
        if (waitingForAudio) return@toggle
        if (clock.position >= durationMs && durationMs > 0.0) {
            clock.position = 0.0
            if (engine.isReady) engine.seekTo(0.0, playAfterSeek = false)
        }
        speedBoostActive = false
        clock.isPlaying = !clock.isPlaying
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(contentPadding)
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (ready.options.size > 1) {
            val selectedIndex = ready.options
                .indexOfFirst { it.chartPath == ready.selected.chartPath }
                .coerceAtLeast(0)
            TabRow(
                tabs = ready.options.map { if (it.level == 5) it.label else it.label.take(3).uppercase() },
                selectedTabIndex = selectedIndex,
                onTabSelected = { index -> ready.options.getOrNull(index)?.let(viewModel::selectOption) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
        // Keep the camera at an exact 16:9 ratio, even at fractional screen densities.
        PreviewStage(
            clock = clock,
            density = analysis.density,
            onSeekPreview = onSeekPreview,
            onSeekFinished = onSeekFinished,
            chart = chart,
            art = art,
            settings = settings,
            scale = scale,
            waitingForStage = waitingForStage,
            waitingForAudio = waitingForAudio,
            downloadProgress = downloadProgress,
            speedBoostActive = speedBoostActive,
            onSpeedBoost = { speedBoostActive = it },
            onTogglePlay = onTogglePlay,
            playerName = playerName,
            playerRating = playerRating,
            fullscreen = false,
            onToggleFullscreen = { fullscreen = !fullscreen },
            modifier = Modifier.layout { measurable, constraints ->
                val units = minOf(120, constraints.maxWidth / 16)
                val frame = measurable.measure(Constraints.fixed(16 * units, 9 * units))
                layout(frame.width, frame.height) { frame.place(0, 0) }
            },
        )
        Spacer(Modifier.height(12.dp))
        PreviewTransport(
            playing = clock.isPlaying,
            enabled = !waitingForAudio,
            sfxMuted = sfxMuted,
            onTogglePlay = onTogglePlay,
            onToggleSfx = { sfxMuted = !sfxMuted },
            onPreviousMeasure = { jump(true) },
            onNextMeasure = { jump(false) },
        )
        Spacer(Modifier.height(4.dp))
        ChartDensityTimeline(
            data = analysis.density,
            positionMs = { clock.position },
            onScrubStart = onSeekPreview,
            onScrub = onSeekPreview,
            onScrubEnd = onSeekFinished,
            enabled = !waitingForAudio,
        )
        Spacer(Modifier.height(4.dp))
        ChartRhythmTimeline(
            data = analysis,
            speedScale = (scale * settings.rhythmSpeed).toDouble(),
            positionMs = { clock.position },
            isPlaying = clock.isPlaying,
        )
        ChartDensityLegend(Modifier.padding(vertical = 6.dp))
        if (audioState is ChartAudioState.Failed) {
            Text(tr("音乐不可用，已切换到静音预览"), style = MiuixTheme.textStyles.body2)
        }
        Spacer(Modifier.height(20.dp))
        PreviewSettingsPanels(settings) {
            settings = it
            prefs.edit().putString("settings", it.encode()).apply()
        }
    }

    if (fullscreen) {
        FullscreenPreviewDialog(
            clock = clock,
            density = analysis.density,
            onSeekPreview = onSeekPreview,
            onSeekFinished = onSeekFinished,
            chart = chart,
            art = art,
            settings = settings,
            scale = scale,
            waitingForStage = waitingForStage,
            waitingForAudio = waitingForAudio,
            downloadProgress = downloadProgress,
            speedBoostActive = speedBoostActive,
            onSpeedBoost = { speedBoostActive = it },
            onTogglePlay = onTogglePlay,
            playerName = playerName,
            playerRating = playerRating,
            onDismiss = { fullscreen = false },
        )
    }
}

@Composable
internal fun PreviewStage(
    clock: PreviewClock,
    density: ChartDensityData,
    onSeekPreview: (Double) -> Unit,
    onSeekFinished: () -> Unit,
    chart: PreviewChart,
    art: ChartArt?,
    settings: PreviewSettings,
    scale: Float,
    waitingForStage: Boolean,
    waitingForAudio: Boolean,
    downloadProgress: TrackDownloadProgress?,
    speedBoostActive: Boolean,
    onSpeedBoost: (Boolean) -> Unit,
    onTogglePlay: () -> Unit,
    playerName: String,
    playerRating: Double,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier,
) {
    val togglePlay by rememberUpdatedState(onTogglePlay)
    val speedBoost by rememberUpdatedState(onSpeedBoost)
    val seek by rememberUpdatedState(onSeekPreview)
    val finishSeek by rememberUpdatedState(onSeekFinished)
    val gesturesDisabled = fullscreen && settings.disableFullscreenGestures
    val showTimeline = fullscreen && !gesturesDisabled
    val canSeek = !waitingForAudio && !gesturesDisabled
    var reveal by remember(clock, showTimeline) { mutableIntStateOf(0) }
    fun showProgress() {
        if (showTimeline && !waitingForAudio) reveal++
    }
    val scrubbing = showTimeline && clock.isScrubbing
    LaunchedEffect(reveal, scrubbing) {
        if (reveal != 0 && !scrubbing) {
            delay(2500)
            reveal = 0
        }
    }
    Box(
        modifier = modifier
            .clip(squircleShape(if (fullscreen) 0.dp else 12.dp))
            .background(Color.Black),
    ) {
        if (art != null) {
            ChartSurface(
                chart, art, settings, scale, Modifier.fillMaxSize(),
                playerName = playerName, playerRating = playerRating,
            ) { clock.position.toFloat() }
        }
        // Keep the timeline and fullscreen button outside the stage's gesture
        // target. The timeline seeks absolutely, the stage seeks by displacement.
        Box(
            Modifier.matchParentSize()
                .pointerInput(clock, waitingForAudio, gesturesDisabled, fullscreen) {
                    if (gesturesDisabled) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            if (showTimeline && !waitingForAudio && !clock.isScrubbing) {
                                reveal = if (reveal == 0) 1 else 0
                            }
                        },
                        onDoubleTap = {
                            showProgress()
                            togglePlay()
                        },
                        onLongPress = { if (clock.isPlaying) speedBoost(true) },
                        onPress = {
                            try { tryAwaitRelease() } finally { speedBoost(false) }
                        },
                    )
                }
                .pointerInput(clock, canSeek, density, fullscreen) {
                    if (!canSeek) return@pointerInput
                    var origin = 0.0
                    var distance = 0f
                    var dragging = false
                    fun finish() {
                        if (!dragging) return
                        dragging = false
                        finishSeek()
                    }
                    try {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                origin = clock.position
                                distance = 0f
                                dragging = true
                                showProgress()
                            },
                            onDragCancel = { finish() },
                            onDragEnd = { finish() },
                        ) { _, dx ->
                            distance += dx
                            seek(stageSeekPosition(origin, distance, size.width, density.durationMs))
                        }
                    } finally {
                        finish()
                    }
                },
        ) {
            PreviewStageOverlay(
                waitingForStage = waitingForStage,
                waitingForAudio = waitingForAudio,
                isPlaying = clock.isPlaying || clock.isScrubbing,
                onTogglePlay = { showProgress(); togglePlay() },
            )
        }
        if (showTimeline) {
            AnimatedVisibility(
                visible = reveal != 0 || scrubbing,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ChartDensityTimeline(
                    data = density,
                    positionMs = { clock.position },
                    onScrubStart = { showProgress(); seek(it) },
                    onScrub = { seek(it) },
                    onScrubEnd = { finishSeek() },
                    enabled = canSeek,
                    onDarkBackground = true,
                    modifier = Modifier.testTag("fullscreen-density").background(Brush.verticalGradient(
                        0f to Color.Transparent, .38f to Color.Black.copy(alpha = .72f),
                        1f to Color.Black.copy(alpha = .9f),
                    )).padding(start = 16.dp, end = 60.dp, top = 32.dp, bottom = 6.dp),
                )
            }
        }
        downloadProgress?.takeIf { reveal == 0 && !scrubbing }?.let { progress ->
            MusicDownloadOverlay(
                progress = progress,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 34.dp),
            )
        }
        if (speedBoostActive) {
            SpeedBoostBadge(Modifier.align(Alignment.TopEnd))
        }
        StageFullscreenButton(
            exit = fullscreen,
            onClick = onToggleFullscreen,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
        )
    }
}

@Composable
private fun SpeedBoostBadge(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val fontSize = with(density) { (maxWidth * 0.03f).toSp() }
        val shadowOffset = with(density) { (maxWidth * 0.0033f).toPx() }
        Text(
            text = "${BOOST_SPEED}X",
            color = SpeedBoostColor,
            style = MiuixTheme.textStyles.footnote1.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                shadow = Shadow(
                    color = Color(0xBF000000),
                    offset = Offset(shadowOffset, shadowOffset),
                ),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(
                    // Just below the right-hand CHUNITHM HUD block, right-aligned to its edge.
                    top = maxHeight * (182f / 1080f) + 6.dp,
                    end = maxWidth * (69f / 1920f),
                ),
        )
    }
}

@Composable
private fun StageFullscreenButton(exit: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = tr(if (exit) "退出全屏" else "全屏播放")
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.38f))
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (exit) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Fullscreen preview in its own edge-to-edge dialog: hides the system bars, rotates to a sensor
 * landscape while the stage fills the window at 16:9, and restores both on exit/back.
 */
@Composable
private fun FullscreenPreviewDialog(
    clock: PreviewClock,
    density: ChartDensityData,
    onSeekPreview: (Double) -> Unit,
    onSeekFinished: () -> Unit,
    chart: PreviewChart,
    art: ChartArt?,
    settings: PreviewSettings,
    scale: Float,
    waitingForStage: Boolean,
    waitingForAudio: Boolean,
    downloadProgress: TrackDownloadProgress?,
    speedBoostActive: Boolean,
    onSpeedBoost: (Boolean) -> Unit,
    onTogglePlay: () -> Unit,
    playerName: String,
    playerRating: Double,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        val context = LocalContext.current
        val view = LocalView.current
        DisposableEffect(Unit) {
            val activity = context.findActivity()
            val previousOrientation = activity?.requestedOrientation
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val controller = dialogWindow?.let { WindowCompat.getInsetsController(it, it.decorView) }
            var previousLightStatusBars: Boolean? = null
            if (dialogWindow != null && controller != null) {
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                previousLightStatusBars = controller.isAppearanceLightStatusBars
                controller.isAppearanceLightStatusBars = false
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose {
                try {
                    activity?.requestedOrientation =
                        previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                } catch (_: Exception) {
                }
                try {
                    if (controller != null) {
                        previousLightStatusBars?.let { controller.isAppearanceLightStatusBars = it }
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                } catch (_: Exception) {
                }
            }
        }
        // Orientation changes can re-apply window insets; hide the bars again once the dialog
        // has settled in its landscape configuration.
        val configuration = LocalConfiguration.current
        LaunchedEffect(configuration.orientation, view) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            // Use the limiting dimension so a wide (2.1:1+) landscape screen keeps the whole
            // 16:9 stage visible with pillarboxing instead of cropping it vertically.
            val stageModifier = if (maxWidth * 9f > maxHeight * 16f) {
                Modifier.fillMaxHeight().aspectRatio(16f / 9f)
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            }
            PreviewStage(
                clock = clock,
                density = density,
                onSeekPreview = onSeekPreview,
                onSeekFinished = onSeekFinished,
                chart = chart,
                art = art,
                settings = settings,
                scale = scale,
                waitingForStage = waitingForStage,
                waitingForAudio = waitingForAudio,
                downloadProgress = downloadProgress,
                speedBoostActive = speedBoostActive,
                onSpeedBoost = onSpeedBoost,
                onTogglePlay = onTogglePlay,
                playerName = playerName,
                playerRating = playerRating,
                fullscreen = true,
                onToggleFullscreen = onDismiss,
                modifier = stageModifier,
            )
        }
    }
}

@Composable
private fun PreviewTransport(
    playing: Boolean,
    enabled: Boolean,
    sfxMuted: Boolean,
    onTogglePlay: () -> Unit,
    onToggleSfx: () -> Unit,
    onPreviousMeasure: () -> Unit,
    onNextMeasure: () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconButton(onClick = onPreviousMeasure, enabled = enabled) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = tr("上一小节"))
            }
            IconButton(onClick = onTogglePlay, enabled = enabled) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) tr("暂停") else tr("播放"),
                )
            }
            IconButton(onClick = onNextMeasure, enabled = enabled) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = tr("下一小节"))
            }
        }
        IconButton(onClick = onToggleSfx, enabled = enabled,
            modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(
                if (sfxMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (sfxMuted) tr("开启打击音效") else tr("关闭打击音效"),
            )
        }
    }
}

@Composable
private fun PreviewStageOverlay(
    waitingForStage: Boolean,
    waitingForAudio: Boolean,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
) {
    if (waitingForStage || waitingForAudio) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = Color.White,
                            backgroundColor = Color.Transparent,
                        ),
                        size = 28.dp,
                    )
                }
                Text(
                    text = if (waitingForStage) tr("正在加载谱面…") else tr("正在加载音乐…"),
                    style = MiuixTheme.textStyles.footnote1,
                    color = Color.White,
                )
            }
        }
        return
    }
    if (isPlaying) return
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape).clickable(onClick = onTogglePlay)
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = tr("播放"),
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

/** Streaming music download progress shown at the stage's bottom-left, like maimaid. */
@Composable
private fun MusicDownloadOverlay(
    progress: TrackDownloadProgress,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val speed = remember(progress.bytesPerSecond, context) {
        Formatter.formatShortFileSize(context, progress.bytesPerSecond.coerceAtLeast(0L))
    }
    Column(modifier = modifier) {
        Text(
            text = tr("{0}%", progress.percent),
            style = MiuixTheme.textStyles.footnote2,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = tr("{0}/s", speed),
            style = MiuixTheme.textStyles.footnote2,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun ChartSurface(
    chart: PreviewChart,
    art: ChartArt,
    settings: PreviewSettings,
    scale: Float,
    modifier: Modifier,
    playerName: String = "",
    playerRating: Double = 0.0,
    position: () -> Float,
) {
    val currentSettings by rememberUpdatedState(settings)
    val currentScale by rememberUpdatedState(scale)
    val currentPosition by rememberUpdatedState(position)
    val draw = remember(chart, art, playerName, playerRating) {
        Modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind {}
            val renderer = ChartRenderer(chart, art, size.width, size.height, playerName, playerRating)
            onDrawBehind {
                renderer.draw(drawContext.canvas.nativeCanvas, currentPosition(), currentSettings, currentScale)
            }
        }
    }
    Box(modifier.then(draw))
}

internal fun stageSeekPosition(originMs: Double, distancePx: Float, widthPx: Int, durationMs: Double): Double =
    (originMs + distancePx.toDouble() / widthPx.coerceAtLeast(1) * durationMs).coerceIn(0.0, durationMs)

@Stable
internal class PreviewClock {
    var position by mutableDoubleStateOf(0.0)
    var isPlaying by mutableStateOf(false)
    var isScrubbing by mutableStateOf(false)
    var wasPlayingBeforeScrub: Boolean = false
}

/**
 * True while the preview's track is still downloading/decoding. A missing track or a failed
 * track is not pending, so the chart still plays (silently in the failure case).
 */
internal fun previewAudioPending(hasAudio: Boolean, audioState: ChartAudioState): Boolean =
    hasAudio && when (audioState) {
        ChartAudioState.Idle, ChartAudioState.Preparing -> true
        is ChartAudioState.Ready, is ChartAudioState.Failed -> false
    }

private val SpeedBoostColor = Color(0xFFFFD700)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val DOWNLOAD_PROGRESS_POLL_MS = 100L
private const val BOOST_SPEED = 1.5f
