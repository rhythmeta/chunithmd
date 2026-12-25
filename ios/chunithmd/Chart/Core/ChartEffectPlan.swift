import Foundation
import Shared

/// World-space height of an airborne note/effect at a CHUNITHM height value.
nonisolated func chartAirHeight(_ height: Float) -> Float {
    (height - 1) * 3.8934999 + 0.14999962
}

/// Builds the hit-effect schedule once, in judgment order, so seeks and continuous playback admit
/// the same effects. This is a line-for-line port of the Android `ChartEffectPlan`: resource
/// order, group capacities and cooldowns match the reference player layers.
nonisolated final class ChartEffectPlan {
    final class Event {
        let hit: ChartJudgment
        let scale: Float
        let lift: Float
        let depth: Float
        var end: Int
        var start: Int { Int(hit.step) }

        init(hit: ChartJudgment, scale: Float, lift: Float, depth: Float, end: Int) {
            self.hit = hit
            self.scale = scale
            self.lift = lift
            self.depth = depth
            self.end = end
        }
    }

    /// Resource order within reference player layers 30, 33 and 34. Slide keep (44) follows 22.
    let foreground: [Int] = [
        45, 60, 2, 3, 4, 5, 6, 7, 8, 48, 23, 24, 25, 26, 27, 28,
        29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 22,
    ]

    private(set) var events: [[Event]] = Array(repeating: [], count: 61)

    private enum Group: CaseIterable {
        case burst, reaction, text, section, beam, local, curtain

        var capacity: Int {
            switch self {
            case .burst, .reaction, .text: 24
            case .section, .beam, .local: 16
            case .curtain: 4
            }
        }
    }

    init(chart: PreviewChart) {
        var active: [Group: [Event]] = [:]
        for group in Group.allCases { active[group] = [] }
        let curtains = ["up", "down", "center", "rcircle", "lcircle", "rside", "lside", "both"]
        let windows: [Int] = [2, 4, 6, 8, 2, 12, 2, 16, 2, 2, 2, 2, 2, 2, 2, 32]
        var deadlines = [Int](repeating: 0, count: 32)
        var nextCurtain = 0
        let widths = [1, 2, 3, 4, 6, 8, 16]

        for hit in chart.judgments {
            let note = hit.note
            let point = hit.point
            let width = point.right - point.left
            let step = Int(hit.step)
            let bucket = widths.firstIndex(where: { width <= Float($0) }) ?? (widths.count - 1)

            func emit(_ group: Group, _ id: Int, scale: Float = 1, lift: Float = 0, depth: Float = 0) {
                var live = active[group] ?? []
                live.removeAll { $0.end < step }
                if live.count == group.capacity {
                    if live.first?.start == step {
                        active[group] = live
                        return
                    }
                    live.removeFirst().end = step
                }
                let frames: Int
                switch id {
                case 2...8, 14...21: frames = 30
                case 22: frames = 40
                case 45, 60: frames = 45
                case 48: frames = 25
                default: frames = 60
                }
                let event = Event(hit: hit, scale: scale, lift: lift, depth: depth, end: step + 2 * frames + 1)
                live.append(event)
                active[group] = live
                events[id].append(event)
            }

            let kind = note.kind
            if kind === NoteKind.airhold || kind === NoteKind.airslide {
                let slide = kind === NoteKind.airslide
                if hit.head || hit.sustain {
                    if slide && hit.head {
                        emit(.burst, 29 + bucket, scale: width / Float(widths[bucket]))
                        emit(.text, 26, depth: -10)
                    } else if slide {
                        emit(.text, 25, depth: -40)
                    }
                    continue
                }
                let y = slide ? chartAirHeight(point.height) : 15.724
                emit(.section, 8 - bucket, lift: y)
                emit(.beam, 48, lift: -15.574)
                if slide {
                    let tail = point == note.points.last
                    emit(.burst, tail ? 45 : 23, lift: y)
                    // The packed AIR label already has a -30 depth offset.
                    emit(.text, 26, depth: tail ? 30 : -10)
                }
            } else if kind === NoteKind.air {
                emit(.burst, (note.direction.hasPrefix("down") ? 36 : 29) + bucket,
                     scale: width / Float(widths[bucket]))
                emit(.text, 26)
            } else if kind === NoteKind.flick {
                emit(.burst, 27)
                emit(.reaction, 28)
                emit(.text, 25)
            } else if kind === NoteKind.crush {
                let y = chartAirHeight(point.height)
                emit(.burst, 60, lift: y)
                emit(.text, 25, lift: y)
            } else {
                if hit.head { emit(.reaction, 24) }
                emit(.text, 25, depth: kind === NoteKind.mine ? -40 : 0)
                if !hit.head || !note.ex {
                    emit(.burst, 23)
                    continue
                }
                guard let direction = curtains.firstIndex(of: note.direction) else { continue }
                // The global curtain has a seven-frame cooldown. The local glow
                // independently reserves half-lanes for one frame (two steps).
                if step >= nextCurtain {
                    emit(.curtain, 14 + direction)
                    nextCurtain = step + 14
                }
                if point.left < 0 || point.right > 16 { continue }
                let half = windows[Int(width) - 1] / 2
                let center = Int(point.left + point.right)
                let low = max(center - half, 0)
                let high = min(center + half - 1, 31)
                if (low < high) && (low..<high).contains(where: { deadlines[$0] > step }) { continue }
                if low <= high {
                    for lane in low...high { deadlines[lane] = step + 2 }
                }
                emit(.local, 22)
            }
        }
    }

    /// Enumerates the active events of one effect resource at a judgment step.
    func forEachActive(id: Int, step: Int, _ draw: (Event) -> Void) {
        guard id >= 0, id < events.count else { return }
        let list = events[id]
        var low = 0
        var high = list.count
        while low < high {
            let mid = (low + high) >> 1
            if list[mid].start < step - 120 { low = mid + 1 } else { high = mid }
        }
        if low >= list.count { return }
        for index in low..<list.count {
            let event = list[index]
            if event.start > step { break }
            if step < event.end { draw(event) }
        }
    }
}
