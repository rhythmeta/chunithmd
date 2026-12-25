import Foundation

/// Live counters of one mixer instance, read by the renderer's debug summary. Mirrors Android
/// `ChartMixer.Stats`.
nonisolated final class ChartMixerStats {
    var eventsDue: Int64 = 0
    var eventsMixed: Int64 = 0
    var eventsMuted: Int64 = 0
    var eventsWithoutSamples: Int64 = 0
    var maxFrameError: Int = 0
    var maxVoices: Int = 0
    var voiceEvictions: Int64 = 0
    var voiceHardStops: Int64 = 0
    var starvedBuffers: Int64 = 0
}

/// Pure, sample-accurate mixer for one decoded music stream plus the chart's SFX voices — direct
/// port of Android `ChartMixer`.
///
/// The gain staging follows the reference Web Audio graph: every cue voice is summed at its full
/// `PLAYER_GAIN = 1` (times the SFX master volume) with no normalization by the number of sounding
/// voices, and the final mix is hard-clipped to full scale at the output instead of being compressed
/// by a soft limiter. Release envelopes, channel groups, loop regions and combo-delay variants come
/// from the reference cue table, so dense sections keep the reference balance and decay.
///
/// Like the reference implementation the class is single-threaded: the renderer drives it from the
/// audio render callback only and publishes commands through its own mailbox, so the mixing hot path
/// takes no locks.
nonisolated final class ChartMixer: @unchecked Sendable {
    static let defaultMaxVoices = 64
    static let defaultFadeReserve = 16
    static let defaultEvictFadeMs = 8.0
    static let defaultMaxFramesPerBuffer = 2_048
    static let minReleaseMs = 5

    let sampleRate: Int
    let maxFramesPerBuffer: Int

    private let bank: ChartSfxSampleProviding
    private let voicePool: ChartVoicePool
    private var musicBuffer: [Int16]
    private var mixBuffer: [Float]

    private var musicSource: ChartPcmFrameSource?
    private var events: [ChartMixEvent] = []
    private var eventCursor = 0

    /// Music frame of the next `render` call; advances by the rendered frame count.
    private(set) var currentFrame: Int64 = 0

    var musicVolume: Float = 1
    var sfxVolume: Float = 1
    var sfxEnabled: Bool = true

    let stats = ChartMixerStats()

    init(
        sampleRate: Int,
        bank: ChartSfxSampleProviding,
        maxVoices: Int = ChartMixer.defaultMaxVoices,
        reserve: Int = ChartMixer.defaultFadeReserve,
        evictFadeMs: Double = ChartMixer.defaultEvictFadeMs,
        maxFramesPerBuffer: Int = ChartMixer.defaultMaxFramesPerBuffer
    ) {
        let rate = max(1, sampleRate)
        self.sampleRate = rate
        self.bank = bank
        voicePool = ChartVoicePool(
            maxVoices: max(1, maxVoices),
            reserve: max(2, reserve),
            evictFadeFrames: max(1, Int(evictFadeMs * Double(rate) / 1000.0))
        )
        let frames = max(64, maxFramesPerBuffer)
        self.maxFramesPerBuffer = frames
        musicBuffer = [Int16](repeating: 0, count: frames * 2)
        mixBuffer = [Float](repeating: 0, count: frames * 2)
    }

    func setMusicSource(_ source: ChartPcmFrameSource?) {
        musicSource = source
    }

    /// Publishes a new event list (chart load / switch). The cursor is re-anchored at the current
    /// frame so past events are not replayed; sustained loops are restored at the current frame.
    func setEvents(_ newEvents: [ChartMixEvent]) {
        // Stable sort by frame (Kotlin's sortedBy is stable; keep equal-frame events in input order).
        events = newEvents.enumerated()
            .sorted { lhs, rhs in
                if lhs.element.frame != rhs.element.frame { return lhs.element.frame < rhs.element.frame }
                return lhs.offset < rhs.offset
            }
            .map(\.element)
        reanchorCursor()
        restoreLoops()
    }

    func seekToFrame(_ frame: Int64) {
        currentFrame = max(0, frame)
        voicePool.stopAll()
        reanchorCursor()
        restoreLoops()
    }

    func stopAllVoices() {
        voicePool.stopAll()
    }

    /// Re-anchors after a pause: restores a sustained loop covering the current frame.
    func restoreAtCurrentFrame() {
        restoreLoops()
    }

    /// Renders `frames` stereo frames into `out` and advances the timeline. Returns the music frame
    /// of the start of the rendered buffer.
    @discardableResult
    func render(_ out: inout [Int16], frames: Int) -> Int64 {
        precondition(frames >= 1 && frames <= maxFramesPerBuffer, "frames=\(frames) outside 1...\(maxFramesPerBuffer)")
        precondition(out.count >= frames * 2, "output buffer too small")
        let bufferStart = currentFrame

        for index in 0..<(frames * 2) { mixBuffer[index] = 0 }

        voicePool.updateEnds(bufferStartFrame: bufferStart, frames: frames)
        triggerEvents(bufferStart: bufferStart, frames: frames)

        // Reference cue voices are summed at full gain: no 1/sqrt(voices) normalization.
        voicePool.render(
            into: &mixBuffer,
            frames: frames,
            bufferStartFrame: bufferStart,
            volume: sfxVolume,
            voiceBaseGain: 1
        )
        addMusic(bufferStart: bufferStart, frames: frames)
        writeOutput(&out, frames: frames)

        currentFrame += Int64(frames)
        if voicePool.audibleVoices > stats.maxVoices { stats.maxVoices = voicePool.audibleVoices }
        stats.voiceEvictions = Int64(voicePool.evictions)
        stats.voiceHardStops = Int64(voicePool.hardStops)
        return bufferStart
    }

    func release() {
        voicePool.stopAll()
        musicSource?.close()
        musicSource = nil
    }

    // MARK: - Events

    private func triggerEvents(bufferStart: Int64, frames: Int) {
        let bufferEnd = bufferStart + Int64(frames)
        while eventCursor < events.count && events[eventCursor].frame < bufferEnd {
            let event = events[eventCursor]
            eventCursor += 1
            stats.eventsDue += 1
            if !sfxEnabled {
                stats.eventsMuted += 1
                continue
            }
            let offset = Int(min(max(event.frame - bufferStart, 0), Int64(frames - 1)))
            let error = (bufferStart + Int64(offset)) - event.frame
            if abs(error) > abs(Int64(stats.maxFrameError)) { stats.maxFrameError = Int(error) }

            // Reference cue groups: stop older members before any voice of this cue starts. Like the
            // Android LinkedHashMap this uses the first kind of each group for the group's limit.
            if !event.kinds.isEmpty {
                for (index, kindIndex) in event.kinds.enumerated() {
                    guard let kind = ChartSfxKind(rawValue: Int(kindIndex)), kind.group >= 0 else { continue }
                    var seen = false
                    if index > 0 {
                        for prior in 0..<index {
                            if let earlier = ChartSfxKind(rawValue: Int(event.kinds[prior])),
                               earlier.group == kind.group {
                                seen = true
                                break
                            }
                        }
                    }
                    if !seen {
                        voicePool.prepareGroup(groupId: kind.group, limit: kind.groupLimit, delaySamples: offset)
                    }
                }
            }

            var started = false
            for index in event.kinds.indices {
                guard let kind = ChartSfxKind(rawValue: Int(event.kinds[index])) else { continue }
                guard let sample = bank.sample(kind) else {
                    stats.eventsWithoutSamples += 1
                    continue
                }
                let end = index < event.ends.count ? event.ends[index] : -1
                let delayMs = index < event.delaysMs.count ? Int(event.delaysMs[index]) : 0
                let delayFrames = delayMs * sampleRate / 1000
                // Reference: a cue whose stop lands before its (possibly delayed) onset is skipped.
                if end >= 0 && event.frame + Int64(delayFrames) >= end { continue }
                let releaseFrames = max(kind.releaseMs, Self.minReleaseMs) * sampleRate / 1000
                // Note: `start(...) || started` — not `started || start(...)`, which would skip the
                // voice start by short-circuiting.
                started = voicePool.start(
                    sample: sample,
                    frame: event.frame,
                    offsetInBuffer: offset,
                    isLooping: kind.looping,
                    stopFrame: end,
                    releaseFrames: releaseFrames,
                    releaseCurve: kind.releaseCurve,
                    releaseAmount: kind.releaseAmount,
                    delayFrames: delayFrames,
                    groupId: kind.group
                ) || started
            }
            if started { stats.eventsMixed += 1 }
        }
    }

    private func reanchorCursor() {
        eventCursor = lowerBound(frame: currentFrame)
    }

    /// Restores sustained loops when play resumes or a seek lands inside them.
    private func restoreLoops() {
        for event in events {
            // An event exactly at the current frame is triggered normally by the cursor; only loops
            // whose onset is already behind the playhead need restoring.
            if event.frame >= currentFrame { break }
            for index in event.kinds.indices {
                guard let kind = ChartSfxKind(rawValue: Int(event.kinds[index])) else { continue }
                let end = index < event.ends.count ? event.ends[index] : -1
                if !kind.looping || end <= currentFrame { continue }
                guard let sample = bank.sample(kind) else { continue }
                let channels = min(max(sample.channels, 1), 2)
                let frames = sample.samples.count / channels
                guard frames > 0 else { continue }
                let delta = currentFrame - event.frame
                let elapsed = Int(min(max(delta, 0), Int64(Int32.max)))
                let hasLoop = sample.loopEndFrame > sample.loopStartFrame
                let offset: Int
                if hasLoop {
                    let start = sample.loopStartFrame
                    let endFrame = min(sample.loopEndFrame, frames)
                    if elapsed < endFrame {
                        offset = elapsed
                    } else {
                        offset = start + ((elapsed - start) % max(1, endFrame - start))
                    }
                } else {
                    offset = elapsed % max(1, frames)
                }
                let releaseFrames = max(kind.releaseMs, Self.minReleaseMs) * sampleRate / 1000
                _ = voicePool.start(
                    sample: sample,
                    frame: currentFrame,
                    offsetInBuffer: 0,
                    isLooping: true,
                    stopFrame: end,
                    releaseFrames: releaseFrames,
                    releaseCurve: kind.releaseCurve,
                    releaseAmount: kind.releaseAmount,
                    delayFrames: 0,
                    groupId: -1,
                    startSampleFrame: offset
                )
            }
        }
    }

    private func lowerBound(frame: Int64) -> Int {
        var low = 0
        var high = events.count
        while low < high {
            let mid = (low + high) >> 1
            if events[mid].frame < frame { low = mid + 1 } else { high = mid }
        }
        return low
    }

    // MARK: - Music and output

    private func addMusic(bufferStart: Int64, frames: Int) {
        guard let source = musicSource else { return }
        let read = source.readFrames(
            startFrame: bufferStart,
            into: &musicBuffer,
            outOffset: 0,
            frames: frames
        )
        if read <= 0 {
            // The decoder had not caught up yet (decode still in flight): count it so a silent gap
            // is detectable instead of being invisible.
            if !source.isComplete { stats.starvedBuffers += 1 }
            return
        }
        let volume = musicVolume
        if volume == 0 { return }
        for index in 0..<(read * 2) {
            mixBuffer[index] += Float(musicBuffer[index]) / 32_768 * volume
        }
    }

    private func writeOutput(_ out: inout [Int16], frames: Int) {
        for index in 0..<(frames * 2) {
            // The reference graph clips at the destination; do not compress with a soft limiter.
            let value = min(max(mixBuffer[index], -1), 1)
            out[index] = Int16(clamping: Int(value * 32_768))
        }
    }
}
