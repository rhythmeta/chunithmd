import Foundation

// CPU projection + triangle assembly shared by every world layer. A frame is expressed as one
// vertex stream in painter's order plus per-run draw commands; ChartMetalRenderer uploads the
// stream once and replays the commands. Structure mirrors the Android ChartMeshes/ChartRenderer.

/// GPU vertex layout shared with the Metal shader (`ChartVertexIn`).
/// position is clip-space (already multiplied by clip w); uv are normalized tile coordinates.
nonisolated struct ChartVertex {
    var position: SIMD4<Float>
    var uv: SIMD2<Float>
    var uv1: SIMD2<Float>
    var color: SIMD4<Float>
}

nonisolated enum ChartTextureSource: Hashable {
    case art(Int)
    case hit(Int)
    case stage
    case white
}

nonisolated enum ChartBlend: Equatable {
    case sourceOver
    case plus
}

nonisolated enum ChartShaderMode: Equatable {
    case textured
    case masked
    case solidCoverage
}

nonisolated struct ChartDrawState: Equatable {
    var texture: ChartTextureSource
    var mask: ChartTextureSource?
    var blend: ChartBlend
    var mode: ChartShaderMode
    /// The primary texture already stores premultiplied colors (ImageIO-decoded PNG/JPEG).
    var premultipliedTexture: Bool
    /// Sample the primary texture with clamp-to-edge instead of repeat (the field wall).
    var clampTexture: Bool
    /// Half stroke width in pixels for `.solidCoverage` lines.
    var halfWidth: Float
    /// Material LOD bias for authored mip chains (AIR HOLD belts use -1.5 / 0).
    var lodBias: Float = 0
    /// Normalised `GREATER` alpha-test reference, or 0 when alpha test is disabled.
    var alphaRef: Float = 0
}

nonisolated struct ChartDrawCommand {
    var state: ChartDrawState
    var vertexStart: Int
    var vertexCount: Int
}

/// Accumulates one frame. Only touched from the main thread.
nonisolated final class ChartFrameBuilder {
    let camera: ChartCamera
    let width: Float
    let height: Float
    var mirror: Bool = false

    var vertices: [ChartVertex] = []
    var commands: [ChartDrawCommand] = []
    private var openState: ChartDrawState?
    private var openIndex: Int = -1

    init(camera: ChartCamera) {
        self.camera = camera
        width = camera.width
        height = camera.height
    }

    func reset(mirror: Bool) {
        self.mirror = mirror
        vertices.removeAll(keepingCapacity: true)
        commands.removeAll(keepingCapacity: true)
        openState = nil
        openIndex = -1
    }

    @inline(__always) func flush() {
        if openIndex >= 0, openIndex < commands.count {
            let count = vertices.count - commands[openIndex].vertexStart
            if count <= 0 {
                commands.removeLast()
            } else {
                commands[openIndex].vertexCount = count
            }
        }
        openState = nil
        openIndex = -1
    }

    /// Starts a new draw command unless the current run already matches `state`.
    @inline(__always) func ensure(_ state: ChartDrawState) {
        if let openState, openState == state { return }
        flush()
        openState = state
        openIndex = commands.count
        commands.append(ChartDrawCommand(state: state, vertexStart: vertices.count, vertexCount: 0))
    }

    /// Projects a world-space point to pixel coordinates, honoring the stage mirror transform.
    @inline(__always) func project(worldX: Float, z: Float, lift: Float = 0) -> (x: Float, y: Float) {
        let px = camera.x(worldX, z, lift: lift)
        let py = camera.y(z, lift: lift)
        return (mirror ? width - px : px, py)
    }

    @inline(__always) func screenX(_ rawPixelX: Float) -> Float {
        mirror ? width - rawPixelX : rawPixelX
    }

    @inline(__always) func makeVertex(
        px: Float, py: Float, clipW: Float = 1,
        u: Float, v: Float, u1: Float = 0, v1: Float = 0,
        r: Float = 1, g: Float = 1, b: Float = 1, a: Float = 1
    ) -> ChartVertex {
        let nx = (px / width) * 2 - 1
        let ny = 1 - (py / height) * 2
        return ChartVertex(
            position: SIMD4<Float>(nx * clipW, ny * clipW, 0, clipW),
            uv: SIMD2<Float>(u, v),
            uv1: SIMD2<Float>(u1, v1),
            color: SIMD4<Float>(r, g, b, a)
        )
    }

    /// Full-screen stage image (drawn first, unmirrored, opaque).
    func addStageQuad() {
        let state = ChartDrawState(
            texture: .stage, mask: nil, blend: .sourceOver, mode: .textured,
            premultipliedTexture: true, clampTexture: true, halfWidth: 0
        )
        ensure(state)
        let white = SIMD4<Float>(1, 1, 1, 1)
        let tl = ChartVertex(position: SIMD4<Float>(-1, 1, 0, 1), uv: SIMD2<Float>(0, 0), uv1: .zero, color: white)
        let tr = ChartVertex(position: SIMD4<Float>(1, 1, 0, 1), uv: SIMD2<Float>(1, 0), uv1: .zero, color: white)
        let br = ChartVertex(position: SIMD4<Float>(1, -1, 0, 1), uv: SIMD2<Float>(1, 1), uv1: .zero, color: white)
        let bl = ChartVertex(position: SIMD4<Float>(-1, -1, 0, 1), uv: SIMD2<Float>(0, 1), uv1: .zero, color: white)
        vertices.append(contentsOf: [tl, tr, br, tl, br, bl])
    }

    /// Antialiased solid line. Signed distance to the centerline is carried in uv.x.
    func addLine(x1: Float, y1: Float, x2: Float, y2: Float, width lineWidth: Float, alpha: Float) {
        let dx = x2 - x1
        let dy = y2 - y1
        let length = (dx * dx + dy * dy).squareRoot()
        guard length > 0.0001 else { return }
        let half = lineWidth * 0.5
        let extend = half + 0.5
        let nx = -dy / length * extend
        let ny = dx / length * extend
        let state = ChartDrawState(
            texture: .white, mask: nil, blend: .sourceOver, mode: .solidCoverage,
            premultipliedTexture: true, clampTexture: true, halfWidth: half
        )
        ensure(state)
        func corner(_ x: Float, _ y: Float, _ d: Float) -> ChartVertex {
            makeVertex(px: x, py: y, clipW: 1, u: d, v: 0, r: 1, g: 1, b: 1, a: alpha)
        }
        let a = corner(x1 + nx, y1 + ny, extend)
        let b = corner(x2 + nx, y2 + ny, extend)
        let c = corner(x2 - nx, y2 - ny, -extend)
        let d = corner(x1 - nx, y1 - ny, -extend)
        vertices.append(contentsOf: [a, b, c, a, c, d])
    }
}

/// Per-viewport port of the Android ChartMeshes: note models with UV animation, lane bands,
/// AIR HOLD plane strips and sliced SLIDE bodies.
nonisolated final class ChartMeshes {
    let art: ChartArt
    let builder: ChartFrameBuilder
    var frame: Float = 0

    private let airPlaneLift: Float
    private var scratch: [ChartVertex] = []

    init(art: ChartArt, builder: ChartFrameBuilder) {
        self.art = art
        self.builder = builder
        if let first = art.models[307]?.parts.first, first.xyz.count > 1 {
            airPlaneLift = first.xyz[1]
        } else {
            airPlaneLift = 0
        }
    }

    /// Draws one CHA5 model at lane-space center / world depth.
    func draw(
        id: Int, center: Float, z: Float, width: Float, lift: Float = 0,
        depthScale: Float = 1, heightScale: Float = 1, clockOverride: Float? = nil
    ) {
        guard let model = art.models[id], model.units != 0 else { return }
        let sx = width / model.units
        let clampTexture = id == ChartArt.wall
        let textureCount = art.textures.count

        for part in model.parts {
            guard part.texture >= 0, part.texture < textureCount else { continue }
            let xyz = part.xyz
            let uv = part.uv
            let count = uv.count / 2
            guard count > 0, xyz.count >= count * 3 else { continue }
            let indices = part.indices
            guard indices.count >= 3 else { continue }

            let state = ChartDrawState(
                texture: .art(part.texture), mask: nil,
                blend: part.additive ? .plus : .sourceOver,
                mode: .textured, premultipliedTexture: false,
                clampTexture: clampTexture, halfWidth: 0,
                lodBias: art.textures[part.texture].lodBias,
                alphaRef: Float(art.textures[part.texture].alphaRef) / 255
            )

            // Positive world Y is up on screen: subtract so the mine electric/spark passes sit a
            // little deeper into the note body instead of floating above its top edge.
            let fireDrop: Float = (id >= 130 && id <= 145 && part.animation != nil) ? 2 : 0
            let hasAnimation = part.animation != nil && (part.animation?.count ?? 0) >= 8
            var animDX: Float = 0
            var animDY: Float = 0
            var animSX: Float = 1
            var animSY: Float = 1
            if hasAnimation, let track = part.animation {
                let clock = clockOverride ?? ((id >= 178 && id <= 209) ? frame * 0.4 : frame)
                let sampleCount = track.count / 4
                let divisor = sampleCount - 1
                if divisor > 0 {
                    let raw = Int((clock + 0.5) * 10 + 0.5)
                    let wrapped = ((raw % divisor) + divisor) % divisor
                    let sample = wrapped * 4
                    animDX = track[sample]
                    animDY = track[sample + 1]
                    animSX = track[sample + 2]
                    animSY = track[sample + 3]
                }
            }

            scratch.removeAll(keepingCapacity: true)
            scratch.reserveCapacity(count)
            let colors = part.colors
            let hasColors = (colors?.count ?? 0) >= count * 4
            for i in 0..<count {
                let worldX = center + xyz[i * 3] * sx
                let worldY = lift - fireDrop + xyz[i * 3 + 1] * heightScale
                let worldZ = z + xyz[i * 3 + 2] * depthScale
                let point = builder.project(worldX: worldX, z: worldZ, lift: worldY)
                var u = uv[i * 2]
                var v = uv[i * 2 + 1]
                if hasAnimation {
                    u = u * animSX + animDX
                    v = v * animSY + animDY
                }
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
                scratch.append(
                    builder.makeVertex(px: point.x, py: point.y, clipW: 1, u: u, v: v, r: r, g: g, b: b, a: a)
                )
            }

            builder.ensure(state)
            var k = 0
            while k + 2 < indices.count {
                let i0 = Int(indices[k])
                let i1 = Int(indices[k + 1])
                let i2 = Int(indices[k + 2])
                if i0 < count, i1 < count, i2 < count {
                    builder.vertices.append(scratch[i0])
                    builder.vertices.append(scratch[i1])
                    builder.vertices.append(scratch[i2])
                }
                k += 3
            }
        }
    }

    /// Projects the whole horizontal AIR HOLD plane so UV stripes follow the perspective instead
    /// of stretching each screen triangle. Each depth row is clipped against the wall plane.
    func airHold(center: Float, width: Float, near: Float, far: Float, wallZ: Float, held: Bool) {
        let textureCount = art.textures.count

        func strip(id: Int, units: Float, alpha: Float) {
            guard let model = art.models[id], model.units != 0, let part = model.parts.first else { return }
            guard part.texture >= 0, part.texture < textureCount else { return }
            let sx = units / model.units
            let xyz = part.xyz
            let uv = part.uv
            let count = uv.count / 2
            guard count > 0, xyz.count >= count * 3, part.indices.count >= 3 else { return }
            let depthScale = (near - far) * 0.25
            let state = ChartDrawState(
                texture: .art(part.texture), mask: nil, blend: .sourceOver, mode: .textured,
                premultipliedTexture: false, clampTexture: false, halfWidth: 0,
                lodBias: art.textures[part.texture].lodBias,
                alphaRef: Float(art.textures[part.texture].alphaRef) / 255
            )
            let colors = part.colors
            let hasColors = (colors?.count ?? 0) >= count * 4
            let lift = airPlaneLift
            scratch.removeAll(keepingCapacity: true)
            scratch.reserveCapacity(count)
            for i in 0..<count {
                let worldX = center + xyz[i * 3] * sx
                let rawZ = near + xyz[i * 3 + 2] * depthScale
                let worldZ = min(max(rawZ, wallZ), 50)
                let px = builder.camera.x(worldX, worldZ, lift: lift)
                let py = builder.camera.y(worldZ, lift: lift)
                let clipW = builder.camera.w(worldZ, lift: lift)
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
                a *= alpha
                scratch.append(
                    builder.makeVertex(
                        px: builder.screenX(px), py: py, clipW: clipW,
                        u: uv[i * 2], v: uv[i * 2 + 1], r: r, g: g, b: b, a: a
                    )
                )
            }
            builder.ensure(state)
            appendIndexed(scratch, indices: part.indices)
        }

        let widthInt = min(max(Int(width), 1), 16)
        strip(id: 324 - widthInt, units: width, alpha: Float(held ? 80 : 27) / 255)
        strip(id: 307, units: 1, alpha: 1)
    }

    private func appendIndexed(_ verts: [ChartVertex], indices: [UInt16]) {
        let count = verts.count
        var k = 0
        while k + 2 < indices.count {
            let i0 = Int(indices[k])
            let i1 = Int(indices[k + 1])
            let i2 = Int(indices[k + 2])
            if i0 < count, i1 < count, i2 < count {
                builder.vertices.append(verts[i0])
                builder.vertices.append(verts[i1])
                builder.vertices.append(verts[i2])
            }
            k += 3
        }
    }

    /// Split the inner 70% from the two faded edges on changing-width slides.
    /// Short depth intervals also bound affine UV interpolation error.
    func slide(
        l: Float, r: Float, z: Float, l2: Float, r2: Float, z2: Float,
        v: Float, v2: Float, gain: Float, ncl: Bool
    ) {
        let bodyTexture = ncl ? 0 : 1
        let slices = 1 + Int(abs(z - z2) / 32)
        var left = l
        var right = r
        var depth = z
        var uv = v

        for i in 1...max(slices, 1) {
            let t = Float(i) / Float(slices)
            let nextL = l + (l2 - l) * t
            let nextR = r + (r2 - r) * t
            let nextZ = z + (z2 - z) * t
            let nextV = v + (v2 - v) * t
            let center = (left + right) * 0.5
            let nextCenter = (nextL + nextR) * 0.5
            let inner = (right - left) * 0.35
            let nextInner = (nextR - nextL) * 0.35

            func body(_ a: Float, _ b: Float, _ a2: Float, _ b2: Float, _ u: Float, _ u2: Float) {
                band(
                    id: bodyTexture, l: a, r: b, z: depth, h: 0, l2: a2, r2: b2, z2: nextZ, h2: 0,
                    alpha: 255, v: uv, v2: nextV, uL: u, uR: u2, uL2: u, uR2: u2, additive: true
                )
                if gain > 0 {
                    band(
                        id: bodyTexture, l: a, r: b, z: depth, h: 0, l2: a2, r2: b2, z2: nextZ, h2: 0,
                        alpha: Int(gain * 255), v: uv, v2: nextV, uL: u, uR: u2, uL2: u, uR2: u2, additive: true
                    )
                }
            }

            if inner == nextInner {
                body(left, right, nextL, nextR, 0, 1)
            } else {
                body(left, center - inner, nextL, nextCenter - nextInner, 0, 0.15)
                body(center - inner, center + inner, nextCenter - nextInner, nextCenter + nextInner, 0.15, 0.85)
                body(center + inner, right, nextCenter + nextInner, nextR, 0.85, 1)
            }
            if !ncl {
                band(
                    id: 6, l: center - 2, r: center + 2, z: depth, h: 0,
                    l2: nextCenter - 2, r2: nextCenter + 2, z2: nextZ, h2: 0,
                    alpha: 255, v: uv, v2: nextV
                )
            }
            if gain > 0 {
                band(
                    id: 11, l: left, r: right, z: depth, h: 0,
                    l2: nextL, r2: nextR, z2: nextZ, h2: 0,
                    alpha: 32, v: uv, v2: nextV
                )
            }
            left = nextL
            right = nextR
            depth = nextZ
            uv = nextV
        }
    }

    /// A quad strip between lane-space end widths. The end widths can differ, and the air strip
    /// repeats across lanes; original UVs belong to each vertex, not to the bounding rectangle.
    func band(
        id: Int, l: Float, r: Float, z: Float, h: Float,
        l2: Float, r2: Float, z2: Float, h2: Float,
        alpha: Int = 255, v: Float = 1, v2: Float = 0,
        uL: Float = 0, uR: Float = 1, uL2: Float = 0, uR2: Float = 1,
        additive: Bool = false
    ) {
        guard id >= 0, id < art.bands.count else { return }
        let textureIndex = art.bands[id]
        guard textureIndex >= 0, textureIndex < art.textures.count else { return }
        let textureHeight = Float(max(art.textures[textureIndex].height, 1))
        let state = ChartDrawState(
            texture: .art(textureIndex), mask: nil,
            blend: additive ? .plus : .sourceOver,
            mode: .textured, premultipliedTexture: false,
            clampTexture: false, halfWidth: 0
        )
        // A CRUSH tint samples a single row. Skia drops triangles with singular UVs, so give the
        // row a sub-texel span, just like Android's +1/1024 px.
        let vEnd = v == v2 ? v2 + 1 / (1024 * textureHeight) : v
        let p0 = builder.project(worldX: l2, z: z2, lift: h2)
        let p1 = builder.project(worldX: r2, z: z2, lift: h2)
        let p2 = builder.project(worldX: r, z: z, lift: h)
        let p3 = builder.project(worldX: l, z: z, lift: h)
        let a = min(max(Float(alpha) / 255, 0), 1)
        builder.ensure(state)
        let air = (2...4).contains(id) || (7...10).contains(id)
        let w0 = air ? builder.camera.w(z, lift: h) : 1
        let w1 = air ? builder.camera.w(z2, lift: h2) : 1
        let c0 = builder.makeVertex(px: p0.x, py: p0.y, clipW: w1, u: uL2, v: v2, a: a)
        let c1 = builder.makeVertex(px: p1.x, py: p1.y, clipW: w1, u: uR2, v: v2, a: a)
        let c2 = builder.makeVertex(px: p2.x, py: p2.y, clipW: w0, u: uR, v: vEnd, a: a)
        let c3 = builder.makeVertex(px: p3.x, py: p3.y, clipW: w0, u: uL, v: vEnd, a: a)
        if air {
            // Reference airBand ordering: the edge layer is submitted with both
            // triangulations; body and ground layers pick the order from the depth slope.
            let forward = [c3, c0, c1, c3, c1, c2]
            let reverse = [c3, c1, c0, c3, c2, c1]
            if (7...9).contains(id) {
                builder.vertices.append(contentsOf: forward + reverse)
            } else {
                builder.vertices.append(contentsOf: z2 > z ? forward : reverse)
            }
        } else {
            builder.vertices.append(contentsOf: [c0, c1, c2, c0, c2, c3])
        }
    }
}
