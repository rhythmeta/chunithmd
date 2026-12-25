import SwiftUI
import UIKit
import Shared

/// Full-page chart preview: difficulty selector, 16:9 stage, transport, timelines and settings.
///
/// The page stays on a plain progress ring while the mapping is checked and the selected chart is
/// fetched, parsed and its shared art decoded. Once ready, everything appears together; music may
/// still be preparing behind the stage overlay. The fullscreen player is drawn in place (rotating
/// the logical layout in portrait) so the page, controller and audio session stay alive beneath it.
struct ChartPreviewView: View {
    let song: CatalogSongViewData

    @State private var model: ChartPreviewViewModel
    @State private var sfxMuted = false
    @State private var boostActive = false
    @State private var fullscreen = false

    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    init(song: CatalogSongViewData, catalog: CatalogStore, personal: PersonalStore) {
        self.song = song
        _model = State(initialValue: ChartPreviewViewModel(song: song, catalog: catalog, personal: personal))
    }

    var body: some View {
        ZStack {
            content
                .opacity(fullscreen ? 0 : 1)
                .allowsHitTesting(!fullscreen)
                .accessibilityHidden(fullscreen)
            if fullscreen {
                fullscreenPlayer
            }
        }
        .background(AppTheme.page.ignoresSafeArea())
        .navigationTitle(tr("谱面预览"))
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(true)
        .toolbar(fullscreen ? .hidden : .visible, for: .navigationBar)
        .statusBarHidden(fullscreen)
        .persistentSystemOverlays(fullscreen ? .hidden : .automatic)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 18))
                        .symbolRenderingMode(.monochrome)
                        .foregroundStyle(.primary)
                }
                .tint(.primary)
                .accessibilityLabel(tr("返回"))
                .accessibilityIdentifier("chart-preview-back")
            }
        }
        .task { model.load() }
        .onAppear {
            // A chart preview is watched for minutes; the system idle timer must not cut it off.
            UIApplication.shared.isIdleTimerDisabled = true
            applyAudioSettings()
        }
        .onDisappear {
            // The in-place fullscreen player never removes this view; only a real dismissal does.
            guard !fullscreen else { return }
            UIApplication.shared.isIdleTimerDisabled = false
            model.release()
        }
        .onChange(of: model.chartRevision) { _, _ in
            restartPlayback()
        }
        .onChange(of: model.audioPending) { _, pending in
            guard model.state == .ready, let controller = model.controller else { return }
            if pending {
                controller.pause()
            } else {
                // The track became ready (or failed and we fall back to the wall clock): start from
                // the current position, which is 0 after a fresh chart. Never start audio that
                // finished loading while the app is in the background.
                applyAudioSettings()
                if scenePhase == .active { controller.play() }
            }
        }
        .onChange(of: model.settings) { _, _ in
            applyAudioSettings()
        }
        .onChange(of: sfxMuted) { _, _ in
            applySfxSettings()
        }
        .onChange(of: boostActive) { _, _ in
            applyPlaybackSpeed()
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase != .active else { return }
            setBoost(false)
            model.controller?.handleBackground()
        }
    }

    // MARK: - Content states

    @ViewBuilder
    private var content: some View {
        switch model.state {
        case .checking:
            ProgressView()
                .progressViewStyle(.circular)
                .tint(.primary)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityIdentifier("chart-preview-checking")
        case .failure(let failure):
            ChartPreviewFailureView(failure: failure) { model.load() }
        case .ready:
            readyContent
        }
    }

    @ViewBuilder
    private var readyContent: some View {
        if let chart = model.chart, let art = model.art, let analysis = model.analysis, let controller = model.controller {
            ScrollView {
                VStack(spacing: 12) {
                    if model.options.count > 1 {
                        ChartPreviewDifficultySelector(
                            options: model.options,
                            selectedID: model.selected?.id,
                            onSelect: { model.select($0) }
                        )
                    }

                    inlineStage(chart: chart, art: art, analysis: analysis, controller: controller)

                    ChartPreviewTransport(
                        isPlaying: controller.isPlaying,
                        enabled: !model.audioPending,
                        sfxMuted: sfxMuted,
                        onTogglePlay: togglePlayback,
                        onToggleSfx: { sfxMuted.toggle() },
                        onPreviousMeasure: { jumpMeasure(previous: true) },
                        onNextMeasure: { jumpMeasure(previous: false) }
                    )

                    ChartDensityTimeline(
                        data: analysis.density,
                        positionMs: controller.positionMs,
                        onScrubStart: { position in
                            controller.beginScrub()
                            controller.scrub(to: position)
                        },
                        onScrub: { position in controller.scrub(to: position) },
                        onScrubEnd: { controller.endScrub() },
                        enabled: !model.audioPending,
                        onDarkBackground: false
                    )

                    ChartRhythmTimeline(
                        data: analysis,
                        positionMs: controller.positionMs,
                        speedScale: rhythmSpeedScale,
                        isPlaying: controller.isPlaying
                    )

                    ChartDensityLegend()
                        .padding(.vertical, 6)

                    if model.audioFailed {
                        Text(tr("音乐不可用，已切换到静音预览"))
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .accessibilityIdentifier("chart-preview-audio-failure")
                    }

                    ChartSettingsPanels(settings: model.settings) { next in
                        model.updateSettings(next)
                    }
                    .padding(.top, 8)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("chart-preview-settings")
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 32)
            }
        }
    }

    private func inlineStage(
        chart: PreviewChart,
        art: ChartArt,
        analysis: ChartAnalysis,
        controller: ChartPlaybackController
    ) -> some View {
        ChartStageView(
            chart: chart,
            art: art,
            settings: model.settings,
            controller: controller,
            playerName: model.playerName,
            playerRating: model.playerRating
        )
        .aspectRatio(16.0 / 9.0, contentMode: .fit)
        .background(Color.black)
        .overlay {
            ChartPreviewStageOverlay(
                waitingForStage: false,
                waitingForAudio: model.audioPending,
                isPlaying: controller.isPlaying || controller.isScrubbing,
                onTogglePlay: togglePlayback
            )
        }
        .overlay(alignment: .bottomLeading) {
            if model.audioPending, !controller.isScrubbing, let progress = model.downloadProgress {
                ChartMusicDownloadOverlay(progress: progress)
                    .padding(.leading, 12)
                    .padding(.bottom, 34)
            }
        }
        .overlay(alignment: .topTrailing) {
            if boostActive {
                ChartSpeedBoostBadge()
            }
        }
        .clipShape(.rect(cornerRadius: 12))
        .contentShape(.rect(cornerRadius: 12))
        .modifier(ChartStageGestures(
            controller: controller,
            enabled: !model.audioPending,
            toggle: togglePlayback,
            boost: setBoost
        ))
        .overlay(alignment: .bottomTrailing) {
            ChartFullscreenButton(expanded: false, action: enterFullscreen)
                .padding(10)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chart-preview-stage")
        .accessibilityLabel(tr("谱面预览"))
    }

    @ViewBuilder
    private var fullscreenPlayer: some View {
        if let chart = model.chart, let art = model.art, let analysis = model.analysis,
           let controller = model.controller {
            ChartFullscreenView(
                chart: chart,
                art: art,
                analysis: analysis,
                settings: model.settings,
                controller: controller,
                playerName: model.playerName,
                playerRating: model.playerRating,
                audioPending: model.audioPending,
                downloadProgress: model.downloadProgress,
                boosted: boostActive,
                toggle: togglePlayback,
                boost: setBoost,
                exit: exitFullscreen
            )
        }
    }

    // MARK: - Derived state

    /// Android's rhythm-analysis lane scale: chart-speed scale at the effective playback rate,
    /// multiplied by the rhythm-analysis speed setting.
    private var rhythmSpeedScale: Double {
        let settings = model.settings
        let effectiveRate = settings.rate * (boostActive ? Float(ChartPreviewTiming.boostSpeed) : 1)
        return Double(settings.speedScale(actualRate: effectiveRate) * settings.rhythmSpeed)
    }

    // MARK: - Actions

    private func restartPlayback() {
        boostActive = false
        guard model.state == .ready, let controller = model.controller else { return }
        controller.rewind()
        applyAudioSettings()
        if !model.audioPending, scenePhase == .active {
            controller.play()
        }
    }

    private func togglePlayback() {
        guard !model.audioPending, let controller = model.controller else { return }
        setBoost(false)
        controller.toggle()
    }

    private func setBoost(_ active: Bool) {
        guard boostActive != active else { return }
        boostActive = active
    }

    private func jumpMeasure(previous: Bool) {
        guard !model.audioPending, let controller = model.controller, let analysis = model.analysis else { return }
        let target = Double(analysis.jump(position: Float(controller.currentPositionMs()), previous: previous))
        controller.seek(to: target)
    }

    private func enterFullscreen() {
        setBoost(false)
        model.controller?.endScrub()
        fullscreen = true
    }

    private func exitFullscreen() {
        setBoost(false)
        model.controller?.endScrub()
        fullscreen = false
    }

    // MARK: - Audio settings

    private func applyAudioSettings() {
        let settings = model.settings
        model.audioEngine.setMusicVolume(settings.music)
        applySfxSettings()
        applyPlaybackSpeed()
    }

    private func applySfxSettings() {
        model.audioEngine.setSfxVolume(model.settings.effects)
        model.audioEngine.setSfxEnabled(!sfxMuted)
        // `setSfxEnabled(false)` only mutes new events; stop voices already in their release tail.
        if sfxMuted { model.audioEngine.stopSfx() }
    }

    private func applyPlaybackSpeed() {
        model.controller?.applyPlaybackSpeed(
            settingsSpeed: Double(model.settings.rate),
            boost: boostActive ? ChartPreviewTiming.boostSpeed : 1
        )
    }
}

/// maimaid-style empty/error notice shown when the preview has no chart to display.
private struct ChartPreviewFailureView: View {
    let failure: ChartPreviewViewModel.Failure
    let onRetry: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label(tr("谱面预览"), systemImage: "music.note.list")
        } description: {
            Text(message)
        } actions: {
            Button(tr("重试"), systemImage: "arrow.clockwise", action: onRetry)
                .accessibilityIdentifier("chart-preview-retry")
        }
    }

    private var message: String {
        switch failure {
        case .noChart:
            return tr("该歌曲没有可预览的谱面")
        case .loadFailed:
            return tr("无法加载谱面预览")
        }
    }
}
