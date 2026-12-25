import Foundation

/// A cue voice sample from the reference `chunithm-sfx` table — a direct port of Android
/// `ChartSfxKind`.
///
/// `rawValue` is the declaration order (the value stored in `ChartMixEvent.kinds`); `index` is the
/// CHUNPACK sample id (`<index>.flac`, bundled flat at the app bundle root and decoded into the
/// persistent 48 kHz stereo PCM16 cache).
///
/// The remaining properties mirror the reference cue program: the release envelope used when the
/// cue is stopped, the optional channel group that limits how many voices of the group may sound,
/// and the per-start delayed variants for chorded hold/slide/air loops (picked within a 30 ms reset
/// window, see `ChartMixEvents.build`).
nonisolated enum ChartSfxKind: Int, CaseIterable, Sendable {
    case ex
    case holdLoop
    case slideLoop
    case hit
    case hitEcho
    case airUpA
    case airUpB
    case airUpC
    case slideEndA
    case slideEndB
    case airStart
    case airLoop
    case airHit
    case flick
    case airDown
    case crushA
    case crushB

    /// CHUNPACK sample id (`2.flac` ... `17.flac`).
    var index: Int {
        switch self {
        case .ex: 2
        case .holdLoop, .slideLoop: 3
        case .hit: 4
        case .hitEcho: 5
        case .airUpA: 6
        case .airUpB: 7
        case .airUpC: 8
        case .slideEndA: 9
        case .slideEndB: 10
        case .airStart: 11
        case .airLoop: 12
        case .airHit: 13
        case .flick: 14
        case .airDown: 15
        case .crushA: 16
        case .crushB: 17
        }
    }

    var looping: Bool {
        switch self {
        case .holdLoop, .slideLoop, .airLoop: true
        default: false
        }
    }

    var releaseMs: Int {
        switch self {
        case .ex: 100
        case .holdLoop, .slideLoop, .hit, .hitEcho: 500
        case .airUpA, .airUpB, .airUpC: 500
        case .slideEndA, .slideEndB: 500
        case .airStart: 0
        case .airLoop: 350
        case .airHit: 0
        case .flick: 0
        case .airDown: 500
        case .crushA, .crushB: 15
        }
    }

    var releaseCurve: Int {
        switch self {
        case .hitEcho: 2
        default: 0
        }
    }

    var releaseAmount: Float { 1 }

    /// Channel group id, or -1 when the cue has no group limit.
    var group: Int {
        switch self {
        case .ex: 2
        case .holdLoop, .slideLoop: -1
        case .hit: 6
        case .hitEcho: 9
        case .airUpA, .airUpB, .airUpC: 10
        case .slideEndA, .slideEndB: 71
        case .airStart: 14
        case .airLoop: 15
        case .airHit: 19
        case .flick: 22
        case .airDown: 48
        case .crushA, .crushB: 55
        }
    }

    /// 0 means "stop every existing voice in `group` before starting this cue".
    var groupLimit: Int {
        switch self {
        case .airLoop: 4
        default: 0
        }
    }

    /// Delayed variants for chorded loops; nil (and `nextDelay` returns 0) for every other cue.
    var comboDelaysMs: [Int]? {
        switch self {
        case .holdLoop, .slideLoop, .airLoop: [0, 10, 20, 30]
        default: nil
        }
    }
}
