import CoreGraphics
import Foundation

// HIT3 hit-effect reader (see scripts/pack-chart-effects.mjs and the Android ChartEffects.kt).
// Frames are pre-sampled world-space triangle lists at 120 Hz; projection and placement happen
// per frame in ChartEffectsRenderer / ChartMetalRenderer.

nonisolated final class HitArt: @unchecked Sendable {
    nonisolated struct Batch {
        let texture: Int
        let mask: Int
        let additive: Bool
        let size: Int
        /// World-space positions, three floats per vertex (quantized by the clip precision).
        let xyz: [Float]
        /// Normalized primary UVs, two floats per vertex.
        let uv: [Float]
        /// Straight RGBA vertex colors, four floats per vertex; nil means opaque white.
        let colors: [Float]?
        /// Planar EX strips use projective UV interpolation instead of per-triangle affine UVs.
        let plane: Bool
        /// Raw primary U at the batch's third vertex; the mask spans `0...span` across the quad.
        let maskSpan: Float
    }

    /// 61 judgment clips; each is a list of 120 Hz frames of triangle batches.
    let clips: [[[Batch]]?]
    let textures: [CGImage]
    let maxVertices: Int

    init(data: Data) throws {
        let inflated = try ChartCompression.gunzip(data)
        var reader = ChartBinaryReader(inflated)
        let version = try reader.readUInt32()
        guard version == 0x48495432 || version == 0x48495433 else {
            throw ChartArtError.invalidData("HIT magic \(String(version, radix: 16))")
        }
        let isHit3 = version == 0x48495433

        var parsedClips: [[[Batch]]?] = Array(repeating: nil, count: 61)
        var largest = 0
        let clipCount = Int(try reader.readInt32())
        guard clipCount >= 0 else { throw ChartArtError.invalidData("clip count") }

        let planeUVs: [Float] = [0, 0, 0, 1, 1, 0, 1, 0, 0, 1, 1, 1]

        for _ in 0..<clipCount {
            let id = Int(try reader.readInt32())
            let precision: Float = isHit3 ? Float(try reader.readInt32()) : 256
            let frameCount = Int(try reader.readInt32())
            guard frameCount >= 0 else { throw ChartArtError.invalidData("frame count") }
            var frames: [[Batch]] = []
            frames.reserveCapacity(frameCount)
            for _ in 0..<frameCount {
                let batchCount = Int(try reader.readInt32())
                guard batchCount >= 0 else { throw ChartArtError.invalidData("batch count") }
                var batches: [Batch] = []
                batches.reserveCapacity(batchCount)
                for _ in 0..<batchCount {
                    let texture = Int(try reader.readInt32())
                    let mask = Int(try reader.readInt32())
                    let additive = try reader.readInt32() != 0
                    let size = Int(try reader.readInt32())
                    guard size >= 0 else { throw ChartArtError.invalidData("batch vertex count") }
                    var xyz = [Float](repeating: 0, count: size * 3)
                    var uv = [Float](repeating: 0, count: size * 2)
                    var packedColors = [UInt32](repeating: 0xFFFF_FFFF, count: size)
                    var allWhite = true
                    for i in 0..<size {
                        xyz[i * 3] = Float(try reader.readInt16()) / precision
                        xyz[i * 3 + 1] = Float(try reader.readInt16()) / precision
                        xyz[i * 3 + 2] = Float(try reader.readInt16()) / precision
                        uv[i * 2] = Float(try reader.readInt16()) / 1024
                        uv[i * 2 + 1] = Float(try reader.readInt16()) / 1024
                        let raw = try reader.readUInt32()
                        // File bytes are RGBA; rotate right by 8 to get ARGB (Android parity).
                        let argb = (raw >> 8) | (raw << 24)
                        packedColors[i] = argb
                        if argb != 0xFFFF_FFFF { allWhite = false }
                    }
                    var colors: [Float]? = nil
                    if !allWhite {
                        var rgba = [Float](repeating: 1, count: size * 4)
                        for i in 0..<size {
                            let argb = packedColors[i]
                            rgba[i * 4] = Float((argb >> 16) & 0xFF) / 255
                            rgba[i * 4 + 1] = Float((argb >> 8) & 0xFF) / 255
                            rgba[i * 4 + 2] = Float(argb & 0xFF) / 255
                            rgba[i * 4 + 3] = Float((argb >> 24) & 0xFF) / 255
                        }
                        colors = rgba
                    }
                    var isPlane = false
                    if (14...21).contains(id), size == 6, mask < 0, allWhite, uv == planeUVs {
                        isPlane = true
                    }
                    let maskSpan: Float = mask >= 0 && uv.count > 4 ? uv[4] : 0
                    batches.append(
                        Batch(
                            texture: texture,
                            mask: mask,
                            additive: additive,
                            size: size,
                            xyz: xyz,
                            uv: uv,
                            colors: colors,
                            plane: isPlane,
                            maskSpan: maskSpan
                        )
                    )
                    if size > largest { largest = size }
                }
                frames.append(batches)
            }
            if id >= 0 && id < parsedClips.count {
                parsedClips[id] = frames
            }
        }

        let textureCount = Int(try reader.readInt32())
        guard textureCount >= 0 else { throw ChartArtError.invalidData("hit texture count") }
        var decodedTextures: [CGImage] = []
        decodedTextures.reserveCapacity(textureCount)
        for _ in 0..<textureCount {
            let length = Int(try reader.readInt32())
            guard length > 0 else { throw ChartArtError.invalidData("hit texture length") }
            let blob = try reader.readData(count: length)
            guard let image = ChartImageDecoder.decodeHitTexture(blob) else {
                throw ChartArtError.invalidData("hit texture decode")
            }
            decodedTextures.append(image)
        }
        guard reader.remaining == 0 else {
            throw ChartArtError.invalidData("HIT trailing bytes: \(reader.remaining)")
        }

        clips = parsedClips
        textures = decodedTextures
        maxVertices = largest
    }
}
