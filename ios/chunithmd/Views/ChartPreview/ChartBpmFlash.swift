import SwiftUI

/// Port of the Android `BpmChangeFlash` (itself a port of the reference engine's flash).
///
/// While the chart plays, a BPM rise flashes the readout red and a drop flashes it green, and both
/// fade back into the readout's own colour within half a second, so a tempo change is noticeable
/// without a persistent banner. The fade target is supplied by the caller because the rhythm lane
/// follows the theme (black text in light mode, white in dark mode).
///
/// The state machine is time-injected: every call takes `nowMs`, so it can be driven with a
/// synthetic clock in tests. Blending happens on straight sRGB channels with the same rounding as
/// the Kotlin implementation (`roundToInt`, clamped to `0...255`).
nonisolated final class ChartBpmFlash {
    /// Total flash length. Once this much time has elapsed the readout keeps its base colour.
    static let fadeDurationMs: Double = 500
    /// How long the pure flash colour is held before the fade begins.
    static let instantMs: Double = 50

    /// Monotonic clock in milliseconds, the counterpart of Android `SystemClock.uptimeMillis()`.
    static func nowMs() -> Double {
        ProcessInfo.processInfo.systemUptime * 1000
    }

    /// Last tempo the readout showed, or nil before the first observation / after `reset()`.
    private var lastBpm: Double?
    /// Time of the last observed tempo change, in `nowMs` units.
    private var changedAtMs: Double = 0
    /// `0` = no flash, `1` = tempo rise (red -> base), `-1` = tempo drop (green -> base).
    private var direction = 0

    init() {}

    /// Forgets the previous tempo, e.g. after switching to another chart.
    func reset() {
        lastBpm = nil
        changedAtMs = 0
        direction = 0
    }

    /// Returns the colour to draw `currentBpm` with, or `nil` when the readout should keep
    /// `baseColor` unchanged.
    ///
    /// - Parameters:
    ///   - currentBpm: Tempo at the current chart position.
    ///   - isPlaying: Flashes only while playing; while paused the last tempo is tracked and any
    ///     flash is cleared.
    ///   - baseColor: The readout's own colour, the target of the fade.
    ///   - nowMs: Monotonic time in milliseconds; injectable for tests.
    func colorFor(
        currentBpm: Double,
        isPlaying: Bool,
        baseColor: ChartRGBAColor,
        nowMs: Double = ChartBpmFlash.nowMs()
    ) -> ChartRGBAColor? {
        guard isPlaying else {
            direction = 0
            lastBpm = currentBpm
            return nil
        }
        guard let previousBpm = lastBpm else {
            lastBpm = currentBpm
            return nil
        }
        if currentBpm != previousBpm {
            changedAtMs = nowMs
            direction = currentBpm > previousBpm ? 1 : -1
            lastBpm = currentBpm
        }
        guard direction != 0 else { return nil }
        let elapsed = nowMs - changedAtMs
        guard elapsed < Self.fadeDurationMs else { return nil }
        return Self.blendedColor(direction: direction, elapsedMs: elapsed, baseColor: baseColor)
    }

    /// Convenience overload for concrete SwiftUI colours. Dynamic colours such as `.primary` are
    /// resolved in the light appearance here; the rhythm lane passes explicit components instead.
    func colorFor(
        currentBpm: Double,
        isPlaying: Bool,
        baseColor: Color,
        nowMs: Double = ChartBpmFlash.nowMs()
    ) -> Color? {
        colorFor(
            currentBpm: currentBpm,
            isPlaying: isPlaying,
            baseColor: ChartRGBAColor(baseColor),
            nowMs: nowMs
        )?.color
    }

    /// Pure blend shared by the state machine: the flash colour holds for `instantMs`, then fades
    /// linearly into `baseColor` over the remaining time. Returns nil when `direction` is 0.
    ///
    /// Rise: red -> base. Drop: green -> base. The blue channel is always blended from zero, and
    /// the result keeps the base colour's alpha.
    static func blendedColor(
        direction: Int,
        elapsedMs: Double,
        baseColor: ChartRGBAColor
    ) -> ChartRGBAColor? {
        guard direction != 0 else { return nil }
        let fade = min(max((elapsedMs - instantMs) / (fadeDurationMs - instantMs), 0), 1)
        let flashRed: Double = direction > 0 ? 255 : 0
        let flashGreen: Double = direction > 0 ? 0 : 255
        let red = blend(from: flashRed, to: baseColor.red * 255, amount: fade)
        let green = blend(from: flashGreen, to: baseColor.green * 255, amount: fade)
        let blue = blend(from: 0, to: baseColor.blue * 255, amount: fade)
        return ChartRGBAColor(
            red: red / 255,
            green: green / 255,
            blue: blue / 255,
            alpha: baseColor.alpha
        )
    }

    /// Kotlin `blend`: `(from + (to - from) * amount).roundToInt().coerceIn(0, 255)`.
    private static func blend(from: Double, to: Double, amount: Double) -> Double {
        min(max((from + (to - from) * amount).rounded(), 0), 255)
    }
}
