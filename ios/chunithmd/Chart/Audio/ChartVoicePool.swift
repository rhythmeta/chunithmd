import Foundation

/// Web Audio interpolates 64 envelope points. Only the TAP echo uses a quadratic curve.
private nonisolated func releaseGain(_ progress: Float, curved: Bool) -> Float {
    let x = min(1, max(0, progress))
    if !curved { return 1 - x }
    let at = x * 63
    let i = min(62, Int(at))
    let a = Float(63 - i) / 63
    let b = Float(62 - i) / 63
    return a * a + (b * b - a * a) * (at - Float(i))
}

/// All channel, category and script stops are already resolved by the shared planner.
nonisolated final class ChartVoicePool {
    private struct Voice {
        var sample: ChartSfxSample
        var loop: Bool
        var position: Int
        var start: Int
        var fraction: Float
        var untilRelease: Double
        var release: Int
        var curved: Bool
    }

    private var voices: [Voice] = []
    var count: Int { voices.count }

    init() { voices.reserveCapacity(96) }

    func clear() { voices.removeAll(keepingCapacity: true) }

    func cut() {
        for i in voices.indices where voices[i].untilRelease > 0 {
            voices[i].untilRelease = 0
            voices[i].release = 480
            voices[i].curved = false
        }
    }

    func start(_ event: ChartMixEvent, sample: ChartSfxSample, offset: Double, stop: Double) -> Bool {
        let frames = sample.samples.count / sample.channels
        guard frames > 0 else { return false }
        let end = event.looping && sample.loopEndFrame > sample.loopStartFrame ? sample.loopEndFrame : frames
        let start = max(0, Int(ceil(offset)))
        let elapsed = Double(start) - offset
        var pos = Int(elapsed)
        let fraction = Float(elapsed - Double(pos))
        if pos >= end {
            guard event.looping else { return false }
            pos = sample.loopStartFrame + (pos - sample.loopStartFrame) % (end - sample.loopStartFrame)
        }
        voices.append(Voice(sample: sample, loop: event.looping, position: pos, start: start,
                            fraction: fraction, untilRelease: stop - Double(start), release: event.releaseFrames, curved: event.curved))
        return true
    }

    func render(into mix: inout [Float], frames: Int) {
        var kept = 0
        for i in voices.indices {
            var v = voices[i]
            let sample = v.sample
            let channels = sample.channels
            let end = v.loop && sample.loopEndFrame > sample.loopStartFrame
                ? sample.loopEndFrame : sample.samples.count / channels
            var frame = v.start
            while frame < frames && v.position < end && v.untilRelease > -Double(v.release) {
                let gain = v.untilRelease > 0 ? 1 : releaseGain(Float(-v.untilRelease) / Float(v.release), curved: v.curved)
                let index = v.position * channels
                let next = v.position + 1 < end ? index + channels : (v.loop ? sample.loopStartFrame * channels : index)
                let left = Float(sample.samples[index])
                let right = Float(sample.samples[index + channels - 1])
                mix[frame * 2] += (left + (Float(sample.samples[next]) - left) * v.fraction) * gain
                mix[frame * 2 + 1] += (right + (Float(sample.samples[next + channels - 1]) - right) * v.fraction) * gain
                v.untilRelease -= 1
                frame += 1
                v.position += 1
                if v.position == end && v.loop { v.position = sample.loopStartFrame }
            }
            if v.position == end || v.untilRelease <= -Double(v.release) { continue }
            v.start = 0
            voices[kept] = v
            kept += 1
        }
        voices.removeLast(voices.count - kept)
    }
}
