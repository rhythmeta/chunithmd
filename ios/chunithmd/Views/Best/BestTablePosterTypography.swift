import CoreGraphics
import CoreText
import Foundation

/// Font construction and glyph measurement for the poster canvas.
///
/// Latin and digits use the bundled variable Sora (`Sora.ttf`, registered through `UIAppFonts`);
/// its `wght` axis takes the design's 400 … 800 weights directly. CJK glyphs fall back to the
/// system face through Core Text's cascade, matching the prototype's font stack.
struct BestTablePosterTypography {
    /// PostScript name of the bundled variable face; `Sora-Bold` is not bundled.
    private static let soraName = "Sora-Regular" as CFString
    /// OpenType `wght` axis tag.
    private static let weightAxis = NSNumber(value: 0x77676874)
    /// Colour only ever affects drawing, so measurement can use any opaque ink.
    private static let measuringInk = CGColor(gray: 0, alpha: 1)

    private var fonts: [String: CTFont] = [:]

    mutating func font(size: CGFloat, weight: Int) -> CTFont {
        let key = "\(size)-\(weight)"
        if let cached = fonts[key] { return cached }
        let descriptor = CTFontDescriptorCreateWithAttributes([
            kCTFontNameAttribute: Self.soraName,
            kCTFontVariationAttribute: [Self.weightAxis: NSNumber(value: weight)],
        ] as CFDictionary)
        let font = CTFontCreateWithFontDescriptor(descriptor, size, nil)
        fonts[key] = font
        return font
    }

    /// Typographic advance width. `tracking` is kerning between characters, and — exactly like
    /// canvas `letterSpacing` in the prototype — the last character's kern is part of the width.
    mutating func measure(_ value: String, size: CGFloat, weight: Int, tracking: CGFloat = 0) -> CGFloat {
        let line = makeLine(value, size: size, weight: weight, tracking: tracking)
        return CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
    }

    /// Glyph ink box relative to the baseline: `maxY` above it, `minY` below it.
    mutating func inkBounds(_ value: String, size: CGFloat, weight: Int) -> CGRect {
        let line = makeLine(value, size: size, weight: weight)
        return CTLineGetBoundsWithOptions(line, .useGlyphPathBounds)
    }

    private mutating func makeLine(
        _ value: String, size: CGFloat, weight: Int, tracking: CGFloat = 0
    ) -> CTLine {
        let attributes: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): font(size: size, weight: weight),
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): Self.measuringInk,
            NSAttributedString.Key(kCTKernAttributeName as String): tracking,
        ]
        return CTLineCreateWithAttributedString(NSAttributedString(string: value, attributes: attributes))
    }
}
