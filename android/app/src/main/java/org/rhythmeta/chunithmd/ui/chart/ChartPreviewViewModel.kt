package org.rhythmeta.chunithmd.ui.chart

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.rhythmeta.chunithmd.shared.CatalogSong
import org.rhythmeta.chunithmd.shared.chart.ChartPreviewRepository
import org.rhythmeta.chunithmd.shared.chart.ChartUnavailable
import org.rhythmeta.chunithmd.shared.chart.PreviewChart
import org.rhythmeta.chunithmd.shared.chart.PreviewOption
import org.rhythmeta.chunithmd.ui.chart.audio.ChartAudioState
import org.rhythmeta.chunithmd.ui.chart.audio.ChartStreamingVorbisTrack
import org.rhythmeta.chunithmd.ui.chart.audio.ChartTrackCache
import org.rhythmeta.chunithmd.ui.chart.audio.PcmChartAudioEngine

sealed interface ChartPreviewUiState {
    /** Checking the mapping and downloading/parsing the selected chart before showing controls. */
    data object Checking : ChartPreviewUiState

    /** The selected chart is fully parsed, so the stage, timelines and every control can render. */
    data class Ready(
        val song: CatalogSong,
        val options: List<PreviewOption>,
        val selected: PreviewOption,
        val chart: PreviewChart,
    ) : ChartPreviewUiState

    enum class Failure : ChartPreviewUiState {
        NoChart,
        LoadFailed,
    }
}

/**
 * Owns availability checking, the per-difficulty chart download and the unified PCM audio engine
 * for one preview page. The page stays on a plain progress ring until the selected chart has been
 * downloaded and parsed, then publishes Ready so every control can render real data at once.
 */
class ChartPreviewViewModel(
    private val song: CatalogSong,
    private val type: String,
    context: Context,
) : ViewModel() {
    private val appContext = context.applicationContext

    private val mutableState = MutableStateFlow<ChartPreviewUiState>(ChartPreviewUiState.Checking)
    val state: StateFlow<ChartPreviewUiState> = mutableState.asStateFlow()

    private val mutableAudioState = MutableStateFlow<ChartAudioState>(ChartAudioState.Idle)
    val audioState: StateFlow<ChartAudioState> = mutableAudioState.asStateFlow()

    val pcmEngine = PcmChartAudioEngine(appContext)

    private var loadJob: Job? = null
    private var audioPrepareJob: Job? = null
    private var preparedAudioPath: String? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { ChartTrackCache.cleanupLegacyDirectory(appContext) }
        load()
    }

    /** Re-checks availability and loads the selected chart after a failure notice's retry. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutableState.value = ChartPreviewUiState.Checking
            try {
                val options = ChartPreviewRepository.options(song, type)
                val selected = options.last()
                showWhenChartReady(options, selected)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: ChartUnavailable) {
                mutableState.value = ChartPreviewUiState.Failure.NoChart
            } catch (_: Exception) {
                mutableState.value = ChartPreviewUiState.Failure.LoadFailed
            }
        }
    }

    fun selectOption(option: PreviewOption) {
        val ready = mutableState.value as? ChartPreviewUiState.Ready ?: return
        if (ready.selected.chartPath == option.chartPath) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutableState.value = ChartPreviewUiState.Checking
            try {
                showWhenChartReady(ready.options, option)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutableState.value = ChartPreviewUiState.Failure.LoadFailed
            }
        }
    }

    /** Keeps the plain checking ring until the chart is parsed, so all controls appear together. */
    private suspend fun showWhenChartReady(options: List<PreviewOption>, selected: PreviewOption) {
        val loaded = ChartPreviewRepository.load(selected)
        pcmEngine.configure(loaded.chart, loaded.chart.durationMs.toDouble())
        prepareAudio(selected)
        mutableState.value = ChartPreviewUiState.Ready(
            song = song,
            options = options,
            selected = selected,
            chart = loaded.chart,
        )
    }

    private fun prepareAudio(option: PreviewOption) {
        val audioPath = option.audioPath
        if (preparedAudioPath == audioPath &&
            (pcmEngine.isReady || audioPrepareJob?.isActive == true)
        ) return
        preparedAudioPath = audioPath
        audioPrepareJob?.cancel()
        audioPrepareJob = null
        pcmEngine.pause()
        pcmEngine.stopSfx()
        mutableAudioState.value = ChartAudioState.Preparing
        audioPrepareJob = viewModelScope.launch {
            val ok = try {
                prepareAudioTrack(audioPath)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
            if (preparedAudioPath != audioPath) return@launch
            mutableAudioState.value = if (ok && pcmEngine.isReady) {
                pcmEngine.state.value
            } else {
                val failure = pcmEngine.state.value as? ChartAudioState.Failed
                ChartAudioState.Failed(failure?.message ?: "Unable to load chart audio")
            }
        }
    }

    private suspend fun prepareAudioTrack(audioPath: String): Boolean {
        // A cached song counts as recently used even when playback is served from disk.
        val cached = ChartTrackCache.touch(appContext, audioPath)
        if (cached != null) {
            if (pcmEngine.prepare(cached, "file:$audioPath:${cached.length()}:${cached.lastModified()}")) return true
            // A truncated/corrupt cached file must not permanently block preview.
            runCatching { ChartTrackCache.evict(appContext, audioPath) }
        }
        val track = ChartStreamingVorbisTrack { sink ->
            ChartTrackCache.stream(
                context = appContext,
                audioPath = audioPath,
                onTotalBytes = sink::onTotalBytes,
                onChunk = sink::onChunk,
            )
        }
        return pcmEngine.prepare(track, "stream:$audioPath")
    }

    override fun onCleared() {
        loadJob?.cancel()
        val engine = pcmEngine
        val preparation = audioPrepareJob
        engine.pause()
        CoroutineScope(Dispatchers.IO).launch {
            preparation?.cancel()
            preparation?.join()
            engine.release()
        }
    }

    class Factory(
        private val song: CatalogSong,
        private val type: String,
        private val context: Context,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ChartPreviewViewModel::class.java))
            return ChartPreviewViewModel(song, type, context) as T
        }
    }

}
