import Foundation
import Observation
import Shared

/// PCM music + SFX engine for the chart preview — public audio API from
/// `docs/ios-chart-preview-port.md`.
///
/// One `AVAudioEngine` source node carries the whole mix: the decoded music stream and every SFX
/// voice are rendered by `ChartMixer` on the audio thread, so both paths share the same output
/// latency and SFX start on the exact sample frame of their event. The chart clock is derived from
/// the frames the mixer has produced, which makes the visible chart follow the audible mix.
///
/// The UI thread only publishes commands (play/pause/seek/settings) and reads `chartPositionMs`; it
/// never touches voices or buffers.
@MainActor
@Observable
final class ChartAudioEngine {
    /// `.idle` → `.preparing` → `.ready(durationMs:)` or `.failed(message)`.
    private(set) var state: ChartAudioStateKind = .idle

    /// Network download progress while the whole `.ogg` is being fetched into the cache; nil when
    /// the track is cached, decoding, or ready.
    private(set) var downloadProgress: ChartDownloadProgress?

    /// Length of the decoded track in milliseconds (0 until ready).
    private(set) var durationMs: Double = 0

    // Read-only mirrors of the values the audible mix is using, so the page can inspect them.
    private(set) var playbackSpeed: Float = 1
    private(set) var musicVolume: Float = 1
    private(set) var sfxVolume: Float = 1
    private(set) var sfxEnabled = true

    /// True once the track is decoded and the graph is ready.
    var isReady: Bool { state.isReady }

    /// Current chart position in milliseconds, extrapolated from the last rendered frame.
    var chartPositionMs: Double { renderer.chartPositionMs }

    /// Renderer/audio graph owner.
    private let renderer: ChartAudioRenderer

    /// Bumped on every `prepare`/`release`; only the newest preparation may publish state.
    private var prepareGeneration: UInt64 = 0
    /// Polls the renderer's thread-safe download tracker into the observable `downloadProgress`.
    private var progressTask: Task<Void, Never>?

    init() {
        renderer = ChartAudioRenderer()
    }

    /// Prepares the track for `audioPath` and configures the chart's SFX events.
    ///
    /// The complete `.ogg` is fetched into `Application Support/chart-audio/<id>.ogg` on first use
    /// (reused from cache afterwards) and decoded into memory; the SFX bank is loaded alongside.
    /// `chart` / `durationMs` are applied internally — callers do not need to call `configure`
    /// first. On a same-`audioPath` reuse (difficulty switch) the decoded track is kept, the SFX
    /// events are rebuilt for the new chart, and playback is reset to 0, paused.
    ///
    /// Returns false when the track cannot be played; `state` is then `.failed(message)` and the
    /// chart still runs silently on the controller's wall-clock fallback. Cancelled/superseded
    /// preparations return false without changing the state of the newer preparation.
    @discardableResult
    func prepare(audioPath: String, chart: PreviewChart, durationMs: Double) async -> Bool {
        prepareGeneration &+= 1
        let generation = prepareGeneration
        progressTask?.cancel()
        progressTask = nil
        downloadProgress = nil
        state = .preparing

        // The shared downloader invokes its callbacks on a background thread; the renderer keeps
        // them in a lock-guarded tracker. Poll that snapshot on the main actor so SwiftUI observes
        // the percentage and speed without any cross-thread state mutation.
        let monitor = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                let progress = self.renderer.downloadProgress
                if progress != self.downloadProgress {
                    self.downloadProgress = progress
                }
                try? await Task.sleep(for: .milliseconds(60))
            }
        }
        progressTask = monitor

        // `configure` is synchronous and runs on the main actor: it is what publishes the
        // (non-Sendable) KMP chart to the renderer. The asynchronous preparation only carries
        // sendable values into its concurrent execution.
        renderer.configure(chart: chart, durationMs: durationMs)
        let ready = await renderer.prepare(audioPath: audioPath, durationMs: durationMs)

        monitor.cancel()
        guard generation == prepareGeneration else { return false }
        progressTask = nil
        downloadProgress = nil
        if ready {
            let duration = renderer.trackDurationMs
            self.durationMs = duration
            state = .ready(durationMs: duration)
            return true
        } else {
            self.durationMs = 0
            state = .failed(renderer.failureDescription ?? "Unable to load chart audio")
            return false
        }
    }

    /// Publishes the chart whose SFX events are baked into the music PCM. `prepare` does this
    /// itself; calling `configure` again (e.g. after replacing a chart without re-preparing the
    /// track) rebuilds the event list at the current position. Safe before the track is ready.
    func configure(chart: PreviewChart) {
        renderer.configure(chart: chart, durationMs: Double(chart.durationMs))
    }

    func play() {
        renderer.play()
    }

    func pause() {
        renderer.pause()
    }

    /// Seeks the unified music + SFX timeline to a chart position in milliseconds. While playing,
    /// playback continues at the new position (`playAfterSeek: false` does not pause).
    func seek(toChartTimeMs chartTimeMs: Double, playAfterSeek: Bool) {
        renderer.seek(toChartTimeMs: chartTimeMs, playAfterSeek: playAfterSeek)
    }

    /// Effective music + SFX playback rate (settings speed × 1.5 boost), clamped to 0.1...3.
    func setPlaybackSpeed(_ speed: Float) {
        let clamped = min(3, max(0.1, speed))
        playbackSpeed = clamped
        renderer.setPlaybackSpeed(clamped)
    }

    func setMusicVolume(_ value: Float) {
        let clamped = min(1, max(0, value))
        musicVolume = clamped
        renderer.setMusicVolume(clamped)
    }

    func setSfxVolume(_ value: Float) {
        let clamped = min(1, max(0, value))
        sfxVolume = clamped
        renderer.setSfxVolume(clamped)
    }

    /// Mutes/unmutes *scheduled* SFX events. Voices already sounding still run their release
    /// envelope; pair with `stopSfx()` for an immediate mute.
    func setSfxEnabled(_ enabled: Bool) {
        sfxEnabled = enabled
        renderer.setSfxEnabled(enabled)
    }

    /// Stops every sounding SFX voice immediately (used on pause / mute).
    func stopSfx() {
        renderer.stopSfx()
    }

    /// Tears the audio graph down and resets state; called when the preview page goes away.
    /// Any in-flight preparation is invalidated.
    func release() {
        prepareGeneration &+= 1
        progressTask?.cancel()
        progressTask = nil
        renderer.release()
        state = .idle
        downloadProgress = nil
        durationMs = 0
        playbackSpeed = 1
        musicVolume = 1
        sfxVolume = 1
        sfxEnabled = true
    }

    /// One-line diagnostics for debug logging.
    var debugSummary: String { renderer.debugSummary }
}
