import Foundation
import Observation
import Shared

/// Swift mirror of the shared `PreviewSettings` value. The shared type owns validation, JSON
/// encoding and the chart-speed rule; this struct exists so SwiftUI bindings can mutate one field
/// at a time and so the rest of the preview code has a value-type snapshot to compare.
nonisolated struct ChartPreviewSettings: Equatable, Sendable {
    var speedRow: Int
    var rate: Float
    var rhythmSpeed: Float
    var keepSpeed: Bool
    var mirror: Bool
    var showJudge: Bool
    var showHitEffects: Bool
    var judgePosition: Int
    var divider: Int
    var wall: Int
    var music: Float
    var effects: Float
    var disableFullscreenGestures: Bool

    static let speedRowRange = 0...Int(ChartMotion.companion.LAST_ROW)

    init(
        speedRow: Int = Int(ChartMotion.companion.DEFAULT_ROW),
        rate: Float = 1,
        rhythmSpeed: Float = 1,
        keepSpeed: Bool = false,
        mirror: Bool = false,
        showJudge: Bool = true,
        showHitEffects: Bool = true,
        judgePosition: Int = 0,
        divider: Int = 2,
        wall: Int = 1,
        music: Float = 0.8,
        effects: Float = 0.6,
        disableFullscreenGestures: Bool = false
    ) {
        self.speedRow = speedRow
        self.rate = rate
        self.rhythmSpeed = rhythmSpeed
        self.keepSpeed = keepSpeed
        self.mirror = mirror
        self.showJudge = showJudge
        self.showHitEffects = showHitEffects
        self.judgePosition = judgePosition
        self.divider = divider
        self.wall = wall
        self.music = music
        self.effects = effects
        self.disableFullscreenGestures = disableFullscreenGestures
    }

    init(_ kmp: PreviewSettings) {
        speedRow = Int(kmp.speedRow)
        rate = kmp.rate
        rhythmSpeed = kmp.rhythmSpeed
        keepSpeed = kmp.keepSpeed
        mirror = kmp.mirror
        showJudge = kmp.showJudge
        showHitEffects = kmp.showHitEffects
        judgePosition = Int(kmp.judgePosition)
        divider = Int(kmp.divider)
        wall = Int(kmp.wall)
        music = kmp.music
        effects = kmp.effects
        disableFullscreenGestures = kmp.disableFullscreenGestures
    }

    /// Shared representation; clamps fields whose slider ranges forbid invalid values.
    var kmp: PreviewSettings {
        PreviewSettings(
            speedRow: Int32(speedRow.clamped(to: Self.speedRowRange)),
            rate: rate.clamped(to: 0.1...2),
            rhythmSpeed: rhythmSpeed.clamped(to: 0.5...2),
            keepSpeed: keepSpeed,
            mirror: mirror,
            showJudge: showJudge,
            showHitEffects: showHitEffects,
            judgePosition: Int32(judgePosition.clamped(to: 0...3)),
            divider: Int32(divider.clamped(to: 0...4)),
            wall: Int32(wall.clamped(to: 1...17)),
            music: music.clamped(to: 0...1),
            effects: effects.clamped(to: 0...1),
            disableFullscreenGestures: disableFullscreenGestures
        )
    }

    var encoded: String { kmp.encode() }

    static func decode(_ value: String?) -> ChartPreviewSettings {
        ChartPreviewSettings(PreviewSettings.companion.decode(value: value))
    }

    /// Chart speed scale relative to the playback rate; 1 while "keep chart speed" is off.
    func speedScale(actualRate: Float) -> Float {
        kmp.speedScale(actualRate: actualRate)
    }

    /// Speed row label shown in the settings panel (`1` … `10`, `SONIC`).
    static func speedLabel(_ row: Int) -> String {
        ChartMotion.companion.speedLabel(row: Int32(row.clamped(to: speedRowRange)))
    }
}

nonisolated extension Comparable {
    func clamped(to range: ClosedRange<Self>) -> Self {
        min(max(self, range.lowerBound), range.upperBound)
    }
}

/// Persists the one preview-settings JSON blob across launches, matching the Android
/// `chart-preview` SharedPreferences key. Shared logic owns the schema; this only stores text.
@MainActor @Observable
final class ChartPreviewSettingsStore {
    static let shared = ChartPreviewSettingsStore()
    private static let storageKey = "chart.preview.settings"

    private(set) var settings: ChartPreviewSettings

    private init() {
        settings = ChartPreviewSettings.decode(UserDefaults.standard.string(forKey: Self.storageKey))
    }

    func update(_ transform: (inout ChartPreviewSettings) -> Void) {
        var next = settings
        transform(&next)
        guard next != settings else { return }
        settings = next
        UserDefaults.standard.set(next.encoded, forKey: Self.storageKey)
    }
}
