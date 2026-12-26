import Foundation

nonisolated final class ChartMixerStats {
    var eventsDue = 0
    var eventsMixed = 0
    var eventsMuted = 0
    var eventsWithoutSamples = 0
    var maxVoices = 0
    var starvedBuffers = 0
}

/// The chart clock advances at playback speed. Output, SFX samples and releases run at 48 kHz.
nonisolated final class ChartMixer: @unchecked Sendable {
    private let voices = ChartVoicePool()
    private let bank: ChartSfxSampleBank
    private let sourceRatio: Double
    private var music: [Int16]
    private var mix: [Float]
    private var source: ChartPcmFrameSource?
    private var events: [ChartMixEvent] = []
    private var cursor = 0
    private var restoreLoopsOnly: Bool?
    private var position: Double = 0
    private(set) var speed: Double = 1
    var musicVolume: Float = 1
    var sfxVolume: Float = 1
    var sfxEnabled = true
    private var musicGain = Float.nan
    private var soundGain = Float.nan
    let stats = ChartMixerStats()

    init(sampleRate: Int, bank: ChartSfxSampleBank, maxFramesPerBuffer: Int) {
        self.bank = bank
        sourceRatio = Double(sampleRate) / 48_000
        music = [Int16](repeating: 0, count: (Int(ceil(Double(maxFramesPerBuffer) * sourceRatio * 3)) + 2) * 2)
        mix = [Float](repeating: 0, count: maxFramesPerBuffer * 2)
    }

    func setMusicSource(_ value: ChartPcmFrameSource?) { source = value }

    func setEvents(_ newEvents: [ChartMixEvent]) {
        events = newEvents
        restoreAtCurrentFrame()
    }

    func seekToFrame(_ frame: Int64) {
        position = Double(max(0, frame))
        voices.cut()
        restoreLoopsOnly = false
    }

    func setSpeed(_ value: Double) {
        let next = min(3, max(0.1, value))
        guard next != speed else { return }
        speed = next
        voices.cut()
        restoreLoopsOnly = true
    }

    var hasTail: Bool { voices.count > 0 }

    func pause() {
        voices.cut()
        restoreLoopsOnly = nil
    }

    func renderTail(into out: inout [Float], frames: Int) {
        for i in 0..<(frames * 2) { out[i] = 0 }
        voices.render(into: &out, frames: frames)
        for i in 0..<(frames * 2) {
            out[i] = sfxEnabled ? min(1, max(-1, out[i] * soundGain / 32_768)) : 0
        }
    }

    func restoreAtCurrentFrame() {
        voices.clear()
        restoreLoopsOnly = false
    }

    private func anchor(loopsOnly: Bool) {
        cursor = 0
        while cursor < events.count && Double(events[cursor].frame) < position {
            let event = events[cursor]
            cursor += 1
            if event.stopFrame >= 0 && Double(event.stopFrame) <= position { continue }
            let offset = (Double(event.frame) - position) / speed
            if !event.looping && (loopsOnly || offset < -2400) { continue }
            start(event, offset: offset)
        }
    }

    private func start(_ event: ChartMixEvent, offset: Double) {
        guard let sample = bank.samples[event.sampleID] else {
            stats.eventsWithoutSamples += 1
            return
        }
        let stop = event.stopFrame < 0 ? Double.infinity : (Double(event.stopFrame) - position) / speed
        if voices.start(event, sample: sample, offset: offset, stop: stop) { stats.eventsMixed += 1 }
    }

    func render(into out: inout [Float], frames: Int) -> Int64 {
        if let restoreLoopsOnly { anchor(loopsOnly: restoreLoopsOnly) }
        restoreLoopsOnly = nil
        let first = Int64(position)
        for i in 0..<(frames * 2) { mix[i] = 0 }
        while cursor < events.count {
            let event = events[cursor]
            let offset = (Double(event.frame) - position) / speed
            if offset > Double(frames - 1) { break }
            cursor += 1
            stats.eventsDue += 1
            if !sfxEnabled { stats.eventsMuted += 1 }
            start(event, offset: offset)
        }
        stats.maxVoices = max(stats.maxVoices, voices.count)
        voices.render(into: &mix, frames: frames)
        let step = speed * sourceRatio
        let origin = position * sourceRatio
        let base = Int64(origin)
        let fraction = origin - Double(base)
        let needed = Int(fraction + Double(frames - 1) * step) + 2
        let read = source?.readFrames(startFrame: base, into: &music, outOffset: 0, frames: needed) ?? 0
        if read == 0 && source?.isComplete == false { stats.starvedBuffers += 1 }
        if musicGain.isNaN { musicGain = musicVolume }
        if soundGain.isNaN { soundGain = sfxVolume }
        for frame in 0..<frames {
            musicGain += (musicVolume - musicGain) * 0.0020811647
            soundGain += (sfxVolume - soundGain) * 0.0020811647
            let at = fraction + Double(frame) * step
            let index = Int(at)
            let weight = Float(at - Double(index))
            for channel in 0..<2 {
                let dest = frame * 2 + channel
                var value = sfxEnabled ? mix[dest] * soundGain : 0
                if index < read {
                    let a = Float(music[index * 2 + channel])
                    let b = index + 1 < read ? Float(music[index * 2 + channel + 2]) : a
                    value += (a + (b - a) * weight) * musicGain
                }
                out[dest] = min(1, max(-1, value / 32_768))
            }
        }
        position += Double(frames) * speed
        return first
    }

    func release() {
        voices.clear()
        source?.close()
        source = nil
    }
}
