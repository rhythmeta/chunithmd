import CoreGraphics
import Foundation
import SwiftUI

// HUD overlay drawn with SwiftUI GraphicsContext from the decoded CHA4 HUD sprites and
// ImageIO atlases. Port of the Android ChartHud (sprite groups, digit layout, cover quads,
// WE tag gradient, player name, rating tier gradient, title/artist, clipped slots).

nonisolated struct ChartHudState: Equatable, Sendable {
    var title: String = ""
    var artist: String = ""
    var level: String = ""
    var difficulty: Int = 0
    var speedRow: Int = 0
    var mirror: Bool = false
    var combo: Int = 0
    var score: Int = 0
    var playerName: String = ""
    var playerRating: Double = 0
}

/// Rating tier colors shared with the Android `PlayerRatingColors.kt` HUD material.
nonisolated enum ChartHudPalette {
    /// 0xRRGGBB tier color for the CHUNITHM 0-17 rating scale.
    static func tierColor(_ rating: Double) -> UInt32 {
        if rating >= 16.0 { return 0xFF6100 }
        if rating >= 15.25 { return 0xE5E4E2 }
        if rating >= 14.50 { return 0xFFD700 }
        if rating >= 13.25 { return 0xC0C0C0 }
        if rating >= 12.00 { return 0xCD7F32 }
        if rating >= 10.00 { return 0xD084FF }
        if rating >= 7.00 { return 0xFF5E5E }
        if rating >= 4.00 { return 0xFF9500 }
        return 0x46D246
    }

    private static func themed(_ rgb: UInt32, darkTheme: Bool) -> UInt32 {
        if darkTheme { return rgb }
        let red = (rgb >> 16) & 0xFF
        let green = (rgb >> 8) & 0xFF
        let blue = rgb & 0xFF
        let r = UInt32((Double(red) * 0.72).rounded())
        let g = UInt32((Double(green) * 0.72).rounded())
        let b = UInt32((Double(blue) * 0.72).rounded())
        return (min(r, 255) << 16) | (min(g, 255) << 8) | min(b, 255)
    }

    /// Returns the gradient stop colors and whether they run vertically.
    static func gradient(_ rating: Double, darkTheme: Bool) -> (colors: [UInt32], vertical: Bool) {
        let raw: [UInt32]
        let vertical: Bool
        if rating >= 16.0 {
            raw = [0xFF5E5E, 0xFFBA5E, 0xFFF75E, 0x5EFF5E, 0x5EBAFF, 0xBA5EFF, 0xFF5EBA]
            vertical = false
        } else if rating >= 15.25 {
            raw = [0xD3D3D3, 0xFFFFFF, 0xD3D3D3]
            vertical = false
        } else if rating >= 14.50 {
            raw = [0xFFD700, 0xFFA500]
            vertical = true
        } else {
            let color = tierColor(rating)
            raw = [color, color]
            vertical = false
        }
        return (raw.map { themed($0, darkTheme: darkTheme) }, vertical)
    }

    static func color(_ rgb: UInt32) -> Color {
        Color(
            red: Double((rgb >> 16) & 0xFF) / 255.0,
            green: Double((rgb >> 8) & 0xFF) / 255.0,
            blue: Double(rgb & 0xFF) / 255.0
        )
    }
}

/// Draws one HUD frame into a SwiftUI canvas. Holds only immutable decoded art + caches.
@MainActor
final class ChartHudRenderer {
    private enum TextAlignment {
        case left
        case center
        case right
    }

    private let hud: HudArt
    private let jacket: CGImage?
    private let digitImages: [[CGImage]]
    private let justiceGlyphs: [CGImage]
    private let weTile: CGImage?

    private static let justiceCriticalColor = (r: UInt8(0xF0), g: UInt8(0xCA), b: UInt8(0x22))
    private static let inkDark = Color(red: 23.0 / 255.0, green: 23.0 / 255.0, blue: 23.0 / 255.0)

    init(hud: HudArt, jacket: CGImage?) {
        self.hud = hud
        self.jacket = jacket
        let placeholder = ChartImageDecoder.transparentImage()
        digitImages = hud.digits.map { digits in
            digits.glyphs.map { $0.image }
        }
        if hud.digits.count > 3 {
            let tint = ChartHudRenderer.justiceCriticalColor
            justiceGlyphs = hud.digits[3].glyphs.map { sprite in
                ChartHudRenderer.tintedImage(sprite.image, red: tint.r, green: tint.g, blue: tint.b) ?? placeholder
            }
        } else {
            justiceGlyphs = []
        }
        weTile = ChartHudRenderer.makeWETagTile()
    }

    // MARK: Drawing

    func draw(in context: GraphicsContext, size: CGSize, state: ChartHudState) {
        let sx = size.width / 1920
        let sy = size.height / 1080
        guard sx > 0, sy > 0 else { return }

        func rect(_ left: Float, _ top: Float, _ right: Float, _ bottom: Float) -> CGRect {
            CGRect(
                x: CGFloat(left) * sx, y: CGFloat(top) * sy,
                width: CGFloat(right - left) * sx, height: CGFloat(bottom - top) * sy
            )
        }
        func point(_ x: Float, _ y: Float) -> CGPoint {
            CGPoint(x: CGFloat(x) * sx, y: CGFloat(y) * sy)
        }

        // hud/scene primitive 298 occupies the same rectangle as fallback 297.
        context.fill(Path(rect(578, 36, 1342, 176)), with: .color(.black))

        if state.difficulty >= 0, state.difficulty < hud.difficulty.count {
            drawGroup(hud.difficulty[state.difficulty], in: context, sx: sx, sy: sy)
        }
        drawGroup(hud.fixed, in: context, sx: sx, sy: sy)
        if let jacket {
            context.draw(Image(decorative: jacket, scale: 1), in: rect(1373, 51, 1489, 167))
        }
        if state.speedRow >= 0, state.speedRow < hud.speed.count {
            drawGroup(hud.speed[state.speedRow], in: context, sx: sx, sy: sy)
        }
        let mirrorIndex = state.mirror ? 1 : 0
        if mirrorIndex < hud.mirror.count {
            drawGroup(hud.mirror[mirrorIndex], in: context, sx: sx, sy: sy)
        }
        if state.level.hasSuffix("+") {
            drawGroup(hud.plus, in: context, sx: sx, sy: sy)
        }

        // The preview only feeds a combo count into JUSTICE CRITICAL; the other three judgment
        // counts stay zero. Opaque black cover quads hide those labels entirely (and hide
        // JUSTICE CRITICAL too before the first note).
        let combo = max(state.combo, 0)
        let black = Color.black
        if combo == 0 {
            context.fill(Path(rect(580, 13, 830, 27)), with: .color(black))
        }
        context.fill(Path(rect(845, 13, 995, 27)), with: .color(black))
        context.fill(Path(rect(1017, 13, 1167, 27)), with: .color(black))
        context.fill(Path(rect(1190, 13, 1340, 27)), with: .color(black))

        let level = ChartHudRenderer.parseLevel(state.level)
        if let level, hud.digits.count > 0 {
            drawNumber(hud.digits[0], images: digitImages.first ?? [], value: level, in: context, sx: sx, sy: sy)
        } else if state.difficulty == 5, !state.level.isEmpty {
            // WORLD'S END has no numeric level: the level box shows the song's we_kanji tag.
            drawWETag(state.level, in: context, sx: sx, sy: sy)
        }
        if hud.digits.count > 1 {
            drawNumber(hud.digits[1], images: digitImages[1], value: combo, in: context, sx: sx, sy: sy)
        }
        if hud.digits.count > 2 {
            drawNumber(hud.digits[2], images: digitImages[2], value: max(state.score, 0), in: context, sx: sx, sy: sy)
        }
        if combo > 0, hud.digits.count > 3 {
            drawNumber(hud.digits[3], images: justiceGlyphs, value: combo, in: context, sx: sx, sy: sy)
        }

        // Left score section: fixed NEW COMER label, live player name and rating.
        drawDesignText(
            "NEW COMER", x: 349, baseline: 73, size: 20, bold: false,
            color: ChartHudRenderer.inkDark, align: .center, in: context, sx: sx, sy: sy
        )
        let fittedName = fitText(state.playerName, maxWidth: 220, size: 32, bold: true, in: context, sx: sx, sy: sy)
        context.drawLayer { layer in
            layer.clip(to: Path(rect(229, 77, 455, 135)))
            drawDesignText(
                fittedName, x: 235, baseline: 130, size: 32, bold: true,
                color: ChartHudRenderer.inkDark, align: .left, in: layer, sx: sx, sy: sy
            )
        }
        drawRating(state.playerRating, in: context, sx: sx, sy: sy)

        context.drawLayer { layer in
            layer.clip(to: Path(rect(1502, 120, 1850, 173)))
            drawDesignText(
                state.title, x: 1504, baseline: 141, size: 22, bold: false,
                color: ChartHudRenderer.inkDark, align: .left, in: layer, sx: sx, sy: sy
            )
            drawDesignText(
                state.artist, x: 1504, baseline: 164, size: 14, bold: false,
                color: ChartHudRenderer.inkDark, align: .left, in: layer, sx: sx, sy: sy
            )
        }
    }

    private func drawGroup(_ sprites: [HudArt.Sprite], in context: GraphicsContext, sx: CGFloat, sy: CGFloat) {
        for sprite in sprites {
            let dst = sprite.dst
            guard dst.width > 0, dst.height > 0 else { continue }
            let target = CGRect(
                x: dst.minX * sx, y: dst.minY * sy,
                width: dst.width * sx, height: dst.height * sy
            )
            context.draw(Image(decorative: sprite.image, scale: 1), in: target)
        }
    }

    private func drawNumber(
        _ digits: HudArt.Digits, images: [CGImage], value: Int,
        in context: GraphicsContext, sx: CGFloat, sy: CGFloat
    ) {
        guard !images.isEmpty else { return }
        digits.layout(value: value) { index, left, top, right, bottom in
            guard index >= 0, index < images.count else { return }
            let width = CGFloat(right - left) * sx
            let height = CGFloat(bottom - top) * sy
            guard width > 0, height > 0 else { return }
            let target = CGRect(x: CGFloat(left) * sx, y: CGFloat(top) * sy, width: width, height: height)
            context.draw(Image(decorative: images[index], scale: 1), in: target)
        }
    }

    private func makeText(_ string: String, size: Float, bold: Bool, sy: CGFloat) -> Text {
        Text(string).font(.system(size: CGFloat(size) * sy, weight: bold ? .bold : .regular))
    }

    private func measureWidth(
        _ string: String, size: Float, bold: Bool, in context: GraphicsContext, sy: CGFloat
    ) -> CGFloat {
        guard !string.isEmpty else { return 0 }
        let resolved = context.resolve(makeText(string, size: size, bold: bold, sy: sy))
        return resolved.measure(in: CGSize(width: 100000, height: 100000)).width
    }

    @discardableResult
    private func drawDesignText(
        _ string: String, x: Float, baseline: Float, size: Float, bold: Bool,
        color: Color = .black, align: TextAlignment = .left,
        in context: GraphicsContext, sx: CGFloat, sy: CGFloat
    ) -> CGSize {
        guard !string.isEmpty else { return .zero }
        let text = makeText(string, size: size, bold: bold, sy: sy).foregroundColor(color)
        let resolved = context.resolve(text)
        let measured = resolved.measure(in: CGSize(width: 100000, height: 100000))
        guard measured.width > 0, measured.height > 0 else { return measured }
        let ascent = resolved.firstBaseline(in: measured)
        let anchor: UnitPoint
        switch align {
        case .left: anchor = .topLeading
        case .center: anchor = .top
        case .right: anchor = .topTrailing
        }
        context.draw(
            resolved,
            at: CGPoint(x: CGFloat(x) * sx, y: CGFloat(baseline) * sy - ascent),
            anchor: anchor
        )
        return measured
    }

    private func fitText(
        _ text: String, maxWidth: Float, size: Float, bold: Bool,
        in context: GraphicsContext, sx: CGFloat, sy: CGFloat
    ) -> String {
        guard !text.isEmpty else { return text }
        let limit = CGFloat(maxWidth) * sx
        if measureWidth(text, size: size, bold: bold, in: context, sy: sy) <= limit { return text }
        let ellipsis = "…"
        let characters = Array(text)
        var end = characters.count
        while end > 1 {
            let candidate = String(characters[0..<end]) + ellipsis
            if measureWidth(candidate, size: size, bold: bold, in: context, sy: sy) <= limit {
                return candidate
            }
            end -= 1
        }
        return String(characters[0..<max(end, 1)]) + ellipsis
    }

    private static func parseLevel(_ level: String) -> Int? {
        let base = level.hasSuffix("+") ? String(level.dropLast()) : level
        guard !base.isEmpty else { return nil }
        return Int(base)
    }

    /// Player rating with the tier material (0.72-scaled colors, gold->orange vertical gradient
    /// for the 14.50..15.24 tier, horizontal for the others).
    private func drawRating(_ rating: Double, in context: GraphicsContext, sx: CGFloat, sy: CGFloat) {
        let text = String(format: "%.2f", rating)
        let fontText = Text(text).font(.system(size: 20 * sy, weight: .bold))
        let probe = context.resolve(fontText)
        let measured = probe.measure(in: CGSize(width: 10000, height: 10000))
        let ascent = probe.firstBaseline(in: measured)
        let descent = max(measured.height - ascent, 0)
        let baselineY = 163 * sy
        let gradient = ChartHudPalette.gradient(rating, darkTheme: false)
        let colors = gradient.colors.map { ChartHudPalette.color($0) }
        let shading: GraphicsContext.Shading
        if gradient.vertical {
            shading = .linearGradient(
                Gradient(colors: colors),
                startPoint: CGPoint(x: 0, y: baselineY - ascent),
                endPoint: CGPoint(x: 0, y: baselineY + descent)
            )
        } else {
            shading = .linearGradient(
                Gradient(colors: colors),
                startPoint: CGPoint(x: 220 * sx, y: 0),
                endPoint: CGPoint(x: 220 * sx + measured.width, y: 0)
            )
        }
        var resolved = context.resolve(fontText)
        resolved.shading = shading
        context.draw(resolved, at: CGPoint(x: 220 * sx, y: baselineY - ascent), anchor: .topLeading)
    }

    /// WORLD'S END level tag: bold 40pt text filled with the 40x40 four-corner gradient tile the
    /// reference HUD scene uses, clipped to the level box.
    private func drawWETag(_ level: String, in context: GraphicsContext, sx: CGFloat, sy: CGFloat) {
        let fitted = fitText(level, maxWidth: 84, size: 40, bold: true, in: context, sx: sx, sy: sy)
        guard !fitted.isEmpty else { return }
        let fontText = Text(fitted).font(.system(size: 40 * sy, weight: .bold))
        let probe = context.resolve(fontText)
        let measured = probe.measure(in: CGSize(width: 1000, height: 1000))
        let ascent = probe.firstBaseline(in: measured)
        let descent = max(measured.height - ascent, 0)
        var resolved = probe
        if let tile = weTile {
            resolved.shading = .tiledImage(
                Image(decorative: tile, scale: 1),
                origin: CGPoint(x: 1780 * sx, y: 73 * sy),
                scale: sy
            )
        } else {
            resolved.shading = .color(ChartHudPalette.color(0xC20E7E))
        }
        // Android: baseline = 73 + 20 - (ascent + descent) / 2 with ascent negative and descent
        // positive, i.e. the line box is centred on the 40-unit tile.
        let topY = (73 + 20) * sy - (ascent + descent) / 2
        let clipRect = CGRect(
            x: 1752 * sx, y: 62 * sy,
            width: CGFloat(1846 - 1752) * sx, height: CGFloat(120 - 62) * sy
        )
        context.drawLayer { layer in
            layer.clip(to: Path(clipRect))
            layer.draw(resolved, at: CGPoint(x: 1800 * sx, y: topY), anchor: .top)
        }
    }

    // MARK: Offscreen helpers

    /// Porter-Duff SRC_IN tint: keep glyph alpha, replace color (JUSTICE CRITICAL digits).
    private static func tintedImage(_ image: CGImage, red: UInt8, green: UInt8, blue: UInt8) -> CGImage? {
        let width = image.width
        let height = image.height
        guard width > 0, height > 0 else { return nil }
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let info = CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
        let drew: Bool = bytes.withUnsafeMutableBytes { raw in
            guard let base = raw.baseAddress,
                  let context = CGContext(
                      data: base, width: width, height: height, bitsPerComponent: 8,
                      bytesPerRow: width * 4, space: colorSpace, bitmapInfo: info
                  ) else { return false }
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            context.setBlendMode(.sourceIn)
            context.setFillColor(
                red: CGFloat(red) / 255.0, green: CGFloat(green) / 255.0, blue: CGFloat(blue) / 255.0, alpha: 1
            )
            context.fill(CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drew, let provider = CGDataProvider(data: Data(bytes) as CFData) else { return nil }
        return CGImage(
            width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32,
            bytesPerRow: width * 4, space: colorSpace,
            bitmapInfo: CGBitmapInfo(rawValue: info),
            provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent
        )
    }

    /// 40x40 tile with the four HUD tag corner colors, interpolated across the shared
    /// top-right to bottom-left diagonal (triangles 0-1-2 and 0-2-3).
    private static func makeWETagTile() -> CGImage? {
        let size = 40
        let topRight = (r: Float(0xC2), g: Float(0x0E), b: Float(0x7E))
        let topLeft = (r: Float(0x1F), g: Float(0x85), b: Float(0x14))
        let bottomLeft = (r: Float(0xAC), g: Float(0xB0), b: Float(0x00))
        let bottomRight = (r: Float(0x28), g: Float(0x48), b: Float(0x9E))
        var bytes = [UInt8](repeating: 255, count: size * size * 4)
        for y in 0..<size {
            for x in 0..<size {
                let px = Float(x) + 0.5
                let py = Float(y) + 0.5
                var red: Float
                var green: Float
                var blue: Float
                if px + py <= 40 {
                    let w0 = px / 40
                    let w2 = py / 40
                    let w1 = 1 - w0 - w2
                    red = w0 * topRight.r + w1 * topLeft.r + w2 * bottomLeft.r
                    green = w0 * topRight.g + w1 * topLeft.g + w2 * bottomLeft.g
                    blue = w0 * topRight.b + w1 * topLeft.b + w2 * bottomLeft.b
                } else {
                    let w3 = (px + py - 40) / 40
                    let w2 = 1 - px / 40
                    let w0 = (40 - py) / 40
                    red = w0 * topRight.r + w2 * bottomLeft.r + w3 * bottomRight.r
                    green = w0 * topRight.g + w2 * bottomLeft.g + w3 * bottomRight.g
                    blue = w0 * topRight.b + w2 * bottomLeft.b + w3 * bottomRight.b
                }
                let index = (y * size + x) * 4
                bytes[index] = UInt8(min(max(red.rounded(), 0), 255))
                bytes[index + 1] = UInt8(min(max(green.rounded(), 0), 255))
                bytes[index + 2] = UInt8(min(max(blue.rounded(), 0), 255))
                bytes[index + 3] = 255
            }
        }
        guard let provider = CGDataProvider(data: Data(bytes) as CFData) else { return nil }
        return CGImage(
            width: size, height: size, bitsPerComponent: 8, bitsPerPixel: 32,
            bytesPerRow: size * 4, space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue),
            provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent
        )
    }
}
