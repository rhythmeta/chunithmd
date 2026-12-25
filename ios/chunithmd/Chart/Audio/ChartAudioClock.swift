import Foundation

/// Extrapolates the audible music position from the render timestamps the audio graph reports —
/// port of Android `ChartAudioClock` (the same value type maimaid's iOS audio layer uses).
///
/// A timestamp pairs a music frame position with the host time at which that frame is presented.
/// Between samples the clock runs on the monotonic clock at the current playback speed. Small
/// discrepancies are corrected by nudging the clock rate (at most ±3 % of the playback speed, over
/// `convergenceSeconds`); a large discrepancy is treated as a discontinuity and snapped, which is
/// what a seek or a graph restart looks like.
///
/// The clock is a value type stored inside the engine's locked control snapshot, so the UI reads it
/// and the render callback updates it under the one control lock.
nonisolated struct ChartAudioClock: Sendable {
    static let minimumSpeed = 0.1
    static let maximumSpeed = 3.0

    let sampleRate: Int
    let convergenceSeconds: Double
    let maximumRelativeCorrection: Double
    let snapThresholdMs: Double

    private(set) var isPlaying = false
    private(set) var playbackSpeed: Double = 1.0

    private var anchorFrame = 0.0
    private var anchorNanos: Int64 = 0
    private var correction = 0.0
    private var seeded = false

    init(
        sampleRate: Int,
        convergenceSeconds: Double = 2.0,
        maximumRelativeCorrection: Double = 0.03,
        snapThresholdMs: Double = 50.0
    ) {
        self.sampleRate = sampleRate
        self.convergenceSeconds = convergenceSeconds
        self.maximumRelativeCorrection = maximumRelativeCorrection
        self.snapThresholdMs = snapThresholdMs
    }

    mutating func reset(frame: Double, nanoTime: Int64, playing: Bool) {
        anchorFrame = frame
        anchorNanos = nanoTime
        correction = 0.0
        isPlaying = playing
        seeded = true
    }

    mutating func setPlaying(_ playing: Bool, nanoTime: Int64) {
        guard isPlaying != playing else { return }
        anchorFrame = positionFrameAt(nanoTime)
        anchorNanos = nanoTime
        correction = 0.0
        isPlaying = playing
    }

    /// `newSpeed` is the effective music+SFX rate (settings speed * 1.5 boost), clamped to 0.1...3.
    mutating func setSpeed(_ newSpeed: Float, nanoTime: Int64) {
        let clamped = min(Self.maximumSpeed, max(Self.minimumSpeed, Double(newSpeed)))
        guard clamped != playbackSpeed else { return }
        anchorFrame = positionFrameAt(nanoTime)
        anchorNanos = nanoTime
        correction = 0.0
        playbackSpeed = clamped
    }

    func positionFrameAt(_ nanoTime: Int64) -> Double {
        guard seeded, isPlaying else { return anchorFrame }
        let elapsedSeconds = Double(nanoTime - anchorNanos) / 1_000_000_000.0
        return anchorFrame + elapsedSeconds * Double(sampleRate) * (playbackSpeed + correction)
    }

    mutating func onTimestamp(frame timestampFrame: Int64, nanoTime: Int64) {
        guard seeded else {
            reset(frame: Double(timestampFrame), nanoTime: nanoTime, playing: isPlaying)
            return
        }
        guard isPlaying else { return }
        let sampled = Double(timestampFrame)
        let projected = positionFrameAt(nanoTime)
        let errorFrames = sampled - projected
        let snapFrames = snapThresholdMs * Double(sampleRate) / 1000.0
        if errorFrames > snapFrames {
            // The audio is clearly ahead (e.g. after a flush): snap forward.
            anchorFrame = sampled
            anchorNanos = nanoTime
            correction = 0.0
            return
        }
        // Never snap backwards: right after a resume the framework still reports a playhead behind
        // the projected clock, and jumping back is exactly the visible jitter this clock exists to
        // avoid. A real backwards jump is delivered as an explicit reset instead.
        let errorSeconds = errorFrames / Double(sampleRate)
        let limit = maximumRelativeCorrection * playbackSpeed
        correction = min(limit, max(-limit, errorSeconds / convergenceSeconds))
        // Keep the visual clock continuous: continue from the projected position at the sampled
        // instant while the corrected rate converges over the next timestamp interval.
        anchorFrame = projected
        anchorNanos = nanoTime
    }
}
