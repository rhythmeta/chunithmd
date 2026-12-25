import Foundation
import Shared

/// One judgment converted to mixer frames — port of Android `ChartMixEvent`.
///
/// `ends`, `delaysMs` and `kinds` are parallel:
/// - `ends[i]` -1 lets the cue play / release naturally; otherwise the cue is stopped at that
///   frame using its reference release envelope (looping cues keep wrapping during the release).
/// - `delaysMs[i]` is the reference combo delay (0/10/20/30 ms for chorded hold/slide/air loops).
nonisolated struct ChartMixEvent: Equatable, Sendable {
    let frame: Int64
    let kinds: [Int32]
    let ends: [Int64]
    let delaysMs: [Int32]

    init(frame: Int64, kinds: [Int32], ends: [Int64], delaysMs: [Int32]? = nil) {
        self.frame = frame
        self.kinds = kinds
        self.ends = ends
        self.delaysMs = delaysMs ?? [Int32](repeating: 0, count: kinds.count)
    }

    func hasLoopingVoice() -> Bool {
        for index in kinds.indices where index < ends.count {
            guard ends[index] >= 0 else { continue }
            if let kind = ChartSfxKind(rawValue: Int(kinds[index])), kind.looping { return true }
        }
        return false
    }
}

/// Builds the immutable, frame-addressed SFX list for the PCM mixer (port of Android
/// `ChartMixEvents`). The table, frame rounding and combo-delay logic are byte-for-byte the same.
nonisolated enum ChartMixEvents {
    /// Reference `SfxCombo.reset`: 30 ms.
    static let comboResetMs: Double = 30.0
    /// Reference cue 60 stops its two children after 50 ms.
    static let tapStopMs: Int64 = 50

    static func frameForMs(_ ms: Double, sampleRate: Int) -> Int64 {
        let frame = (ms * Double(sampleRate) / 1000.0).rounded()
        guard frame.isFinite else { return 0 }
        return max(0, Int64(frame))
    }

    static func build(chart: PreviewChart, sampleRate: Int) -> [ChartMixEvent] {
        var result: [ChartMixEvent] = []
        var comboState: [ChartSfxKind: (index: Int, startMs: Double)] = [:]
        let rate = Int64(sampleRate)

        func nextDelay(_ kind: ChartSfxKind, startMs: Double) -> Int32 {
            guard let table = kind.comboDelaysMs, !table.isEmpty else { return 0 }
            let previous = comboState[kind]
            // Reference pickComboTrack: variants cycle only while starts stay within 30 ms; a longer
            // gap restarts the pick at variant 0.
            let index: Int
            if previous == nil || startMs - previous!.startMs > comboResetMs {
                index = 0
            } else {
                index = (previous!.index + 1) % table.count
            }
            comboState[kind] = (index, startMs)
            return Int32(table[index])
        }

        for hit in chart.judgments {
            if hit.sustain { continue }
            let note = hit.note
            let startMs = Double(hit.point.ms)
            let startFrame = frameForMs(startMs, sampleRate: sampleRate)
            guard let lastPoint = note.points.last else { continue }
            let endFrame = frameForMs(Double(lastPoint.ms), sampleRate: sampleRate)
            var kinds: [Int32] = []
            var ends: [Int64] = []
            var delays: [Int32] = []
            kinds.reserveCapacity(4)
            ends.reserveCapacity(4)
            delays.reserveCapacity(4)

            func add(_ kind: ChartSfxKind, end: Int64 = -1) {
                kinds.append(Int32(kind.rawValue))
                ends.append(end)
                delays.append(nextDelay(kind, startMs: startMs))
            }

            // `NoteKind` is a Kotlin enum singleton: compare by identity (as documented for the
            // shared Swift API), never by swapping on it.
            let kind = note.kind
            if kind === NoteKind.mine {
                // Mines make no sound.
            } else if kind === NoteKind.air {
                if note.direction.hasPrefix("down") {
                    add(.airDown)
                } else {
                    add(.airUpA)
                    add(.airUpB)
                    add(.airUpC)
                }
            } else if kind === NoteKind.airhold || kind === NoteKind.airslide {
                if hit.head {
                    add(.airStart)
                    add(.airLoop, end: endFrame)
                } else {
                    add(.airHit)
                }
            } else if kind === NoteKind.crush {
                add(.crushA)
                add(.crushB)
            } else if kind === NoteKind.hold || kind === NoteKind.slide {
                if hit.head {
                    if note.ex { add(.ex) }
                    add(kind === NoteKind.hold ? .holdLoop : .slideLoop, end: endFrame)
                    add(.hit, end: endFrame)
                } else if hit.point === lastPoint {
                    add(.slideEndA)
                    add(.slideEndB)
                }
            } else if kind === NoteKind.tap || kind === NoteKind.flick {
                if note.ex { add(.ex) }
                // Reference cue 60 starts children 54 (pcm4) and 57 (pcm5) and stops both after
                // 50 ms; each child then runs its own 500 ms release envelope.
                let stop = startFrame + rate * tapStopMs / 1000
                add(.hit, end: stop)
                add(.hitEcho, end: stop)
                if kind === NoteKind.flick { add(.flick) }
            }

            if !kinds.isEmpty {
                result.append(ChartMixEvent(frame: startFrame, kinds: kinds, ends: ends, delaysMs: delays))
            }
        }
        return result
    }
}
