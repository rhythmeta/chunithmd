import Foundation
import Shared

// Port of the Android ChartEffects: hit-effect schedule playback (curtains, resource foreground
// order, slide-keep), judge-label placement and its depth offsets.

nonisolated final class ChartEffectsRenderer {
    private struct Slide {
        let start: Int
        let end: Int
        let points: [ChartPoint]
        let order: Int
    }

    private let art: HitArt
    private let builder: ChartFrameBuilder
    private let plan: ChartEffectPlan
    private let foregroundOrder: [Int]
    private let slides: [Slide]
    private let labels: [Int] = [25, 26]
    private let judgeOffsets: [Float] = [0, -40, -80, -100]

    var showJudge = true
    var judgePosition = 0

    init(art: HitArt, builder: ChartFrameBuilder, chart: PreviewChart) {
        self.art = art
        self.builder = builder
        let plan = ChartEffectPlan(chart: chart)
        self.plan = plan
        foregroundOrder = plan.foreground

        var parsedSlides: [Slide] = []
        var order = 0
        for note in chart.notes where note.kind === NoteKind.slide {
            defer { order += 1 }
            let points = note.points
            guard let first = points.first, let last = points.last else { continue }
            let start = Int(ChartClock.shared.judgmentStep(kind: NoteKind.slide, ms: first.ms, head: true, sustain: false)) + 2
            let end = Int(ChartClock.shared.judgmentStep(kind: NoteKind.slide, ms: last.ms, head: false, sustain: false))
            parsedSlides.append(Slide(start: start, end: end, points: points, order: order))
        }
        parsedSlides.sort { a, b in
            if a.start != b.start { return a.start < b.start }
            return a.order < b.order
        }
        slides = parsedSlides
    }

    /// AIR/EX curtain effects (resources 14...21) drawn after the field, before notes.
    func curtains(step: Int, mirror: Bool) {
        for id in 14...21 {
            plan.forEachActive(id: id, step: step) { event in
                let resource: Int
                if !mirror {
                    resource = id
                } else {
                    switch id {
                    case 17, 19: resource = id + 1
                    case 18, 20: resource = id - 1
                    default: resource = id
                    }
                }
                play(id: resource, step: step - event.start, x: 0, scale: 1, lift: 0, depthOffset: 0)
            }
        }
    }

    /// Foreground effects, judge labels and the continuous SLIDE keep strip.
    func foreground(step: Int, mirror: Bool, showHitEffects: Bool) {
        if !showHitEffects && !showJudge { return }
        let players = showHitEffects ? foregroundOrder : labels
        for id in players {
            plan.forEachActive(id: id, step: step) { event in
                let point = event.hit.point
                let x = builder.camera.worldX((point.left + point.right) * 0.5)
                // Mirroring moves the label with its lane but keeps it readable.
                let scale: Float = (mirror && (id == 25 || id == 26)) ? -1 : event.scale
                play(id: id, step: step - event.start, x: x, scale: scale, lift: event.lift, depthOffset: event.depth)
            }
        }
        if showHitEffects {
            slideKeep(step: step)
        }
    }

    private func slideKeep(step: Int) {
        let now = Float(step) * 0.5
        for slide in slides {
            if step <= slide.start { break }
            if step >= slide.end { continue }
            let points = slide.points
            guard let index = points.firstIndex(where: { $0.ms * 0.06 > now }), index >= 1 else { continue }
            let a = points[index - 1]
            let b = points[index]
            let before = now - a.ms * 0.06
            let after = b.ms * 0.06 - now
            let center = ((a.left + a.right) * after + (b.left + b.right) * before) * 0.5 / (before + after)
            play(id: 44, step: 1 + (step - slide.start - 1) % 324, x: builder.camera.worldX(center))
        }
    }

    private func play(
        id: Int, step: Int, x: Float, scale: Float = 1, lift: Float = 0, depthOffset: Float = 0
    ) {
        let isText = id == 25 || id == 26
        if isText && !showJudge { return }
        let position = min(max(judgePosition, 0), judgeOffsets.count - 1)
        let offset: Float = isText ? depthOffset + judgeOffsets[position] : depthOffset
        guard id >= 0, id < art.clips.count, let clip = art.clips[id], step >= 0, step < clip.count else {
            return
        }
        let frame = clip[step]
        let textureCount = art.textures.count
        for batch in frame {
            let count = batch.size
            guard count >= 3, batch.texture >= 0, batch.texture < textureCount,
                  batch.xyz.count >= count * 3, batch.uv.count >= count * 2 else { continue }
            let hasMask = batch.mask >= 0 && batch.mask < textureCount
            let state = ChartDrawState(
                texture: .hit(batch.texture),
                mask: hasMask ? .hit(batch.mask) : nil,
                blend: batch.additive ? .plus : .sourceOver,
                mode: hasMask ? .masked : .textured,
                premultipliedTexture: true,
                clampTexture: false,
                halfWidth: 0
            )
            builder.ensure(state)

            let colors = batch.colors
            let hasColors = (colors?.count ?? 0) >= count * 4
            let maskScale: Float = hasMask && batch.maskSpan != 0 ? 1 / batch.maskSpan : 1
            for i in 0..<count {
                let worldX = x + scale * batch.xyz[i * 3]
                let worldY = batch.xyz[i * 3 + 1] + lift
                let worldZ = batch.xyz[i * 3 + 2] + offset
                let px = builder.camera.x(worldX, worldZ, lift: worldY)
                let py = builder.camera.y(worldZ, lift: worldY)
                let clipW: Float = batch.plane ? builder.camera.w(worldZ, lift: worldY) : 1
                let u = batch.uv[i * 2]
                let v = batch.uv[i * 2 + 1]
                let u1 = hasMask ? u * maskScale : 0
                let v1 = hasMask ? v : 0
                var r: Float = 1
                var g: Float = 1
                var b: Float = 1
                var a: Float = 1
                if hasColors, let colors {
                    r = colors[i * 4]
                    g = colors[i * 4 + 1]
                    b = colors[i * 4 + 2]
                    a = colors[i * 4 + 3]
                }
                builder.vertices.append(
                    builder.makeVertex(
                        px: builder.screenX(px), py: py, clipW: clipW,
                        u: u, v: v, u1: u1, v1: v1, r: r, g: g, b: b, a: a
                    )
                )
            }
        }
    }
}
