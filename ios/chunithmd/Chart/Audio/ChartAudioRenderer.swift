import AVFoundation
import Foundation
import os
import Shared

// MARK: - Host time

/// Converts the audio graph's render timestamps into the monotonic nanosecond clock the chart clock
/// runs on. `AudioTimeStamp.mHostTime` is `mach_absolute_time` ticks, and `CLOCK_UPTIME_RAW` is the
/// same time base expressed in nanoseconds, so both can be mixed without an extra epoch.
nonisolated enum ChartAudioHostTime {
    static func nanos(from timestamp: AudioTimeStamp) -> Int64 {
        guard timestamp.mFlags.contains(.hostTimeValid) else { return nowNanos() }
        var info = mach_timebase_info_data_t()
        guard mach_timebase_info(&info) == KERN_SUCCESS, info.denom != 0 else { return nowNanos() }
        let ticks = timestamp.mHostTime
        return Int64(ticks * UInt64(info.numer) / UInt64(info.denom))
    }

    static func nowNanos() -> Int64 {
        Int64(clock_gettime_nsec_np(CLOCK_UPTIME_RAW))
    }
}

// MARK: - Commands and control state

/// Everything that has to reach the mixer: only the audio render callback may mutate the mixer, so
/// the UI thread publishes commands instead of touching it.
nonisolated enum ChartAudioCommand: Sendable {
    case play
    case pause
    case seek(frame: Int64, playAfterSeek: Bool, token: UInt64)
    case setEvents([ChartMixEvent])
    case stopVoices
}

/// Lock-guarded control block shared by the UI thread (writer) and the audio render callback
/// (reader). Values the mixer needs on every buffer live here so the callback takes the lock exactly
/// once per buffer, and the critical sections are field copies only — never blocking work.
nonisolated final class ChartAudioControl: @unchecked Sendable {
    struct Snapshot: Sendable {
        var musicVolume: Float = 1
        var sfxVolume: Float = 1
        var sfxEnabled = true
        var playbackSpeed: Float = 1
        var mixPlaying = false

        /// Chart clock, seeded by the render callback. Optional because the sample rate is only
        /// known once the track format has been decoded.
        var clock: ChartAudioClock?

        /// Chart position published the moment a seek is requested, so the UI never shows the old
        /// position while the render thread catches up.
        var requestedSeekPositionMs: Double = 0
        var requestedSeekToken: UInt64 = 0
        var appliedSeekToken: UInt64 = 0
        var seekGeneration: UInt64 = 0

        var commands: [ChartAudioCommand] = []
    }

    private let lock = OSAllocatedUnfairLock(initialState: Snapshot())

    var snapshot: Snapshot { lock.withLockUnchecked { $0 } }

    func mutate<T>(_ body: (inout Snapshot) -> T) -> T { lock.withLockUnchecked(body) }

    /// Copies the control values and clears the command mailbox in one critical section. The drained
    /// array keeps its storage, so the callback never has to allocate for the hand-off itself.
    func beginBuffer() -> Snapshot {
        lock.withLockUnchecked { state in
            let drained = state
            if !state.commands.isEmpty { state.commands = [] }
            return drained
        }
    }

    /// Releases the clock and the mailbox but keeps the user's mix settings (volume, speed, mute).
    /// Used when a track is replaced by another one.
    func resetTransport() {
        lock.withLockUnchecked { state in
            state.commands = []
            state.clock = nil
            state.mixPlaying = false
            state.requestedSeekPositionMs = 0
            state.requestedSeekToken = 0
            state.appliedSeekToken = 0
            state.seekGeneration = 0
        }
    }

    /// Full reset used when the preview page goes away: also returns the mix settings to defaults so
    /// a later preview cannot inherit values from the previous page.
    func resetAll() {
        lock.withLockUnchecked { state in
            state = Snapshot()
        }
    }
}

// MARK: - Render-thread scratch

/// Mutable state owned exclusively by the audio render callback.
nonisolated final class ChartRenderThreadState: @unchecked Sendable {
    var timestampCounter = 0
    /// Set for the first rendered buffer after play/seek so the clock is seeded immediately instead
    /// of one poll interval into playback (which would leave the chart at 0 while the music runs).
    var needsClockSeed = true
    var mixScratch: [Float]

    init(maxOutputFrames: Int) {
        mixScratch = [Float](repeating: 0, count: max(1, maxOutputFrames) * 2)
    }
}

// MARK: - Graph

/// One prepared audio graph. Everything except `engine` / `sourceNode` (touched from the UI thread
/// while the graph is being created or torn down) is driven exclusively by the render callback.
nonisolated private final class ChartAudioGraph: @unchecked Sendable {
    let engine: AVAudioEngine
    let sourceNode: AVAudioSourceNode
    let mixer: ChartMixer
    let track: ChartPcmTrack
    let resampler: ChartPlaybackResampler
    let bank: ChartSfxSampleBank
    let sampleRate: Int

    init(
        engine: AVAudioEngine,
        sourceNode: AVAudioSourceNode,
        mixer: ChartMixer,
        track: ChartPcmTrack,
        resampler: ChartPlaybackResampler,
        bank: ChartSfxSampleBank,
        sampleRate: Int
    ) {
        self.engine = engine
        self.sourceNode = sourceNode
        self.mixer = mixer
        self.track = track
        self.resampler = resampler
        self.bank = bank
        self.sampleRate = sampleRate
    }

    var isRunning: Bool { engine.isRunning }

    func start() throws {
        guard !engine.isRunning else { return }
        try engine.start()
    }

    func pause() {
        if engine.isRunning { engine.pause() }
    }

    func teardown() {
        if engine.isRunning { engine.pause() }
        engine.stop()
        engine.disconnectNodeOutput(sourceNode)
        engine.detach(sourceNode)
        mixer.release()
        track.close()
    }
}

// MARK: - Renderer

/// PCM music + SFX renderer for the chart preview — the chunithmd adaptation of maimaid's
/// `ChartAudioRenderer`.
///
/// The whole mix is produced by `ChartMixer` inside one `AVAudioSourceNode` render callback: the
/// decoded music PCM and every SFX voice share the same output latency, and an SFX event starts on
/// the exact sample frame of its event. Playback speed comes from `ChartPlaybackResampler` so the
/// pitch follows the speed (as Android `AudioTrack.PlaybackParams` does) and the SFX timeline stays
/// locked to the music frame axis. The chart clock is extrapolated from the render timestamps the
/// graph reports, so the visible chart follows the audible mix.
///
/// Threading: the UI thread only publishes commands (`play`/`pause`/`seek`/settings) through
/// `ChartAudioControl` and reads `chartPositionMs`; it never touches the mixer. The render callback
/// drains that mailbox and is the single writer of all mixer, resampler and clock state.
nonisolated final class ChartAudioRenderer: @unchecked Sendable {
    private static let outputChunkFrames = 1_024
    private static let timestampPollBuffers = 4

    /// Main-thread state. Guarded because `prepare` is asynchronous and may resume off the main
    /// actor while the UI keeps calling `play`/`pause`/`seek`.
    private struct RendererState: @unchecked Sendable {
        var graph: ChartAudioGraph?
        var isReady = false
        var preparedKey: String?
        var generation: UInt64 = 0
        var trackDurationMs: Double = 0

        /// Last published configuration, kept even when no mixer exists yet (chart loaded before
        /// the track finished preparing, or a difficulty switch while the audio is still decoding).
        var chart: PreviewChart?
        var chartDurationMs: Double = 0

        /// Play/pause/seek requests made before the track was ready, honoured on the first ready
        /// graph.
        var desiredPlaying = false
        var pendingSeek: (chartTimeMs: Double, playAfterSeek: Bool)?
    }

    private struct SessionState {
        var isActivated = false
        var category: AVAudioSession.Category = .soloAmbient
        var mode: AVAudioSession.Mode = .default
        var options: AVAudioSession.CategoryOptions = []
    }

    private let control = ChartAudioControl()
    private let stateLock = OSAllocatedUnfairLock(initialState: RendererState())
    private let sessionLock = NSLock()
    private var session = SessionState()
    private let errorLock = OSAllocatedUnfairLock<String?>(initialState: nil)

    /// Download progress sink updated by the shared downloader's callbacks; read by the engine.
    private let tracker = ChartDownloadTracker()

    // MARK: - Lifecycle

    /// Prepares the audio for `audioPath`: uses the persistent OGG cache when valid, downloads the
    /// complete file through the shared repository otherwise, decodes it into memory and starts the
    /// graph once a short lead is decoded. The SFX bank is loaded alongside the track.
    ///
    /// The chart itself is published separately with `configure(chart:durationMs:)` (the engine
    /// calls it synchronously on the main actor before starting this asynchronous preparation), so
    /// only sendable values cross into the concurrent preparation. Returns false when the track
    /// cannot be played; the chart then runs silently.
    func prepare(audioPath: String, durationMs: Double) async -> Bool {
        // Same track already decoded (e.g. another difficulty of the same song): keep the PCM,
        // rebuild the SFX timeline for the new chart (already queued by `configure`), stop playback
        // voices and reset the position to 0, paused.
        let sameTrack = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            guard state.isReady, state.preparedKey == audioPath, let graph = state.graph else { return nil }
            state.desiredPlaying = false
            state.pendingSeek = nil
            return graph
        }
        if let graph = sameTrack {
            control.mutate { state in
                state.mixPlaying = false
                state.clock?.setPlaying(false, nanoTime: ChartAudioHostTime.nowNanos())
                state.seekGeneration &+= 1
                state.requestedSeekPositionMs = 0
                state.requestedSeekToken = state.seekGeneration
                state.commands.append(.seek(frame: 0, playAfterSeek: false, token: state.seekGeneration))
            }
            graph.pause()
            setError(nil)
            return true
        }

        // Validate the manifest's audio path before touching the cache or the network.
        do {
            _ = try ChartTrackCache.audioId(audioPath)
        } catch {
            setError(error.localizedDescription)
            return false
        }

        // A different track replaces the current one: tear the old graph down first so it cannot
        // keep playing (or leak) while the new track is being decoded and downloaded.
        let stale = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            let previous = state.graph
            state.graph = nil
            state.isReady = false
            state.preparedKey = nil
            state.trackDurationMs = 0
            state.desiredPlaying = false
            state.pendingSeek = nil
            state.generation &+= 1
            return previous
        }
        stale?.teardown()
        control.resetTransport()
        setError(nil)
        let generation = stateLock.withLockUnchecked { $0.generation }

        // Decode the bundled FLAC cues into the persistent PCM cache alongside the song download /
        // decode; the result is joined only once the track has a usable preroll.
        let bankTask = Task.detached(priority: .userInitiated) {
            ChartSfxSampleBank.loadSync(sampleRate: ChartSfxSampleBank.assetRate, bundle: .main)
        }

        // Resolve a decodable file. A corrupt / truncated cached file is evicted and the track is
        // downloaded again, so a bad cache can never permanently block the preview.
        var track: ChartPcmTrack?
        var lastFailure = "Unable to load chart audio"
        var attempt = 0
        while attempt < 2 {
            attempt += 1
            if Task.isCancelled || !isCurrent(generation) {
                bankTask.cancel()
                return false
            }
            let fileURL: URL
            do {
                if let cached = ChartTrackCache.touch(audioPath: audioPath) {
                    fileURL = cached
                } else {
                    fileURL = try await ChartTrackCache.download(audioPath: audioPath, tracker: tracker)
                }
            } catch {
                if Task.isCancelled || !isCurrent(generation) {
                    bankTask.cancel()
                    return false
                }
                lastFailure = "Unable to download chart audio: \(error.localizedDescription)"
                break
            }
            if Task.isCancelled || !isCurrent(generation) {
                bankTask.cancel()
                return false
            }

            let candidate = ChartPcmTrack(url: fileURL)
            candidate.start()
            let ready = await candidate.awaitReady()
            if Task.isCancelled || !isCurrent(generation) {
                candidate.close()
                bankTask.cancel()
                return false
            }
            if ready, candidate.sampleRate > 0, candidate.frameCount > 0 {
                track = candidate
                break
            }
            lastFailure = candidate.failureDescription ?? "Unable to decode the chart track"
            candidate.close()
            // Drop the unusable file and retry once from the network.
            ChartTrackCache.evict(audioPath: audioPath)
        }

        guard let track else {
            bankTask.cancel()
            if isCurrent(generation) {
                setError(lastFailure)
                control.resetTransport()
            }
            return false
        }

        let sampleRate = track.sampleRate
        guard sampleRate >= 8_000, sampleRate <= 192_000 else {
            track.close()
            bankTask.cancel()
            if isCurrent(generation) {
                setError("Unsupported chart audio sample rate: \(sampleRate)")
            }
            return false
        }

        let bank = await bankTask.value
        if Task.isCancelled || !isCurrent(generation) {
            track.close()
            return false
        }
        let resampledBank = bank.resampled(to: sampleRate)
        guard let graph = makeGraph(track: track, bank: resampledBank, sampleRate: sampleRate) else {
            track.close()
            if isCurrent(generation) { setError("Unable to start the audio graph for the chart track") }
            return false
        }

        let trackDuration = track.durationMs
        let committed = stateLock.withLockUnchecked { state -> Bool in
            guard state.generation == generation else { return false }
            state.graph = graph
            state.isReady = true
            state.preparedKey = audioPath
            state.trackDurationMs = trackDuration
            return true
        }
        guard committed else {
            // A newer preparation (or a release) won the race: drop this graph instead of leaking it.
            graph.teardown()
            return false
        }

        let initialSpeed = control.snapshot.playbackSpeed
        control.mutate { state in
            var clock = ChartAudioClock(sampleRate: sampleRate)
            // The speed may have been set while the track was still decoding; the clock has to start
            // at that rate or the chart would run at 1x against a faster music stream.
            clock.setSpeed(initialSpeed, nanoTime: ChartAudioHostTime.nowNanos())
            state.clock = clock
            if state.mixPlaying {
                state.clock?.setPlaying(true, nanoTime: ChartAudioHostTime.nowNanos())
            }
        }
        publishEvents()
        flushLatchedRequests()
        setError(nil)
        return true
    }

    /// Publishes the chart whose SFX events are baked into the music PCM. Safe before the track is
    /// ready: the configuration is kept for the moment the graph appears, and re-published on every
    /// change (difficulty switch on the same audio, reload).
    func configure(chart: PreviewChart, durationMs: Double) {
        stateLock.withLockUnchecked { state in
            state.chart = chart
            state.chartDurationMs = max(0, durationMs)
        }
        publishEvents()
    }

    /// Tears the audio graph down; called when the preview page goes away.
    func release() {
        let graph = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            let stale = state.graph
            state.graph = nil
            state.isReady = false
            state.preparedKey = nil
            state.trackDurationMs = 0
            state.chart = nil
            state.chartDurationMs = 0
            state.desiredPlaying = false
            state.pendingSeek = nil
            state.generation &+= 1
            return stale
        }
        graph?.teardown()
        control.resetAll()
        tracker.begin()
        setError(nil)
        deactivateSession()
    }

    // MARK: - Transport

    func play() {
        let snapshot = stateLock.withLockUnchecked { state -> (ChartAudioGraph?, Bool) in
            state.desiredPlaying = true
            return (state.graph, state.isReady)
        }
        guard let graph = snapshot.0, snapshot.1 else { return }
        activateSessionIfNeeded()
        control.mutate { $0.commands.append(.play) }
        do {
            try graph.start()
            setError(nil)
        } catch {
            setError("Unable to start audio playback: \(error.localizedDescription)")
        }
    }

    func pause() {
        let graph = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            state.desiredPlaying = false
            return state.graph
        }
        control.mutate { state in
            state.mixPlaying = false
            state.clock?.setPlaying(false, nanoTime: ChartAudioHostTime.nowNanos())
        }
        guard let graph else { return }
        // Stopping the engine stops the render callback, so the clock is frozen here and the queued
        // commands are applied by the first callback after the next start. Nothing is audible while
        // paused, so deferring them is equivalent to the reference engine's idle mix thread.
        graph.pause()
        control.mutate { $0.commands.append(.pause) }
    }

    func stopSfx() {
        control.mutate { $0.commands.append(.stopVoices) }
    }

    /// Seeks to a chart position (milliseconds), clamped to the configured chart duration.
    func seek(toChartTimeMs chartTimeMs: Double, playAfterSeek: Bool) {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.isReady, state.chartDurationMs)
        }
        guard let graph = configuration.0, configuration.1 else {
            stateLock.withLockUnchecked { state in
                state.pendingSeek = (chartTimeMs, playAfterSeek)
                state.desiredPlaying = playAfterSeek
            }
            return
        }
        let limit = configuration.2 > 0 ? configuration.2 : Double.greatestFiniteMagnitude
        let clampedMs = min(max(0, chartTimeMs), limit)
        let targetFrame = ChartMixEvents.frameForMs(clampedMs, sampleRate: graph.sampleRate)
        control.mutate { state in
            state.seekGeneration &+= 1
            state.requestedSeekPositionMs = clampedMs
            state.requestedSeekToken = state.seekGeneration
            state.commands.append(
                .seek(frame: targetFrame, playAfterSeek: playAfterSeek, token: state.seekGeneration)
            )
        }
        if playAfterSeek {
            stateLock.withLockUnchecked { $0.desiredPlaying = true }
            activateSessionIfNeeded()
            do {
                try graph.start()
                setError(nil)
            } catch {
                setError("Unable to start audio playback: \(error.localizedDescription)")
            }
        }
    }

    // MARK: - Settings

    /// Effective music + SFX playback rate (settings speed × 1.5 boost, clamped to 0.1...3).
    func setPlaybackSpeed(_ speed: Float) {
        let clamped = min(3, max(0.1, speed))
        control.mutate { $0.playbackSpeed = clamped }
    }

    func setMusicVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.musicVolume = clamped }
    }

    func setSfxVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.sfxVolume = clamped }
    }

    func setSfxEnabled(_ enabled: Bool) {
        control.mutate { $0.sfxEnabled = enabled }
    }

    // MARK: - Introspection

    /// Decoded track duration in milliseconds (0 while not ready).
    var trackDurationMs: Double {
        stateLock.withLockUnchecked { $0.trackDurationMs }
    }

    /// Audible chart position in milliseconds, extrapolated from the last render timestamp.
    var chartPositionMs: Double {
        let state = stateLock.withLockUnchecked { $0 }
        guard state.isReady else { return 0 }
        let live = control.snapshot
        if live.requestedSeekToken > live.appliedSeekToken { return live.requestedSeekPositionMs }
        guard let clock = live.clock, clock.sampleRate > 0 else { return 0 }
        let frame = Int64(max(0, clock.positionFrameAt(ChartAudioHostTime.nowNanos()).rounded(.down)))
        let chart = Double(frame) * 1000.0 / Double(clock.sampleRate)
        let limit = state.chartDurationMs > 0 ? state.chartDurationMs : Double.greatestFiniteMagnitude
        return min(max(0, chart), limit)
    }

    /// Download progress snapshot while the network download is in flight, else nil.
    var downloadProgress: ChartDownloadProgress? { tracker.progress }

    /// Last failure message, for the engine's `.failed` state.
    var failureDescription: String? { errorLock.withLockUnchecked { $0 } }

    /// One-line diagnostics for debug logging.
    var debugSummary: String {
        let state = stateLock.withLockUnchecked { $0 }
        guard let graph = state.graph else {
            let error = errorLock.withLockUnchecked { $0 }.map { " error=\($0)" } ?? ""
            return "pcm=not-ready\(error)"
        }
        let stats = graph.mixer.stats
        let live = control.snapshot
        return "pcm sr=\(graph.sampleRate) due=\(stats.eventsDue) mixed=\(stats.eventsMixed) "
            + "starved=\(stats.starvedBuffers) decodeDone=\(graph.track.isComplete) "
            + "muted=\(stats.eventsMuted) noSample=\(stats.eventsWithoutSamples) "
            + "maxFrameError=\(stats.maxFrameError) maxVoices=\(stats.maxVoices) "
            + "evictions=\(stats.voiceEvictions) hardStops=\(stats.voiceHardStops) "
            + "sfxSamples=\(graph.bank.loadedKinds.count)/\(ChartSfxKind.allCases.count) "
            + "speed=\(live.playbackSpeed) seekLatched=\(live.requestedSeekToken > live.appliedSeekToken)"
    }

    // MARK: - Configuration plumbing

    private func publishEvents() {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.chart, state.chartDurationMs)
        }
        guard let graph = configuration.0, let chart = configuration.1, graph.sampleRate > 0 else { return }
        let events = ChartMixEvents.build(chart: chart, sampleRate: graph.sampleRate)
        control.mutate { $0.commands.append(.setEvents(events)) }
    }

    /// Applies a seek or a play request that arrived before the track was ready.
    private func flushLatchedRequests() {
        let latched = stateLock.withLockUnchecked { state -> (seek: (Double, Bool)?, playing: Bool) in
            let seek = state.pendingSeek
            state.pendingSeek = nil
            return (seek, state.desiredPlaying)
        }
        if let pending = latched.seek {
            seek(toChartTimeMs: pending.0, playAfterSeek: pending.1)
        }
        if latched.playing {
            play()
        }
    }

    private func isCurrent(_ generation: UInt64) -> Bool {
        stateLock.withLockUnchecked { $0.generation == generation }
    }

    private func setError(_ message: String?) {
        errorLock.withLockUnchecked { $0 = message }
    }

    // MARK: - Graph construction

    private func makeGraph(
        track: ChartPcmTrack,
        bank: ChartSfxSampleBank,
        sampleRate: Int
    ) -> ChartAudioGraph? {
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 2) else {
            return nil
        }
        let chunkFrames = Self.outputChunkFrames
        let mixerFrames = ChartPlaybackResampler.requiredMixerFrames(forOutputFrames: chunkFrames)
        let mixer = ChartMixer(sampleRate: sampleRate, bank: bank, maxFramesPerBuffer: mixerFrames)
        mixer.setMusicSource(track)
        let live = control.snapshot
        mixer.musicVolume = live.musicVolume
        mixer.sfxVolume = live.sfxVolume
        mixer.sfxEnabled = live.sfxEnabled

        let resampler = ChartPlaybackResampler(maxOutputFrames: chunkFrames)
        resampler.setStep(Double(live.playbackSpeed))
        let renderState = ChartRenderThreadState(maxOutputFrames: chunkFrames)
        let pollBuffers = Self.timestampPollBuffers
        let engine = AVAudioEngine()
        // Capture the control block, not `self`: the engine keeps the block alive for the lifetime of
        // the graph, and a `self` capture would create a retain cycle with the renderer.
        let control = self.control

        let renderBlock: AVAudioSourceNodeRenderBlock = { isSilence, timestamp, frameCount, audioBufferList in
            let buffers = UnsafeMutableAudioBufferListPointer(audioBufferList)
            let hostNanos = ChartAudioHostTime.nanos(from: timestamp.pointee)
            let live = control.beginBuffer()
            var playing = live.mixPlaying
            for command in live.commands {
                switch command {
                case .play:
                    playing = true
                    renderState.needsClockSeed = true
                    mixer.restoreAtCurrentFrame()
                    control.mutate { state in
                        state.mixPlaying = true
                        state.clock?.setPlaying(true, nanoTime: hostNanos)
                    }
                case .pause:
                    playing = false
                    mixer.stopAllVoices()
                    control.mutate { state in
                        state.mixPlaying = false
                        state.clock?.setPlaying(false, nanoTime: hostNanos)
                    }
                case let .seek(frame, playAfterSeek, token):
                    mixer.seekToFrame(frame)
                    // If the seek lands outside what the background decoder has produced, restart
                    // the decoder there instead of leaving the music silent until it catches up.
                    if !track.isComplete,
                       frame >= track.decodedFrames || frame < track.baseFrame {
                        track.requestSeek(frame: frame)
                    }
                    resampler.reset(atFrame: frame)
                    renderState.needsClockSeed = true
                    playing = playAfterSeek || playing
                    control.mutate { state in
                        state.mixPlaying = playing
                        state.appliedSeekToken = token
                        state.clock?.reset(frame: Double(frame), nanoTime: hostNanos, playing: playing)
                    }
                case let .setEvents(events):
                    mixer.setEvents(events)
                case .stopVoices:
                    mixer.stopAllVoices()
                }
            }

            let requestedSpeed = min(
                Double(ChartPlaybackResampler.maximumStep),
                max(Double(ChartPlaybackResampler.minimumStep), Double(live.playbackSpeed))
            )
            if abs(resampler.step - requestedSpeed) > 0.000_001 {
                resampler.setStep(requestedSpeed)
            }
            if let clock = live.clock, abs(clock.playbackSpeed - requestedSpeed) > 0.000_001 {
                control.mutate { state in
                    state.clock?.setSpeed(live.playbackSpeed, nanoTime: hostNanos)
                }
            }

            guard playing, frameCount > 0 else {
                for index in 0..<buffers.count {
                    if let data = buffers[index].mData {
                        memset(data, 0, Int(buffers[index].mDataByteSize))
                    }
                }
                isSilence.pointee = true
                return noErr
            }

            mixer.musicVolume = live.musicVolume
            mixer.sfxVolume = live.sfxVolume
            mixer.sfxEnabled = live.sfxEnabled

            var produced = 0
            var firstMusicFrame: Int64 = 0
            var chunkIndex = 0
            while produced < Int(frameCount) {
                let chunk = min(chunkFrames, Int(frameCount) - produced)
                let musicFrame = resampler.render(
                    into: &renderState.mixScratch,
                    frames: chunk,
                    mixer: mixer
                )
                if chunkIndex == 0 { firstMusicFrame = musicFrame }
                if buffers.count >= 2,
                   let left = buffers[0].mData?.assumingMemoryBound(to: Float.self),
                   let right = buffers[1].mData?.assumingMemoryBound(to: Float.self) {
                    let mix = renderState.mixScratch
                    for index in 0..<chunk {
                        left[produced + index] = mix[index * 2]
                        right[produced + index] = mix[index * 2 + 1]
                    }
                } else if buffers.count >= 1,
                          let interleaved = buffers[0].mData?.assumingMemoryBound(to: Float.self) {
                    let mix = renderState.mixScratch
                    for index in 0..<(chunk * 2) {
                        interleaved[produced * 2 + index] = mix[index]
                    }
                }
                produced += chunk
                chunkIndex += 1
            }

            // Publish a (frame, host time) pair the way `AudioTrack.getTimestamp` does; the chart
            // clock extrapolates between polls.
            renderState.timestampCounter += 1
            if renderState.needsClockSeed || renderState.timestampCounter >= pollBuffers {
                renderState.needsClockSeed = false
                renderState.timestampCounter = 0
                control.mutate { state in
                    state.clock?.onTimestamp(frame: firstMusicFrame, nanoTime: hostNanos)
                }
            }
            isSilence.pointee = false
            return noErr
        }

        let sourceNode = AVAudioSourceNode(format: format, renderBlock: renderBlock)
        engine.attach(sourceNode)
        engine.connect(sourceNode, to: engine.mainMixerNode, format: format)
        engine.prepare()
        return ChartAudioGraph(
            engine: engine,
            sourceNode: sourceNode,
            mixer: mixer,
            track: track,
            resampler: resampler,
            bank: bank,
            sampleRate: sampleRate
        )
    }

    // MARK: - Audio session

    private func activateSessionIfNeeded() {
        sessionLock.lock()
        let alreadyActive = session.isActivated
        sessionLock.unlock()
        guard !alreadyActive else { return }
        let shared = AVAudioSession.sharedInstance()
        sessionLock.lock()
        session.category = shared.category
        session.mode = shared.mode
        session.options = shared.categoryOptions
        sessionLock.unlock()
        do {
            try shared.setCategory(.playback, mode: .default, options: [])
            try shared.setActive(true)
            sessionLock.lock()
            session.isActivated = true
            sessionLock.unlock()
        } catch {
            // Keep the app's previous session configuration when activation fails; otherwise every
            // later preview would inherit a half-applied category.
            sessionLock.lock()
            let previous = session
            sessionLock.unlock()
            try? shared.setCategory(previous.category, mode: previous.mode, options: previous.options)
            setError("Unable to activate the audio session: \(error.localizedDescription)")
        }
    }

    private func deactivateSession() {
        sessionLock.lock()
        let active = session.isActivated
        let previous = session
        session.isActivated = false
        sessionLock.unlock()
        guard active else { return }
        let shared = AVAudioSession.sharedInstance()
        try? shared.setActive(false, options: .notifyOthersOnDeactivation)
        try? shared.setCategory(previous.category, mode: previous.mode, options: previous.options)
    }
}
