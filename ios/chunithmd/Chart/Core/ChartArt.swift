import CoreGraphics
import Foundation
import ImageIO
import zlib

// CHA5 play-asset reader (see scripts/pack-chart-art.mjs and the Android ChartArt.kt).
// Holds immutable decoded data only; all GPU work happens in ChartMetalRenderer.

nonisolated enum ChartArtError: Error, CustomStringConvertible {
    case missingResource(String)
    case invalidData(String)
    case decompressionFailed(String)

    var description: String {
        switch self {
        case .missingResource(let name): return "Chart resource missing: \(name)"
        case .invalidData(let reason): return "Chart asset invalid: \(reason)"
        case .decompressionFailed(let reason): return "Chart asset decompression failed: \(reason)"
        }
    }
}

/// Big-endian scalar reader mirroring java.io.DataInputStream over the inflated CHA5 payload.
nonisolated struct ChartBinaryReader {
    let data: Data
    var offset: Int = 0

    init(_ data: Data) {
        self.data = data
    }

    var remaining: Int { data.count - offset }

    mutating func require(_ count: Int) throws {
        guard count >= 0, count <= data.count - offset else {
            throw ChartArtError.invalidData("truncated at \(offset) (need \(count), have \(remaining))")
        }
    }

    mutating func readInt32() throws -> Int32 {
        try require(4)
        let value: UInt32 = data.withUnsafeBytes { raw in
            let bits = raw.loadUnaligned(fromByteOffset: offset, as: UInt32.self)
            return UInt32(bigEndian: bits)
        }
        offset += 4
        return Int32(bitPattern: value)
    }

    mutating func readUInt32() throws -> UInt32 {
        UInt32(bitPattern: try readInt32())
    }

    mutating func readInt16() throws -> Int16 {
        try require(2)
        let value: UInt16 = data.withUnsafeBytes { raw in
            let bits = raw.loadUnaligned(fromByteOffset: offset, as: UInt16.self)
            return UInt16(bigEndian: bits)
        }
        offset += 2
        return Int16(bitPattern: value)
    }

    mutating func readFloat() throws -> Float {
        Float(bitPattern: try readUInt32())
    }

    mutating func readData(count: Int) throws -> Data {
        try require(count)
        let start = data.startIndex + offset
        let slice = data[start..<(start + count)]
        offset += count
        return Data(slice)
    }
}

/// zlib-backed gzip inflate for .cha payloads.
nonisolated enum ChartCompression {
    static func gunzip(_ data: Data) throws -> Data {
        guard !data.isEmpty else { throw ChartArtError.decompressionFailed("empty input") }
        var stream = z_stream()
        let initStatus = inflateInit2_(
            &stream,
            15 + 16,
            ZLIB_VERSION,
            Int32(MemoryLayout<z_stream>.size)
        )
        guard initStatus == Z_OK else {
            throw ChartArtError.decompressionFailed("inflateInit2 \(initStatus)")
        }
        defer { inflateEnd(&stream) }

        let chunkSize = 1 << 20
        var chunk = [UInt8](repeating: 0, count: chunkSize)
        var output = Data()
        var status: Int32 = Z_OK

        try data.withUnsafeBytes { rawInput in
            guard let inputBase = rawInput.bindMemory(to: UInt8.self).baseAddress else {
                throw ChartArtError.decompressionFailed("missing input buffer")
            }
            stream.next_in = UnsafeMutablePointer(mutating: inputBase)
            stream.avail_in = uInt(data.count)

            repeat {
                let produced: Int = try chunk.withUnsafeMutableBytes { rawOutput in
                    guard let outputBase = rawOutput.bindMemory(to: UInt8.self).baseAddress else {
                        throw ChartArtError.decompressionFailed("missing output buffer")
                    }
                    stream.next_out = outputBase
                    stream.avail_out = uInt(chunkSize)
                    status = inflate(&stream, Z_NO_FLUSH)
                    guard status == Z_OK || status == Z_STREAM_END else {
                        throw ChartArtError.decompressionFailed("inflate \(status)")
                    }
                    return chunkSize - Int(stream.avail_out)
                }
                if produced > 0 {
                    chunk.withUnsafeBufferPointer { buffer in
                        if let base = buffer.baseAddress {
                            output.append(base, count: produced)
                        }
                    }
                } else if status != Z_STREAM_END {
                    throw ChartArtError.decompressionFailed("inflate stalled \(status)")
                }
            } while status != Z_STREAM_END
        }
        return output
    }
}

/// ImageIO helpers shared by the CHA5 and HIT3 readers.
nonisolated enum ChartImageDecoder {
    static func decode(_ data: Data) -> CGImage? {
        guard !data.isEmpty, let source = CGImageSourceCreateWithData(data as CFData, nil) else {
            return nil
        }
        return CGImageSourceCreateImageAtIndex(source, 0, nil)
    }

    /// HIT3 sheets are PNG blobs. 4096-wide atlases are decoded at half size, like Android's
    /// `BitmapFactory.Options.inSampleSize = 2`, to bound memory.
    static func decodeHitTexture(_ data: Data) -> CGImage? {
        guard !data.isEmpty, let source = CGImageSourceCreateWithData(data as CFData, nil) else {
            return nil
        }
        var pixelWidth = 0
        if let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
           let number = properties[kCGImagePropertyPixelWidth] as? NSNumber {
            pixelWidth = number.intValue
        }
        if pixelWidth >= 4096 {
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceThumbnailMaxPixelSize: 2048,
                kCGImageSourceCreateThumbnailWithTransform: false,
                kCGImageSourceShouldCacheImmediately: true,
            ]
            if let thumbnail = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) {
                return thumbnail
            }
        }
        let options: [CFString: Any] = [kCGImageSourceShouldCacheImmediately: true]
        return CGImageSourceCreateImageAtIndex(source, 0, options as CFDictionary)
    }

    private static let transparentPixel: CGImage = {
        var bytes: [UInt8] = [0, 0, 0, 0]
        let provider = CGDataProvider(data: Data(bytes) as CFData)!
        return CGImage(
            width: 1,
            height: 1,
            bitsPerComponent: 8,
            bitsPerPixel: 32,
            bytesPerRow: 4,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )!
    }()

    static func transparentImage() -> CGImage { transparentPixel }
}

/// Decoded HUD sprites, digit layouts and atlases (see ChartHud.kt / ChartHudRenderer.swift).
nonisolated final class HudArt: @unchecked Sendable {
    nonisolated struct Sprite {
        let image: CGImage
        let dst: CGRect
    }

    nonisolated struct Digits {
        let x: Float
        let y: Float
        let scale: Float
        let spacing: Float
        let comma: Float
        let group: Int
        let width: Float
        let height: Float
        let commaWidth: Float
        let commaHeight: Float
        let glyphs: [Sprite]

        /// Emits `(glyphIndex, left, top, right, bottom)` in HUD design coordinates.
        func layout(value: Int, _ emit: (Int, Float, Float, Float, Float) -> Void) {
            guard value >= 0 else { return }
            var right = measuredWidth(value: value) * 0.5
            var n = value
            var index = 0
            repeat {
                let isComma = group > 0 && index == group
                let glyphWidth = isComma ? commaWidth : width
                let glyphHeight = isComma ? commaHeight : height
                let bottom = height * 0.5 - (isComma ? comma : 0)
                emit(
                    isComma ? 10 : n % 10,
                    x + (right - glyphWidth) * scale,
                    y + (bottom - glyphHeight) * scale,
                    x + right * scale,
                    y + bottom * scale
                )
                right -= glyphWidth
                if isComma {
                    index = 0
                } else {
                    right -= spacing
                    n /= 10
                    index += 1
                }
            } while n > 0
        }

        func measuredWidth(value: Int) -> Float {
            var count = 1
            var n = max(value, 0)
            while n >= 10 {
                count += 1
                n /= 10
            }
            let separators = group > 0 ? (count - 1) / group : 0
            return Float(count) * width + Float(count - 1) * spacing + Float(separators) * commaWidth
        }
    }

    let images: [CGImage]
    let fixed: [Sprite]
    let difficulty: [[Sprite]]
    let mirror: [[Sprite]]
    let speed: [[Sprite]]
    let plus: [Sprite]
    let digits: [Digits]

    init(reader: inout ChartBinaryReader) throws {
        let imageCount = Int(try reader.readInt32())
        guard imageCount >= 0 else { throw ChartArtError.invalidData("HUD image count") }
        var decodedImages: [CGImage] = []
        decodedImages.reserveCapacity(imageCount)
        for _ in 0..<imageCount {
            let length = Int(try reader.readInt32())
            guard length > 0 else { throw ChartArtError.invalidData("HUD image length") }
            let blob = try reader.readData(count: length)
            guard let image = ChartImageDecoder.decode(blob) else {
                throw ChartArtError.invalidData("HUD image decode")
            }
            decodedImages.append(image)
        }
        images = decodedImages

        func readGroup() throws -> [Sprite] {
            let count = Int(try reader.readInt32())
            guard count >= 0 else { throw ChartArtError.invalidData("HUD group count") }
            var sprites: [Sprite] = []
            sprites.reserveCapacity(count)
            for _ in 0..<count {
                let imageIndex = Int(try reader.readInt32())
                let left = Int(try reader.readInt32())
                let top = Int(try reader.readInt32())
                let right = Int(try reader.readInt32())
                let bottom = Int(try reader.readInt32())
                let dstLeft = try reader.readFloat()
                let dstTop = try reader.readFloat()
                let dstRight = try reader.readFloat()
                let dstBottom = try reader.readFloat()
                let atlas = (imageIndex >= 0 && imageIndex < decodedImages.count) ? decodedImages[imageIndex] : nil
                let cropped: CGImage
                if let atlas {
                    let cropRect = CGRect(x: left, y: top, width: right - left, height: bottom - top)
                    let bounds = CGRect(x: 0, y: 0, width: atlas.width, height: atlas.height)
                    let clipped = cropRect.intersection(bounds)
                    if !clipped.isNull, clipped.width >= 1, clipped.height >= 1,
                       let piece = atlas.cropping(to: clipped) {
                        cropped = piece
                    } else {
                        cropped = ChartImageDecoder.transparentImage()
                    }
                } else {
                    cropped = ChartImageDecoder.transparentImage()
                }
                sprites.append(
                    Sprite(
                        image: cropped,
                        dst: CGRect(
                            x: CGFloat(dstLeft),
                            y: CGFloat(dstTop),
                            width: CGFloat(dstRight - dstLeft),
                            height: CGFloat(dstBottom - dstTop)
                        )
                    )
                )
            }
            return sprites
        }

        fixed = try readGroup()

        func readGroupList() throws -> [[Sprite]] {
            let count = Int(try reader.readInt32())
            guard count >= 0 else { throw ChartArtError.invalidData("HUD list count") }
            var groups: [[Sprite]] = []
            groups.reserveCapacity(count)
            for _ in 0..<count {
                groups.append(try readGroup())
            }
            return groups
        }

        difficulty = try readGroupList()
        mirror = try readGroupList()
        speed = try readGroupList()
        plus = try readGroup()

        var parsedDigits: [Digits] = []
        parsedDigits.reserveCapacity(4)
        for _ in 0..<4 {
            let x = try reader.readFloat()
            let y = try reader.readFloat()
            let scale = try reader.readFloat()
            let spacing = try reader.readFloat()
            let comma = try reader.readFloat()
            let group = Int(try reader.readInt32())
            let width = try reader.readFloat()
            let height = try reader.readFloat()
            let commaWidth = try reader.readFloat()
            let commaHeight = try reader.readFloat()
            let glyphs = try readGroup()
            parsedDigits.append(
                Digits(
                    x: x, y: y, scale: scale, spacing: spacing, comma: comma, group: group,
                    width: width, height: height, commaWidth: commaWidth, commaHeight: commaHeight,
                    glyphs: glyphs
                )
            )
        }
        digits = parsedDigits
    }
}

/// Immutable play assets shared across difficulties and viewport sizes.
nonisolated final class ChartArt: @unchecked Sendable {
    nonisolated struct Texture {
        let width: Int
        let height: Int
        /// Authored mip levels (`1` or `3`). Only the AIR HOLD belts ship the full chain.
        let levels: Int
        /// Byte offsets into `textureBytes`; straight RGBA8, row-major, row 0 at the top.
        let levelOffsets: [Int]
        /// Material `uLodBias` (-1.5 on the AIR HOLD roof belt, 0 otherwise).
        let lodBias: Float
        /// Material alpha-test reference in 0...255, or 0 when alpha test is disabled.
        let alphaRef: Int
    }

    nonisolated final class Model {
        let units: Float
        let parts: [Part]

        init(units: Float, parts: [Part]) {
            self.units = units
            self.parts = parts
        }
    }

    nonisolated struct Part {
        let texture: Int
        /// UV animation track (`dx, dy, sx, sy` samples, already at 10 Hz).
        let animation: [Float]?
        let additive: Bool
        /// Model-space position triples. Positive Y is up before projection.
        let xyz: [Float]
        /// Raw (tile-space) UVs, two per vertex.
        let uv: [Float]
        /// Straight RGBA per vertex, or nil for white.
        let colors: [Float]?
        let indices: [UInt16]
    }

    static let bar = -2
    static let goal = -3
    static let wall = -4

    let models: [Int: Model]
    let textures: [Texture]
    let bands: [Int]
    let stage: CGImage
    let jacket: CGImage?
    let hud: HudArt
    let hit: HitArt
    /// Inflated CHA5 payload backing `textures[].levelOffsets`.
    let textureBytes: Data

    private init(
        models: [Int: Model],
        textures: [Texture],
        bands: [Int],
        stage: CGImage,
        jacket: CGImage?,
        hud: HudArt,
        hit: HitArt,
        textureBytes: Data
    ) {
        self.models = models
        self.textures = textures
        self.bands = bands
        self.stage = stage
        self.jacket = jacket
        self.hud = hud
        self.hit = hit
        self.textureBytes = textureBytes
    }

    /// Loads `play.cha`, `hit.cha` and `1001.jpg` from the app bundle root (Xcode flattens the
    /// synchronized resources folder). `jacketData` is the optional song cover image.
    static func load(jacketData: Data?) throws -> ChartArt {
        func bundleData(_ name: String, _ ext: String) throws -> Data {
            guard let url = Bundle.main.url(forResource: name, withExtension: ext) else {
                throw ChartArtError.missingResource("\(name).\(ext)")
            }
            return try Data(contentsOf: url)
        }
        let playData = try bundleData("play", "cha")
        let hitData = try bundleData("hit", "cha")
        let stageData = try bundleData("1001", "jpg")
        return try load(jacketData: jacketData, playData: playData, hitData: hitData, stageData: stageData)
    }

    /// Resource-agnostic loader (used by tests and previews).
    static func load(jacketData: Data?, playData: Data, hitData: Data, stageData: Data) throws -> ChartArt {
        guard let stage = ChartImageDecoder.decode(stageData) else {
            throw ChartArtError.invalidData("stage image 1001.jpg")
        }
        let jacket = jacketData.flatMap { ChartImageDecoder.decode($0) }
        let hit = try HitArt(data: hitData)

        let inflated = try ChartCompression.gunzip(playData)
        var reader = ChartBinaryReader(inflated)
        let magic = try reader.readUInt32()
        guard magic == 0x43484135 else {
            throw ChartArtError.invalidData("CHA5 magic \(String(magic, radix: 16))")
        }

        let textureCount = Int(try reader.readInt32())
        guard textureCount >= 0 else { throw ChartArtError.invalidData("texture count") }
        var textures: [Texture] = []
        textures.reserveCapacity(textureCount)
        for _ in 0..<textureCount {
            let width = Int(try reader.readInt32())
            let height = Int(try reader.readInt32())
            guard width > 0, height > 0, width <= 16384, height <= 16384 else {
                throw ChartArtError.invalidData("texture size \(width)x\(height)")
            }
            let levels = Int(try reader.readInt32())
            let lodBias = try reader.readFloat()
            let alphaRef = Int(try reader.readInt32())
            guard lodBias.isFinite, (0...255).contains(alphaRef),
                  levels == 1 || (levels == 3 && alphaRef > 0 && min(width, height) >= 4) else {
                throw ChartArtError.invalidData("texture levels")
            }
            var levelOffsets: [Int] = []
            levelOffsets.reserveCapacity(levels)
            var length = 0
            for level in 0..<levels {
                levelOffsets.append(reader.offset + length)
                length += (width >> level) * (height >> level) * 4
            }
            try reader.require(length)
            textures.append(
                Texture(
                    width: width, height: height, levels: levels, levelOffsets: levelOffsets,
                    lodBias: lodBias, alphaRef: alphaRef
                )
            )
            reader.offset += length
        }

        let trackCount = Int(try reader.readInt32())
        guard trackCount >= 0 else { throw ChartArtError.invalidData("track count") }
        var tracks: [[Float]] = []
        tracks.reserveCapacity(trackCount)
        for _ in 0..<trackCount {
            let count = Int(try reader.readInt32())
            guard count >= 0 else { throw ChartArtError.invalidData("track length") }
            var samples = [Float](repeating: 0, count: count)
            for i in 0..<count {
                samples[i] = try reader.readFloat()
            }
            tracks.append(samples)
        }

        let modelCount = Int(try reader.readInt32())
        guard modelCount >= 0 else { throw ChartArtError.invalidData("model count") }
        var models: [Int: Model] = [:]
        models.reserveCapacity(modelCount)
        for _ in 0..<modelCount {
            let id = Int(try reader.readInt32())
            let units = try reader.readFloat()
            let partCount = Int(try reader.readInt32())
            guard partCount >= 0 else { throw ChartArtError.invalidData("part count") }
            var parts: [Part] = []
            parts.reserveCapacity(partCount)
            for _ in 0..<partCount {
                let trackIndex = Int(try reader.readInt32())
                let textureIndex = Int(try reader.readInt32())
                let additive = try reader.readInt32() != 0
                let count = Int(try reader.readInt32())
                guard count >= 0 else { throw ChartArtError.invalidData("part vertex count") }
                var xyz = [Float](repeating: 0, count: count * 3)
                var uv = [Float](repeating: 0, count: count * 2)
                var packedColors = [UInt32](repeating: 0, count: count)
                var allWhite = true
                for i in 0..<count {
                    xyz[i * 3] = try reader.readFloat()
                    xyz[i * 3 + 1] = try reader.readFloat()
                    xyz[i * 3 + 2] = try reader.readFloat()
                    uv[i * 2] = try reader.readFloat()
                    uv[i * 2 + 1] = try reader.readFloat()
                    // Packed bytes are RGBA in file order; Android reads a big-endian int and
                    // rotates right by 8, yielding ARGB.
                    let raw = try reader.readUInt32()
                    let argb = (raw >> 8) | (raw << 24)
                    packedColors[i] = argb
                    if argb != 0xFFFF_FFFF { allWhite = false }
                }
                var colors: [Float]? = nil
                if !allWhite {
                    var rgba = [Float](repeating: 1, count: count * 4)
                    for i in 0..<count {
                        let argb = packedColors[i]
                        rgba[i * 4] = Float((argb >> 16) & 0xFF) / 255
                        rgba[i * 4 + 1] = Float((argb >> 8) & 0xFF) / 255
                        rgba[i * 4 + 2] = Float(argb & 0xFF) / 255
                        rgba[i * 4 + 3] = Float((argb >> 24) & 0xFF) / 255
                    }
                    colors = rgba
                }
                let indexCount = Int(try reader.readInt32())
                guard indexCount >= 0 else { throw ChartArtError.invalidData("index count") }
                var indices = [UInt16](repeating: 0, count: indexCount)
                for i in 0..<indexCount {
                    indices[i] = UInt16(truncatingIfNeeded: try reader.readInt32())
                }
                let animation: [Float]? = (trackIndex >= 0 && trackIndex < tracks.count) ? tracks[trackIndex] : nil
                parts.append(
                    Part(
                        texture: textureIndex,
                        animation: animation,
                        additive: additive,
                        xyz: xyz,
                        uv: uv,
                        colors: colors,
                        indices: indices
                    )
                )
            }
            models[id] = Model(units: units, parts: parts)
        }

        let bandCount = Int(try reader.readInt32())
        guard bandCount >= 0 else { throw ChartArtError.invalidData("band count") }
        var bands: [Int] = []
        bands.reserveCapacity(bandCount)
        for _ in 0..<bandCount {
            bands.append(Int(try reader.readInt32()))
        }

        let hud = try HudArt(reader: &reader)

        // DataInputStream.read() == -1 in Kotlin means end of stream.
        guard reader.remaining == 0 else {
            throw ChartArtError.invalidData("CHA5 trailing bytes: \(reader.remaining)")
        }

        return ChartArt(
            models: models,
            textures: textures,
            bands: bands,
            stage: stage,
            jacket: jacket,
            hud: hud,
            hit: hit,
            textureBytes: inflated
        )
    }
}
