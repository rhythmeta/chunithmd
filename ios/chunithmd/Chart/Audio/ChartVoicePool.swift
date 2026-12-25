import Foundation

/// Reference release envelope (Web Audio `releaseCurve`): progress 0..1 to curve value 0..1.
/// Type 0 is linear; types 1..4 are the reference's shaped curves. Direct port of Android
/// `releaseProgress` (`VoicePool.kt`).
nonisolated func chartReleaseProgress(type: Int, control: Float, amount: Float) -> Float {
    let x = min(max(control, 0), 1)
    let a = min(max(amount, 0), 2)
    switch type {
    case 0:
        return x
    case 1:
        if a > 1 {
            let x2 = x * x
            return ((a - 1) * x2 + (2 - a)) * x2
        } else {
            return (x * a + (1 - a)) * x
        }
    case 2:
        if a > 1 {
            let y = (2 - x) * x
            return ((1 - y) * a + y) * y
        } else {
            return ((1 - x) * a + 1) * x
        }
    case 3:
        if a <= 1 {
            return ((3 - (x + x)) * (x * a) + (1 - a)) * x
        } else {
            let k = 8 - a * 6
            let y = x <= 0.5 ? x : 1 - x
            let z = (k * (0.5 - y) + 2) * (y * y)
            return x <= 0.5 ? z : 1 - z
        }
    default:
        if a <= 1 {
            if x > 0.5 {
                return (x + x - 3) * (x * a) + a + x
            } else {
                return (a + 1 - a * 2 * x) * x
            }
        } else {
            let y = (x - 1) * (x * 4)
            let z = y * a
            let w = y * 0.5
            if x <= 0.5 {
                return (y - z - a) * w
            } else {
                return 1 - (y - a - z) * w
            }
        }
    }
}

/// Fixed-capacity SFX voice pool aligned with the reference cue player — direct port of Android
/// `VoicePool`.
///
/// A voice carries the reference release envelope, optional start delay, loop region and channel
/// group. `prepareGroup` implements the reference group/category limits: either stop every older
/// voice of the group (limit 0) or stop the oldest until fewer than `limit` remain.
///
/// Owned exclusively by the mixer on the audio render thread; no locking.
nonisolated final class ChartVoicePool: @unchecked Sendable {
    private let maxVoices: Int
    private let reserve: Int
    private let evictFadeFrames: Int
    private let capacity: Int

    private var samples: [ChartSfxSample?]
    private var sampleChannels: [Int]
    private var sampleLoopStart: [Int]
    private var sampleLoopEnd: [Int]
    private var samplePosition: [Int]
    private var startFrame: [Int64]
    private var sequence: [Int64]
    private var endFrame: [Int64]
    private var looping: [Bool]
    private var delayFrames: [Int]
    private var group: [Int]
    private var releaseFrames: [Int]
    private var releaseCurve: [Int]
    private var releaseAmount: [Float]
    private var fadeLeft: [Int]
    private var fadeTotal: [Int]
    private var fadeDelay: [Int]
    private var fadeCurve: [Int]
    private var fadeAmount: [Float]
    private var active: [Bool]
    private var bufferOffset: [Int]

    private var activeCount = 0
    private var nextSequence: Int64 = 0
    private var evictionCount = 0
    private var hardStopCount = 0
    private var peakVoices = 0

    init(maxVoices: Int, reserve: Int, evictFadeFrames: Int) {
        let voices = max(1, maxVoices)
        let spare = max(2, reserve)
        self.maxVoices = voices
        self.reserve = spare
        self.evictFadeFrames = max(1, evictFadeFrames)
        capacity = voices + spare
        let count = capacity
        samples = [ChartSfxSample?](repeating: nil, count: count)
        sampleChannels = [Int](repeating: 0, count: count)
        sampleLoopStart = [Int](repeating: 0, count: count)
        sampleLoopEnd = [Int](repeating: 0, count: count)
        samplePosition = [Int](repeating: 0, count: count)
        startFrame = [Int64](repeating: 0, count: count)
        sequence = [Int64](repeating: 0, count: count)
        endFrame = [Int64](repeating: 0, count: count)
        looping = [Bool](repeating: false, count: count)
        delayFrames = [Int](repeating: 0, count: count)
        group = [Int](repeating: -1, count: count)
        releaseFrames = [Int](repeating: 0, count: count)
        releaseCurve = [Int](repeating: 0, count: count)
        releaseAmount = [Float](repeating: 1, count: count)
        fadeLeft = [Int](repeating: 0, count: count)
        fadeTotal = [Int](repeating: 0, count: count)
        fadeDelay = [Int](repeating: 0, count: count)
        fadeCurve = [Int](repeating: 0, count: count)
        fadeAmount = [Float](repeating: 1, count: count)
        active = [Bool](repeating: false, count: count)
        bufferOffset = [Int](repeating: 0, count: count)
    }

    var audibleVoices: Int { activeCount }
    var evictions: Int { evictionCount }
    var hardStops: Int { hardStopCount }
    var peak: Int { peakVoices }

    /// Starts one voice. Returns false only when no slot could be freed (never in practice: the
    /// reserve plus hard-stop fallbacks guarantee a slot under any density).
    @discardableResult
    func start(
        sample: ChartSfxSample,
        frame: Int64,
        offsetInBuffer: Int,
        isLooping: Bool,
        stopFrame: Int64,
        releaseFrames: Int,
        releaseCurve: Int = 0,
        releaseAmount: Float = 1,
        delayFrames: Int = 0,
        groupId: Int = -1,
        startSampleFrame: Int = 0
    ) -> Bool {
        if activeCount >= maxVoices { _ = evictOldestActive(delaySamples: offsetInBuffer) }
        var slot = freeSlot()
        if slot < 0 {
            let evicted = evictOldestActive(delaySamples: offsetInBuffer)
            if evicted { slot = freeSlot() }
        }
        if slot < 0 {
            hardStopOldestFading()
            slot = freeSlot()
        }
        if slot < 0 {
            hardStopOldestActive()
            slot = freeSlot()
        }
        if slot < 0 { return false }

        let channels = min(max(sample.channels, 1), 2)
        let frameCount = sample.samples.count / channels
        guard frameCount > 0 else { return false }

        // Loop region in frames, clamped like the Android port. `hasLoop` distinguishes an actual
        // loop region from an isLooping voice that has none (those wrap the whole sample in render).
        var loopStart = 0
        var loopEnd = frameCount
        var hasLoop = false
        if isLooping && sample.loopEndFrame > sample.loopStartFrame {
            let clampedStart = min(max(sample.loopStartFrame, 0), frameCount - 1)
            let clampedEnd = min(max(sample.loopEndFrame, clampedStart + 1), frameCount)
            loopStart = clampedStart
            loopEnd = clampedEnd
            hasLoop = true
        }
        var position = max(startSampleFrame, 0)
        if hasLoop && position >= loopEnd {
            position = loopStart + ((position - loopStart) % (loopEnd - loopStart))
        }
        if !hasLoop && position >= frameCount { return false }

        samples[slot] = sample
        sampleChannels[slot] = channels
        sampleLoopStart[slot] = loopStart * channels
        sampleLoopEnd[slot] = loopEnd * channels
        samplePosition[slot] = position * channels
        startFrame[slot] = frame
        sequence[slot] = nextSequence
        nextSequence += 1
        endFrame[slot] = stopFrame
        looping[slot] = isLooping
        self.delayFrames[slot] = max(delayFrames, 0)
        group[slot] = groupId
        self.releaseFrames[slot] = max(releaseFrames, 1)
        self.releaseCurve[slot] = releaseCurve
        self.releaseAmount[slot] = releaseAmount
        fadeLeft[slot] = 0
        fadeTotal[slot] = 0
        fadeDelay[slot] = 0
        bufferOffset[slot] = offsetInBuffer
        active[slot] = true
        activeCount += 1
        if activeCount > peakVoices { peakVoices = activeCount }
        return true
    }

    /// Enforces a cue group before starting a new voice. With `limit` 0 every non-releasing voice
    /// in the group is stopped; otherwise the oldest are stopped until fewer than `limit` remain.
    func prepareGroup(groupId: Int, limit: Int, delaySamples: Int) {
        if groupId < 0 { return }
        while true {
            var count = 0
            var oldest = -1
            for index in 0..<capacity {
                guard active[index], group[index] == groupId else { continue }
                count += 1
                if oldest < 0 || sequence[index] < sequence[oldest] { oldest = index }
            }
            if count == 0 { return }
            if limit > 0 && count < limit { return }
            stopVoice(index: oldest, delaySamples: delaySamples)
        }
    }

    /// Starts release envelopes for voices whose scheduled stop frame falls inside this buffer.
    func updateEnds(bufferStartFrame: Int64, frames: Int) {
        let bufferEnd = bufferStartFrame + Int64(frames)
        for index in 0..<capacity {
            guard active[index] else { continue }
            let end = endFrame[index]
            if end < 0 || end >= bufferEnd || fadeTotal[index] != 0 { continue }
            let delay = Int(max(0, end - bufferStartFrame))
            beginFade(
                index: index,
                frames: releaseFrames[index],
                delaySamples: delay,
                curve: releaseCurve[index],
                amount: releaseAmount[index]
            )
        }
    }

    func stopAll() {
        for index in 0..<capacity {
            active[index] = false
            samples[index] = nil
            fadeLeft[index] = 0
            fadeTotal[index] = 0
            fadeDelay[index] = 0
            delayFrames[index] = 0
            group[index] = -1
            bufferOffset[index] = 0
        }
        activeCount = 0
    }

    /// Renders every active voice into `mix` (interleaved stereo float, already zeroed) and advances
    /// the pool state by `frames` output frames.
    func render(
        into mix: inout [Float],
        frames: Int,
        bufferStartFrame: Int64,
        volume: Float,
        voiceBaseGain: Float
    ) {
        guard frames > 0, mix.count >= frames * 2 else { return }
        let gain = voiceBaseGain * volume
        for index in 0..<capacity {
            guard active[index], let sample = samples[index] else { continue }
            let data = sample.samples
            let channels = sampleChannels[index]
            var position = samplePosition[index]
            var sampleIndex = min(max(bufferOffset[index], 0), frames)
            bufferOffset[index] = 0
            if delayFrames[index] > 0 {
                let skip = min(delayFrames[index], frames - sampleIndex)
                delayFrames[index] -= skip
                sampleIndex += skip
                if sampleIndex >= frames { continue }
            }
            let loopStart = sampleLoopStart[index]
            let loopEnd = sampleLoopEnd[index]
            while sampleIndex < frames {
                var envelope: Float = 1
                if fadeTotal[index] > 0 {
                    if fadeDelay[index] > 0 {
                        fadeDelay[index] -= 1
                    } else {
                        let denominator = max(fadeTotal[index] - 1, 1)
                        let elapsed = fadeTotal[index] - fadeLeft[index]
                        envelope = 1 - chartReleaseProgress(
                            type: fadeCurve[index],
                            control: Float(elapsed) / Float(denominator),
                            amount: fadeAmount[index]
                        )
                        fadeLeft[index] -= 1
                    }
                }
                let scale = gain * envelope / 32_768
                let left = Float(data[position])
                let right = channels == 2 ? Float(data[position + 1]) : left
                mix[sampleIndex * 2] += left * scale
                mix[sampleIndex * 2 + 1] += right * scale
                if fadeTotal[index] > 0 && fadeDelay[index] == 0 && fadeLeft[index] <= 0 {
                    deactivate(index)
                    break
                }
                position += channels
                if looping[index] {
                    if position >= loopEnd {
                        let span = max(loopEnd - loopStart, channels)
                        position = loopStart + ((position - loopStart) % span)
                    }
                } else if position >= data.count {
                    deactivate(index)
                    break
                }
                sampleIndex += 1
            }
            if active[index] { samplePosition[index] = position }
        }
    }

    // MARK: - Internals

    private func stopVoice(index: Int, delaySamples: Int) {
        guard active[index] else { return }
        if fadeTotal[index] != 0 { return }
        beginFade(
            index: index,
            frames: releaseFrames[index],
            delaySamples: delaySamples,
            curve: releaseCurve[index],
            amount: releaseAmount[index]
        )
    }

    private func beginFade(index: Int, frames: Int, delaySamples: Int, curve: Int, amount: Float) {
        guard active[index] else { return }
        if frames <= 0 {
            hardStop(index)
            return
        }
        fadeTotal[index] = frames
        fadeLeft[index] = frames
        fadeDelay[index] = max(delaySamples, 0)
        fadeCurve[index] = curve
        fadeAmount[index] = amount
        group[index] = -1
    }

    private func deactivate(_ index: Int) {
        guard active[index] else { return }
        active[index] = false
        samples[index] = nil
        fadeLeft[index] = 0
        fadeTotal[index] = 0
        fadeDelay[index] = 0
        delayFrames[index] = 0
        group[index] = -1
        bufferOffset[index] = 0
        activeCount -= 1
    }

    private func freeSlot() -> Int {
        for index in 0..<capacity where !active[index] { return index }
        return -1
    }

    @discardableResult
    private func evictOldestActive(delaySamples: Int = 0) -> Bool {
        var oldest = -1
        for index in 0..<capacity {
            guard active[index], fadeTotal[index] == 0 else { continue }
            if oldest < 0 || sequence[index] < sequence[oldest] { oldest = index }
        }
        if oldest < 0 { return false }
        beginFade(index: oldest, frames: evictFadeFrames, delaySamples: delaySamples, curve: 0, amount: 1)
        evictionCount += 1
        return true
    }

    private func hardStopOldestFading() {
        var oldest = -1
        for index in 0..<capacity {
            guard active[index], fadeTotal[index] != 0 else { continue }
            if oldest < 0 || sequence[index] < sequence[oldest] { oldest = index }
        }
        if oldest >= 0 {
            hardStopCount += 1
            deactivate(oldest)
        }
    }

    private func hardStopOldestActive() {
        var oldest = -1
        for index in 0..<capacity {
            guard active[index] else { continue }
            if oldest < 0 || sequence[index] < sequence[oldest] { oldest = index }
        }
        if oldest >= 0 {
            hardStopCount += 1
            deactivate(oldest)
        }
    }

    private func hardStop(_ index: Int) {
        hardStopCount += 1
        deactivate(index)
    }
}
