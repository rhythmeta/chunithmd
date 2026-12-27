import CoreGraphics
import Foundation
import Metal
import QuartzCore
import Shared

// Metal stage renderer. Ports the Android ChartRenderer orchestration (layer ordering, field,
// dividers, note pieces, effects, hideAt thresholds) and replays a per-frame triangle stream
// through two pipelines (source-over and additive) compiled at runtime from the shader source.

nonisolated enum ChartRenderConstants {
    /// World depth for each of the seventeen wall positions.
    static let wallDepths: [Float] = [
        -460, -437, -414, -391, -368, -345, -322, -299,
        -276, -253, -230, -207, -179.4, -151.8, -110.4, -64.4, -55.2,
    ]

    /// CRUSH colour ramps index the ladder band's V coordinate.
    static let ladderRows: [String: Float] = {
        let names = [
            "default", "red", "orange", "yellow", "lime", "green", "aqua", "cyan",
            "darkgreen", "blue", "purple", "violet", "pink", "gray", "black",
        ]
        let bits: [UInt32] = [
            1042281188, 1064829767, 1063779513, 1062730937, 1061682361,
            1060633785, 1059585209, 1058538311, 1057488057, 1055917710,
            1053817202, 1051723406, 1049622898, 1036026640, 1023275968,
        ]
        var rows: [String: Float] = [:]
        for (index, name) in names.enumerated() where index < bits.count {
            rows[name] = Float(bitPattern: bits[index])
        }
        return rows
    }()

    static let mineClockUpper = 49
    static let judgeLift: Float = -65
    static let farLift: Float = -550
}

/// One note marker or ribbon segment placed in the painter's-order layer stack.
nonisolated final class ChartNotePiece {
    let note: ChartNote
    let points: [ChartPoint]
    let index: Int
    let ribbon: Bool
    let layer: Int
    let startV: Float
    let endV: Float
    let alternate: Bool
    let point: ChartPoint
    let through: Bool
    let hideAt: Int
    let order: Int

    init(
        note: ChartNote, points: [ChartPoint], point: ChartPoint, index: Int, ribbon: Bool, layer: Int,
        startV: Float, endV: Float, alternate: Bool, order: Int
    ) {
        self.note = note
        self.points = points
        self.point = point
        self.index = index
        self.ribbon = ribbon
        self.layer = layer
        self.startV = startV
        self.endV = endV
        self.alternate = alternate
        self.order = order
        let kind = note.kind
        let through = ribbon && (kind === NoteKind.airslide || kind === NoteKind.crush)
        self.through = through
        let ms = through ? (points.last?.ms ?? point.ms) : point.ms
        hideAt = Int(ChartClock.shared.judgmentStep(kind: kind, ms: ms, head: index == 0, sustain: false))
    }
}

nonisolated final class ChartNoteLayer {
    let items: [ChartNotePiece]
    let longest: Float

    init(pieces: [ChartNotePiece]) {
        // Simultaneous HOLD caps overlap from right to left before mirroring. Ties keep
        // insertion order (Kotlin's sortedWith is stable).
        let sorted = pieces.sorted { a, b in
            if a.point.ms != b.point.ms { return a.point.ms > b.point.ms }
            let aLeft: Float = (!a.ribbon && a.note.kind === NoteKind.hold) ? a.point.left : 0
            let bLeft: Float = (!b.ribbon && b.note.kind === NoteKind.hold) ? b.point.left : 0
            if aLeft != bLeft { return aLeft > bLeft }
            return a.order < b.order
        }
        items = sorted
        var longest: Float = 0
        for piece in sorted {
            let value: Float
            let points = piece.points
            if piece.ribbon && piece.note.kind === NoteKind.airhold {
                value = piece.point.ms - (points.first?.ms ?? piece.point.ms)
            } else if piece.ribbon {
                let previous = piece.index - 1
                value = piece.point.ms - (previous >= 0 && previous < points.count ? points[previous].ms : piece.point.ms)
            } else {
                value = 0
            }
            if value > longest { longest = value }
        }
        self.longest = longest
    }

    /// First piece whose start time can enter the viewport.
    func firstCandidate(limit: Float) -> Int {
        var low = 0
        var high = items.count
        while low < high {
            let mid = (low + high) >> 1
            if items[mid].point.ms > limit + longest {
                low = mid + 1
            } else {
                high = mid
            }
        }
        return low
    }
}

/// Per-chart scene state (layers, motion evaluator, effect plan) for a fixed viewport size.
nonisolated final class ChartStageRenderer {
    let chart: PreviewChart
    let art: ChartArt
    let camera: ChartCamera
    let builder: ChartFrameBuilder
    let meshes: ChartMeshes
    let effects: ChartEffectsRenderer
    let motion: ChartMotion
    let layers: [ChartNoteLayer]
    let bars: [Float]
    let width: Float
    let height: Float

    init(chart: PreviewChart, art: ChartArt, width: Float, height: Float) {
        self.chart = chart
        self.art = art
        self.width = width
        self.height = height
        let camera = ChartCamera(width: width, height: height)
        self.camera = camera
        let builder = ChartFrameBuilder(camera: camera)
        self.builder = builder
        let motion = chart.motion()
        self.motion = motion
        bars = chart.bars.map { $0.floatValue }
        meshes = ChartMeshes(art: art, builder: builder)
        effects = ChartEffectsRenderer(art: art.hit, builder: builder, chart: chart)
        layers = ChartStageRenderer.buildLayers(chart: chart)
    }

    private struct ExHeadKey: Hashable {
        let tick: Int32
        let left: Float
        let right: Float
    }

    private static func buildLayers(chart: PreviewChart) -> [ChartNoteLayer] {
        var pieces: [ChartNotePiece] = []
        var order = 0
        var exHeads = Set<ExHeadKey>()

        for note in chart.notes {
            let kind = note.kind
            // Bridge the KMP list once and share the immutable array across pieces.
            let points = note.points

            func add(
                _ index: Int, _ point: ChartPoint, ribbon: Bool, layer: Int,
                startV: Float = 0, endV: Float = 1, alternate: Bool = false
            ) {
                pieces.append(
                    ChartNotePiece(
                        note: note, points: points, point: point, index: index, ribbon: ribbon, layer: layer,
                        startV: startV, endV: endV, alternate: alternate, order: order
                    )
                )
                order += 1
            }

            if kind === NoteKind.crush {
                for (index, sample) in note.samples.enumerated() {
                    add(index, sample, ribbon: false, layer: 31)
                }
                if note.color == "none" { continue }
            }
            var chainStart = 0
            var chainEnd = 0
            for (index, point) in points.enumerated() {
                if kind === NoteKind.airhold {
                    // One continuous body; intermediate AHD points only add element markers.
                    if index == points.count - 1 {
                        add(index, point, ribbon: true, layer: 31)
                    }
                } else if index > 0 {
                    let layer: Int
                    if kind === NoteKind.hold {
                        layer = 15
                    } else if kind === NoteKind.slide {
                        layer = 16
                    } else {
                        layer = 30
                    }
                    if index > chainEnd {
                        chainStart = chainEnd
                        repeat { chainEnd += 1 } while chainEnd < points.count - 1 && !points[chainEnd].visible
                    }
                    let base = points[chainStart].ms
                    let span = max(points[chainEnd].ms - base, 0.00001)
                    let from = (points[index - 1].ms - base) / span
                    let to = (point.ms - base) / span
                    if kind === NoteKind.airslide {
                        add(index, point, ribbon: true, layer: 28, startV: from, endV: to)
                    }
                    add(index, point, ribbon: true, layer: layer, startV: from, endV: to)
                }
                let last = index == points.count - 1
                // Even a final SLC/SXC closes the slide and draws its joint.
                if !point.visible && !(last && kind === NoteKind.slide) { continue }
                if kind === NoteKind.crush { continue }
                let head = index == 0
                var alternate = false
                if head && note.ex {
                    alternate = !exHeads.insert(ExHeadKey(tick: point.tick, left: point.left, right: point.right)).inserted
                }
                let layer: Int
                if alternate {
                    layer = 23
                } else if head && note.ex {
                    layer = 25
                } else if kind === NoteKind.tap {
                    layer = 23
                } else if kind === NoteKind.flick {
                    layer = 24
                } else if kind === NoteKind.mine {
                    layer = 27
                } else if kind === NoteKind.air {
                    layer = 30
                } else if kind === NoteKind.airhold || kind === NoteKind.airslide {
                    if !head { add(index, point, ribbon: false, layer: 28) } // ring and shadow
                    layer = head ? 30 : 31
                } else if head {
                    layer = 20
                } else if last && note.attachedAir {
                    layer = 19
                } else if kind === NoteKind.hold || note.ncl {
                    layer = 17
                } else {
                    layer = 18
                }
                add(index, point, ribbon: false, layer: layer, alternate: alternate)
            }
        }

        let grouped = Dictionary(grouping: pieces) { $0.layer }
        return grouped.keys.sorted().compactMap { key in
            guard let group = grouped[key], !group.isEmpty else { return nil }
            return ChartNoteLayer(pieces: group)
        }
    }

    /// Builds one frame's vertex stream and ordered draw commands.
    func buildFrame(now: Float, settings: ChartPreviewSettings, scale: Float) {
        let mirror = settings.mirror
        let speedRow = min(max(settings.speedRow, 0), Int(ChartMotion.companion.LAST_ROW))
        effects.showJudge = settings.showJudge
        effects.judgePosition = min(max(settings.judgePosition, 0), 3)
        let step = Int(ChartClock.shared.stepAt(ms: now))
        motion.seek(ms: now, row: Int32(speedRow), scale: scale)
        let msPerStep: Float = 1000 / 120
        let frameValue: Float = 216000 + chart.distanceAt(ms: Float(step) * msPerStep) * 0.06
        meshes.frame = frameValue

        builder.reset(mirror: mirror)
        builder.addStageQuad()

        let limit = now + motion.lookAheadMs()
        let wallIndex = min(max(settings.wall, 1), ChartRenderConstants.wallDepths.count) - 1
        let wallZ = ChartRenderConstants.wallDepths[wallIndex]
        drawField(now: now, limit: limit, settings: settings, wallZ: wallZ)

        if settings.showHitEffects {
            effects.curtains(step: step, mirror: mirror)
        }

        let behind = now - motion.lookBehindMs()
        for layer in layers {
            let items = layer.items
            var index = layer.firstCandidate(limit: limit)
            while index < items.count {
                let piece = items[index]
                index += 1
                if piece.point.ms < behind { break }
                if step >= piece.hideAt { continue }
                if piece.ribbon {
                    if piece.note.kind === NoteKind.airhold {
                        airHold(piece: piece, step: step, wallZ: wallZ)
                    } else {
                        ribbon(piece: piece, now: now, wallZ: wallZ)
                    }
                } else {
                    let z = motion.depth(point: piece.point, kind: piece.note.kind)
                    if z >= wallZ && z <= 40 { marker(piece: piece, z: z, step: step) }
                }
            }
        }

        effects.foreground(step: step, mirror: mirror, showHitEffects: settings.showHitEffects)
        builder.flush()
    }

    private func drawField(now: Float, limit: Float, settings: ChartPreviewSettings, wallZ: Float) {
        drawDividers(row: settings.divider, wallZ: wallZ)
        meshes.draw(id: ChartArt.wall, center: 0, z: wallZ, width: 1, lift: 0, depthScale: 0)
        for i in Int(chart.firstBarAfter(ms: now))..<bars.count {
            let ms = bars[i]
            if ms > limit { break }
            let z = motion.barDepth(ms: ms)
            if z < wallZ || z > 40 { continue }
            meshes.draw(
                id: ChartArt.bar, center: 0, z: z, width: 1,
                lift: 0.03, depthScale: camera.barScale(z), heightScale: 1
            )
        }
        meshes.draw(id: ChartArt.goal, center: 0, z: ChartRenderConstants.judgeLift, width: 4)
    }

    /// A divider texture can shrink below one pixel and vanish between samples. Project the lane
    /// boundaries directly and keep a screen-space width floor.
    private func drawDividers(row: Int, wallZ: Float) {
        if row <= 0 { return }
        let clamped = min(row, 4)
        let divisions = 1 << clamped
        let alpha: Float = divisions == 16 ? 112.0 / 255.0 : 150.0 / 255.0
        let strokeWidth = max(height / 600, 1.2)
        for i in 0...divisions {
            let lane = Float(i) * 16 / Float(divisions)
            let worldX = camera.worldX(lane)
            let top = builder.project(worldX: worldX, z: wallZ)
            let bottom = builder.project(worldX: worldX, z: 0)
            builder.addLine(
                x1: top.x, y1: top.y, x2: bottom.x, y2: bottom.y,
                width: strokeWidth, alpha: alpha
            )
        }
    }

    private func lift(kind: NoteKind, p: ChartPoint) -> Float {
        if kind === NoteKind.airhold { return 15.724 }
        if kind === NoteKind.airslide || kind === NoteKind.crush { return chartAirHeight(p.height) }
        return 0
    }

    private func ringScale(height: Float) -> Float {
        let clamped = min(max(height, 0), 15.574)
        return 0.65 + (1 - clamped * 0.06420958) * 0.100000024
    }

    @inline(__always)
    private func lerp(_ a: Float, _ b: Float, _ t: Float) -> Float {
        a + (b - a) * t
    }

    private func airHold(piece: ChartNotePiece, step: Int, wallZ: Float) {
        let points = piece.points
        guard let head = points.first else { return }
        let judge = ChartRenderConstants.judgeLift
        let kind = piece.note.kind
        let held = step >= Int(ChartClock.shared.judgmentStep(kind: kind, ms: head.ms, head: true, sustain: false))
        // Like airHoldFrame, include both ends even after the head has passed the line.
        var near = motion.depth(point: head, kind: kind)
        var far = near
        if points.count > 1 {
            for i in 1..<points.count {
                let point = points[i]
                if i != points.count - 1
                    && (!point.visible || step >= Int(ChartClock.shared.judgmentStep(kind: kind, ms: point.ms, head: false, sustain: false))) {
                    continue
                }
                let z = motion.depth(point: point, kind: kind)
                near = max(near, z)
                far = min(far, z)
            }
        }
        if held {
            near = max(near, judge)
            far = min(far, judge)
        }
        if near <= wallZ || far >= 50 || near <= far { return }
        let center = camera.worldX((head.left + head.right) * 0.5) + 0.0001
        meshes.airHold(
            center: center, width: head.right - head.left,
            near: near, far: far, wallZ: wallZ, held: held
        )
    }

    private func ribbon(piece: ChartNotePiece, now: Float, wallZ: Float) {
        let note = piece.note
        let points = piece.points
        guard piece.index >= 1, piece.index < points.count else { return }
        let a = points[piece.index - 1]
        let b = piece.point
        let kind = note.kind
        let judge = ChartRenderConstants.judgeLift
        // Clip in world space, before the perspective divide. During a hold the near end
        // follows the judgement line as the current lane span changes.
        let active = !piece.through && now > a.ms
        let start = active ? judge : motion.depth(point: a, kind: kind)
        let end = motion.depth(point: b, kind: kind)
        if kind === NoteKind.airslide && now > a.ms && now < b.ms {
            let cut = (now - a.ms) / (b.ms - a.ms)
            ribbonPart(piece, now, wallZ, start, judge, 0, cut)
            ribbonPart(piece, now, wallZ, judge, end, cut, 1)
            return
        }
        let t: Float = (active && b.ms > a.ms) ? (now - a.ms) / (b.ms - a.ms) : 0
        ribbonPart(piece, now, wallZ, start, end, t, 1)
    }

    private func ribbonPart(_ piece: ChartNotePiece, _ now: Float, _ wallZ: Float,
                            _ start: Float, _ end: Float, _ t: Float, _ through: Float) {
        if max(start, end) < wallZ || min(start, end) > 50 { return }
        let note = piece.note
        let points = piece.points
        let a = points[piece.index - 1]
        let b = piece.point
        let kind = note.kind
        var z0 = min(max(start, wallZ), 50)
        var z1 = min(max(end, wallZ), 50)
        var u: Float = (start == z0) ? t : lerp(t, through, (z0 - start) / (end - start))
        var v: Float = (end == z1) ? through : lerp(t, through, (z1 - start) / (end - start))
        var h: Float = piece.through
            ? (lerp(a.height, b.height, u) - 1) * 3.8934999
            : lift(kind: kind, p: a)
        var h2: Float = piece.through
            ? (lerp(a.height, b.height, v) - 1) * 3.8934999
            : lift(kind: kind, p: b)
        // The depth window alone cannot clip tall AIR paths. Intersect the camera
        // near plane (W = 1) before dividing, keeping the ground shadow independent.
        if piece.through && piece.layer != 28 {
            let w0 = camera.w(z0, lift: h)
            let w1 = camera.w(z1, lift: h2)
            if w0 < 1 && w1 < 1 { return }
            if w0 < 1 || w1 < 1 {
                let fraction = (1 - w0) / (w1 - w0)
                let cut = lerp(u, v, fraction)
                let depth = lerp(z0, z1, fraction)
                let height = lerp(h, h2, fraction)
                if w0 < 1 {
                    u = cut
                    z0 = depth
                    h = height
                } else {
                    v = cut
                    z1 = depth
                    h2 = height
                }
            }
        }
        let l = camera.worldX(lerp(a.left, b.left, u))
        let r = camera.worldX(lerp(a.right, b.right, u))
        let l2 = camera.worldX(lerp(a.left, b.left, v))
        let r2 = camera.worldX(lerp(a.right, b.right, v))
        let nearV = lerp(piece.startV, piece.endV, u)
        let farV = lerp(piece.startV, piece.endV, v)

        if kind === NoteKind.airslide {
            let variant: Int
            if note.color == "green" {
                variant = 0
            } else if note.color == "pink" {
                variant = 1
            } else {
                variant = 2
            }
            let x = (l + r) * 0.5
            let x2 = (l2 + r2) * 0.5
            let half = (r - l) * 0.5
            let half2 = (r2 - l2) * 0.5
            let ground = half * ringScale(height: h)
            let ground2 = half2 * ringScale(height: h2)
            let head = points.first ?? a
            let origin = camera.worldX((head.left + head.right) * 0.5)
            func tex(_ edge: Float) -> Float { (edge - origin) * 0.325 + 0.5 }
            if piece.layer == 28 {
                meshes.band(
                    id: 10, l: x - ground, r: x + ground, z: z0, h: 0,
                    l2: x2 - ground2, r2: x2 + ground2, z2: z1, h2: 0,
                    alpha: 64, v: nearV, v2: farV,
                    uL: tex(l), uR: tex(r), uL2: tex(l2), uR2: tex(r2)
                )
                return
            }
            meshes.band(
                id: 2 + variant, l: x - half * 0.75, r: x + half * 0.75, z: z0, h: h,
                l2: x2 - half2 * 0.75, r2: x2 + half2 * 0.75, z2: z1, h2: h2,
                alpha: now >= head.ms ? 80 : 27, v: nearV, v2: farV,
                uL: tex(l), uR: tex(r), uL2: tex(l2), uR2: tex(r2)
            )
            meshes.band(
                id: 7 + variant, l: x - 1.96, r: x + 1.96, z: z0, h: h,
                l2: x2 - 1.96, r2: x2 + 1.96, z2: z1, h2: h2,
                alpha: 255, v: nearV, v2: farV
            )
            return
        }

        let x = (l + r) * 0.5
        let x2 = (l2 + r2) * 0.5
        func pulseGain() -> Float {
            guard now >= (points.first?.ms ?? 0) else { return 0 }
            let phase = (meshes.frame * 0.05).truncatingRemainder(dividingBy: 1)
            return 0.5 + 0.25 * sin(phase * 6.2831855)
        }
        if kind === NoteKind.hold {
            // Keep the original texture span when the head passes the judgment line.
            func body(_ alpha: Int) {
                meshes.band(
                    id: 0, l: l, r: r, z: z0, h: h, l2: l2, r2: r2, z2: z1, h2: h2,
                    alpha: alpha, v: 1 - nearV, v2: 1 - farV, additive: true
                )
            }
            body(255)
            let gain = pulseGain()
            if gain > 0 { body(Int(gain * 255)) }
        } else if kind === NoteKind.slide {
            meshes.slide(
                l: l, r: r, z: z0, l2: l2, r2: r2, z2: z1,
                v: nearV, v2: farV, gain: pulseGain(), ncl: note.ncl
            )
        } else if kind === NoteKind.crush {
            let row = ChartRenderConstants.ladderRows[note.color]
                ?? ChartRenderConstants.ladderRows["default"] ?? 0
            let half: Float = (note.color.isEmpty || note.color == "default") ? 1.96 : 0.98
            meshes.band(
                id: 5, l: x - half, r: x + half, z: z0, h: h,
                l2: x2 - half, r2: x2 + half, z2: z1, h2: h2,
                alpha: 255, v: row, v2: row
            )
        }
    }

    private func marker(piece: ChartNotePiece, z: Float, step: Int) {
        let note = piece.note
        let p = piece.point
        let kind = note.kind
        let head = piece.index == 0
        let center = camera.worldX((p.left + p.right) * 0.5)
        let width = p.right - p.left
        let tail = piece.index == piece.points.count - 1 && note.attachedAir
        let exFamily = piece.alternate ? 113 : 97
        let family: Int
        if kind === NoteKind.tap {
            family = note.ex ? exFamily : 81
        } else if kind === NoteKind.hold {
            if head {
                family = note.ex ? exFamily : 49
            } else if tail {
                family = 289
            } else {
                family = 65
            }
        } else if kind === NoteKind.slide {
            if head {
                family = note.ex ? exFamily : (note.ncl ? 49 : 17)
            } else if tail {
                family = 289
            } else if note.ncl {
                family = 65
            } else {
                family = 33
            }
        } else if kind === NoteKind.flick {
            family = 129
        } else if kind === NoteKind.mine {
            family = 145
        } else if kind === NoteKind.air {
            switch note.direction {
            case "upleft", "upright": family = 177
            case "down": family = 193
            case "downleft", "downright": family = 209
            default: family = 161
            }
        } else if kind === NoteKind.airhold {
            family = head ? 161 : 357
        } else if kind === NoteKind.airslide {
            family = head ? 161 : 357
        } else if kind === NoteKind.crush {
            family = head ? 407 : 389
        } else {
            family = 81
        }
        let mirrorSprite = note.direction == "upleft" || note.direction == "downright"
        let elevated = kind === NoteKind.airhold || kind === NoteKind.airslide
        let liftValue: Float = (head && elevated) ? 0 : lift(kind: kind, p: p)
        let slot = min(max(Int(width + 0.999), 1), 16) - 1
        if head && kind === NoteKind.airhold {
            meshes.draw(id: 306, center: center, z: z, width: 1)
        }
        if piece.layer == 28 {
            meshes.draw(
                id: 373 - slot, center: center, z: z, width: width,
                lift: liftValue, heightScale: liftValue / 15.724
            )
            return
        }
        let sy: Float = (head && kind === NoteKind.airslide) ? (p.height - 1) / 4 : 1
        // Reference mine motion: spawn at frame 1, +1 per 120 Hz step, wrapping at 49.
        var mineClock: Float? = nil
        if kind === NoteKind.mine {
            let lookAhead = motion.lookAheadMs()
            let spawnMs = max(p.ms - lookAhead, 0)
            let spawnStep = Int(ChartClock.shared.stepAt(ms: spawnMs))
            let upper = ChartRenderConstants.mineClockUpper
            let delta = step - spawnStep + 1
            let frame = ((delta % upper) + upper) % upper
            mineClock = Float(frame) - 0.5
        }
        meshes.draw(
            id: family - slot, center: center, z: z,
            width: mirrorSprite ? -width : width, lift: liftValue,
            depthScale: (elevated || kind === NoteKind.crush) ? 1 : 1.3,
            heightScale: sy, clockOverride: mineClock
        )
    }
}

/// Metal pipeline + texture cache + scene owner. Created and driven from the main thread only.
@MainActor
final class ChartMetalRenderer {
    private struct Uniforms {
        var flags: Int32
        var halfWidth: Float
        var lodBias: Float
        var alphaRef: Float
    }

    let device: MTLDevice
    private let commandQueue: MTLCommandQueue
    private let alphaPipeline: MTLRenderPipelineState
    private let plusPipeline: MTLRenderPipelineState
    private let artTextures: [MTLTexture]
    private let hitTextures: [MTLTexture]
    private let stageTexture: MTLTexture?
    private let whiteTexture: MTLTexture
    private let artRef: ChartArt
    private var scene: ChartStageRenderer?
    private var sceneChart: PreviewChart?
    private var sceneSize: CGSize = .zero

    init?(art: ChartArt) {
        guard let device = MTLCreateSystemDefaultDevice(),
              let commandQueue = device.makeCommandQueue() else { return nil }
        self.device = device
        self.commandQueue = commandQueue
        self.artRef = art

        guard let white = ChartMetalRenderer.makeSolidTexture(device: device, r: 255, g: 255, b: 255, a: 255) else {
            return nil
        }
        whiteTexture = white

        // Compile shaders from source to avoid adding a .metal build resource.
        guard let library = try? device.makeLibrary(source: ChartMetalRenderer.shaderSource, options: nil),
              let vertexFunction = library.makeFunction(name: "chart_vertex"),
              let fragmentFunction = library.makeFunction(name: "chart_fragment") else {
            return nil
        }

        func makePipeline(plus: Bool) -> MTLRenderPipelineState? {
            let descriptor = MTLRenderPipelineDescriptor()
            descriptor.label = plus ? "ChartPlus" : "ChartAlpha"
            descriptor.vertexFunction = vertexFunction
            descriptor.fragmentFunction = fragmentFunction
            let attachment = descriptor.colorAttachments[0]!
            attachment.pixelFormat = .bgra8Unorm
            attachment.isBlendingEnabled = true
            attachment.rgbBlendOperation = .add
            attachment.alphaBlendOperation = .add
            attachment.sourceRGBBlendFactor = .one
            attachment.sourceAlphaBlendFactor = .one
            if plus {
                attachment.destinationRGBBlendFactor = .one
                attachment.destinationAlphaBlendFactor = .one
            } else {
                attachment.destinationRGBBlendFactor = .oneMinusSourceAlpha
                attachment.destinationAlphaBlendFactor = .oneMinusSourceAlpha
            }
            return try? device.makeRenderPipelineState(descriptor: descriptor)
        }
        guard let alpha = makePipeline(plus: false), let plus = makePipeline(plus: true) else {
            return nil
        }
        alphaPipeline = alpha
        plusPipeline = plus

        // CHA5 raw RGBA8 textures are uploaded straight (the shader premultiplies).
        // AIR HOLD belts carry their authored mip levels; every other texture keeps level zero.
        var uploadedArt: [MTLTexture] = []
        uploadedArt.reserveCapacity(art.textures.count)
        let textureBytes = art.textureBytes
        textureBytes.withUnsafeBytes { raw in
            let base = raw.baseAddress
            for texture in art.textures {
                var result: MTLTexture? = nil
                if let base {
                    result = ChartMetalRenderer.makeArtTexture(
                        device: device, texture: texture, bytes: base, available: raw.count
                    )
                }
                uploadedArt.append(result ?? white)
            }
        }
        artTextures = uploadedArt

        // HIT3 textures are ImageIO-decoded (premultiplied RGBA).
        var uploadedHit: [MTLTexture] = []
        uploadedHit.reserveCapacity(art.hit.textures.count)
        for image in art.hit.textures {
            uploadedHit.append(ChartMetalRenderer.makeTexture(device: device, from: image) ?? white)
        }
        hitTextures = uploadedHit

        stageTexture = ChartMetalRenderer.makeTexture(device: device, from: art.stage)
    }

    private static let shaderSource = """
    #include <metal_stdlib>
    using namespace metal;

    struct ChartVertexIn {
        float4 position;
        float2 uv;
        float2 uv1;
        float4 color;
    };

    struct ChartVarying {
        float4 position [[position]];
        float2 uv;
        float2 uv1;
        float4 color;
    };

    struct ChartUniforms {
        int flags;
        float halfWidth;
        float lodBias;
        float alphaRef;
    };

    vertex ChartVarying chart_vertex(uint vid [[vertex_id]],
                                     device const ChartVertexIn* vertices [[buffer(0)]],
                                     constant ChartUniforms& uniforms [[buffer(1)]])
    {
        ChartVertexIn v = vertices[vid];
        ChartVarying o;
        o.position = v.position;
        o.uv = v.uv;
        o.uv1 = v.uv1;
        o.color = v.color;
        return o;
    }

    constexpr sampler chartRepeatSampler(coord::normalized, address::repeat, filter::linear, mip_filter::linear);
    constexpr sampler chartClampSampler(coord::normalized, address::clamp_to_edge, filter::linear, mip_filter::linear);

    fragment float4 chart_fragment(ChartVarying in [[stage_in]],
                                   constant ChartUniforms& uniforms [[buffer(0)]],
                                   texture2d<float> primaryTexture [[texture(0)]],
                                   texture2d<float> maskTexture [[texture(1)]])
    {
        int flags = uniforms.flags;
        if ((flags & 4) != 0) {
            float coverage = saturate(uniforms.halfWidth + 0.5 - fabs(in.uv.x)) * in.color.a;
            return float4(in.color.rgb * coverage, coverage);
        }
        float4 t;
        if ((flags & 8) != 0) {
            t = primaryTexture.sample(chartClampSampler, in.uv, bias(uniforms.lodBias));
        } else {
            t = primaryTexture.sample(chartRepeatSampler, in.uv, bias(uniforms.lodBias));
        }
        if ((flags & 1) == 0) {
            t.rgb *= t.a;
        }
        float4 c = t * float4(in.color.rgb * in.color.a, in.color.a);
        if ((flags & 2) != 0) {
            float4 m = maskTexture.sample(chartClampSampler, in.uv1);
            c *= m;
        }
        // D3D9 fixed-function alpha test: GREATER 25/255 on the final fragment alpha.
        if ((flags & 16) != 0 && !(c.a > uniforms.alphaRef)) {
            discard_fragment();
        }
        return c;
    }
    """

    // MARK: Texture helpers

    private static func makeArtTexture(
        device: MTLDevice, texture: ChartArt.Texture, bytes: UnsafeRawPointer, available: Int
    ) -> MTLTexture? {
        guard texture.width > 0, texture.height > 0, texture.levels > 0,
              texture.levelOffsets.count == texture.levels else { return nil }
        let descriptor = MTLTextureDescriptor.texture2DDescriptor(
            pixelFormat: .rgba8Unorm, width: texture.width, height: texture.height,
            mipmapped: texture.levels > 1
        )
        if texture.levels > 1 { descriptor.mipmapLevelCount = texture.levels }
        descriptor.usage = .shaderRead
        descriptor.storageMode = .shared
        guard let result = device.makeTexture(descriptor: descriptor) else { return nil }
        for level in 0..<texture.levels {
            let width = texture.width >> level
            let height = texture.height >> level
            let offset = texture.levelOffsets[level]
            let length = width * height * 4
            guard width > 0, height > 0, offset >= 0, offset + length <= available else { return nil }
            result.replace(
                region: MTLRegionMake2D(0, 0, width, height),
                mipmapLevel: level,
                withBytes: bytes.advanced(by: offset),
                bytesPerRow: width * 4
            )
        }
        return result
    }

    private static func makeTexture(
        device: MTLDevice, width: Int, height: Int, bytes: UnsafeRawPointer, bytesPerRow: Int
    ) -> MTLTexture? {
        guard width > 0, height > 0 else { return nil }
        let descriptor = MTLTextureDescriptor.texture2DDescriptor(
            pixelFormat: .rgba8Unorm, width: width, height: height, mipmapped: false
        )
        descriptor.usage = .shaderRead
        descriptor.storageMode = .shared
        guard let texture = device.makeTexture(descriptor: descriptor) else { return nil }
        texture.replace(
            region: MTLRegionMake2D(0, 0, width, height),
            mipmapLevel: 0, withBytes: bytes, bytesPerRow: bytesPerRow
        )
        return texture
    }

    private static func makeSolidTexture(
        device: MTLDevice, r: UInt8, g: UInt8, b: UInt8, a: UInt8
    ) -> MTLTexture? {
        let bytes: [UInt8] = [r, g, b, a]
        return bytes.withUnsafeBytes { raw in
            guard let base = raw.baseAddress else { return nil }
            return makeTexture(device: device, width: 1, height: 1, bytes: base, bytesPerRow: 4)
        }
    }

    private static func makeTexture(device: MTLDevice, from image: CGImage) -> MTLTexture? {
        let width = image.width
        let height = image.height
        guard width > 0, height > 0 else { return nil }
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let colorSpace = CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB()
        let drew: Bool = bytes.withUnsafeMutableBytes { raw in
            guard let base = raw.baseAddress,
                  let context = CGContext(
                      data: base, width: width, height: height, bitsPerComponent: 8,
                      bytesPerRow: width * 4, space: colorSpace,
                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
                  ) else { return false }
            context.interpolationQuality = .low
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drew else { return nil }
        return bytes.withUnsafeBytes { raw in
            guard let base = raw.baseAddress else { return nil }
            return makeTexture(device: device, width: width, height: height, bytes: base, bytesPerRow: width * 4)
        }
    }

    private func resolveTexture(for source: ChartTextureSource) -> MTLTexture {
        switch source {
        case .art(let index):
            return index >= 0 && index < artTextures.count ? artTextures[index] : whiteTexture
        case .hit(let index):
            return index >= 0 && index < hitTextures.count ? hitTextures[index] : whiteTexture
        case .stage:
            return stageTexture ?? whiteTexture
        case .white:
            return whiteTexture
        }
    }

    private static func flags(for state: ChartDrawState) -> Int32 {
        var flags: Int32 = 0
        if state.premultipliedTexture { flags |= 1 }
        if state.mode == .masked || state.mask != nil { flags |= 2 }
        if state.mode == .solidCoverage { flags |= 4 }
        if state.clampTexture { flags |= 8 }
        if state.alphaRef > 0 { flags |= 16 }
        return flags
    }

    // MARK: Frame rendering

    /// Builds the frame for `chart` at `now` and presents it into `layer`.
    func render(in layer: CAMetalLayer, chart: PreviewChart, now: Float, settings: ChartPreviewSettings, scale: Float) {
        guard layer.drawableSize.width >= 1, layer.drawableSize.height >= 1 else { return }
        guard let drawable = layer.nextDrawable() else { return }
        encodeFrame(
            into: drawable.texture, presenting: drawable,
            chart: chart, now: now, settings: settings, scale: scale
        )
    }

    /// Builds the frame for `chart` at `now` into `texture`, optionally presenting a drawable.
    @discardableResult
    func encodeFrame(
        into texture: MTLTexture, presenting drawable: MTLDrawable?,
        chart: PreviewChart, now: Float, settings: ChartPreviewSettings, scale: Float
    ) -> MTLCommandBuffer? {
        let pixelWidth = texture.width
        let pixelHeight = texture.height
        guard pixelWidth > 0, pixelHeight > 0 else { return nil }

        let size = CGSize(width: pixelWidth, height: pixelHeight)
        if scene == nil || sceneChart !== chart || sceneSize != size {
            scene = ChartStageRenderer(
                chart: chart, art: artRef,
                width: Float(pixelWidth), height: Float(pixelHeight)
            )
            sceneChart = chart
            sceneSize = size
        }
        guard let scene else { return nil }
        scene.buildFrame(now: now, settings: settings, scale: scale)
        let vertices = scene.builder.vertices
        let commands = scene.builder.commands

        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = texture
        pass.colorAttachments[0].loadAction = .clear
        pass.colorAttachments[0].storeAction = .store
        pass.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 1)

        guard let commandBuffer = commandQueue.makeCommandBuffer(),
              let encoder = commandBuffer.makeRenderCommandEncoder(descriptor: pass) else {
            return nil
        }
        encoder.label = "ChartStage"

        let stride = MemoryLayout<ChartVertex>.stride
        let buffer: MTLBuffer? = vertices.withUnsafeBufferPointer { pointer -> MTLBuffer? in
            guard let base = pointer.baseAddress, pointer.count > 0 else { return nil }
            return device.makeBuffer(bytes: base, length: pointer.count * stride, options: .storageModeShared)
        }

        if let buffer {
            for command in commands {
                let count = command.vertexCount
                guard count > 0, command.vertexStart >= 0, command.vertexStart + count <= vertices.count else { continue }
                let state = command.state
                var uniforms = Uniforms(
                    flags: ChartMetalRenderer.flags(for: state),
                    halfWidth: state.halfWidth,
                    lodBias: state.lodBias,
                    alphaRef: state.alphaRef
                )
                encoder.setRenderPipelineState(state.blend == .plus ? plusPipeline : alphaPipeline)
                encoder.setVertexBuffer(buffer, offset: command.vertexStart * stride, index: 0)
                encoder.setVertexBytes(&uniforms, length: MemoryLayout<Uniforms>.stride, index: 1)
                encoder.setFragmentBytes(&uniforms, length: MemoryLayout<Uniforms>.stride, index: 0)
                encoder.setFragmentTexture(resolveTexture(for: state.texture), index: 0)
                encoder.setFragmentTexture(state.mask.map { resolveTexture(for: $0) } ?? whiteTexture, index: 1)
                encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: count)
            }
        }

        encoder.endEncoding()
        if let drawable {
            commandBuffer.present(drawable)
        }
        commandBuffer.commit()
        return commandBuffer
    }
}
