import CoreGraphics
import CoreText
import Foundation

/// Horizontal placement of a text line relative to its anchor x.
enum BestTablePosterTextAlignment {
    case left
    case center
    case right
}

/// Core Graphics painter for the exported Best 50 poster.
///
/// Direct translation of `web-preview/b50/poster.js`: the same logical coordinates, baselines and
/// ink-box centring, so the iOS PNG lines up with the Android exporter pixel for pixel.
struct BestTablePosterCanvas {
    let context: CGContext
    let document: BestTablePosterDocument
    let palette: BestTablePosterPalette
    var typography = BestTablePosterTypography()

    /// Paints the whole canvas. The context must already be scaled to logical points with y down.
    mutating func draw() {
        context.setFillColor(palette.background)
        context.fill(CGRect(x: 0, y: 0, width: BestTablePosterLayout.width, height: document.height))
        drawHeader()
        drawFilterSummary()
        drawHeaderRings()
        var top = document.sectionsTop
        for section in document.filledSections {
            drawSection(section, top: top)
            top += BestTablePosterLayout.sectionHeight(section.entries.count)
        }
        if document.filledSections.isEmpty {
            drawEmptyState()
        }
        drawFooter()
    }

    // MARK: - Text

    /// Draws one line of text on the given baseline and returns its drawn width.
    ///
    /// `maxWidth` truncates with an ellipsis like the prototype's `drawText`; `gradient` paints the
    /// glyphs through a linear gradient and `stripe` through the shared ULTIMA bands.
    @discardableResult
    mutating func text(
        _ value: String,
        x: CGFloat,
        baseline: CGFloat,
        size: CGFloat,
        color: CGColor,
        weight: Int = 400,
        alignment: BestTablePosterTextAlignment = .left,
        tracking: CGFloat = 0,
        maxWidth: CGFloat? = nil,
        gradient: [CGColor]? = nil,
        stripe: Bool = false
    ) -> CGFloat {
        var line = makeLine(value, size: size, weight: weight, color: color, tracking: tracking)
        var lineWidth = width(of: line)
        if let maxWidth {
            guard maxWidth > 0 else { return 0 }
            if lineWidth > maxWidth {
                let token = makeLine("…", size: size, weight: weight, color: color)
                guard let truncated = CTLineCreateTruncatedLine(line, Double(maxWidth), .end, token) else { return 0 }
                line = truncated
                lineWidth = width(of: truncated)
            }
        }
        let left: CGFloat = switch alignment {
        case .left: x
        case .center: x - lineWidth / 2
        case .right: x - lineWidth
        }
        context.saveGState()
        context.translateBy(x: left, y: baseline)
        context.scaleBy(x: 1, y: -1)
        context.textMatrix = .identity
        context.textPosition = .zero
        if stripe {
            drawStripeLine(line, width: lineWidth)
        } else if let gradient {
            drawGradientLine(line, width: lineWidth, size: size, gradient: gradient)
        } else {
            CTLineDraw(line, context)
        }
        context.restoreGState()
        return lineWidth
    }

    /// Glyph ink ascent above the baseline, used for the section header's value group.
    mutating func inkAscent(_ value: String, size: CGFloat, weight: Int) -> CGFloat {
        typography.inkBounds(value, size: size, weight: weight).maxY
    }

    /// Glyph ink descent below the baseline.
    mutating func inkDescent(_ value: String, size: CGFloat, weight: Int) -> CGFloat {
        -typography.inkBounds(value, size: size, weight: weight).minY
    }

    /// Vertical centre of the glyph ink relative to the baseline; baseline + this centres the ink.
    mutating func inkMidY(_ value: String, size: CGFloat, weight: Int) -> CGFloat {
        typography.inkBounds(value, size: size, weight: weight).midY
    }

    private mutating func makeLine(
        _ value: String, size: CGFloat, weight: Int, color: CGColor, tracking: CGFloat = 0
    ) -> CTLine {
        let attributes: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): typography.font(size: size, weight: weight),
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): color,
            NSAttributedString.Key(kCTKernAttributeName as String): tracking,
        ]
        return CTLineCreateWithAttributedString(NSAttributedString(string: value, attributes: attributes))
    }

    private func width(of line: CTLine) -> CGFloat {
        CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
    }

    private func drawGradientLine(_ line: CTLine, width: CGFloat, size: CGFloat, gradient: [CGColor]) {
        guard let shading = CGGradient(
            colorsSpace: BestTablePosterPalette.colorSpace, colors: gradient as CFArray, locations: nil
        ) else { return }
        context.setTextDrawingMode(.clip)
        CTLineDraw(line, context)
        context.drawLinearGradient(
            shading,
            start: CGPoint(x: 0, y: size * 0.9),
            end: CGPoint(x: max(width, 1), y: 0),
            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
        )
    }

    private func drawStripeLine(_ line: CTLine, width: CGFloat) {
        let end = CGPoint(x: max(width, 1), y: 0)
        guard let shading = stripeGradient(from: .zero, to: end) else { return }
        context.setTextDrawingMode(.clip)
        CTLineDraw(line, context)
        context.drawLinearGradient(
            shading, start: .zero, end: end, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
        )
    }

    // MARK: - Shapes

    func fillRoundedRect(_ rect: CGRect, color: CGColor, radius: CGFloat = 0) {
        context.setFillColor(color)
        context.addPath(roundedPath(rect, radius: radius))
        context.fillPath()
    }

    func strokeRoundedRect(_ rect: CGRect, color: CGColor, radius: CGFloat, lineWidth: CGFloat = 0.8) {
        context.setStrokeColor(color)
        context.setLineWidth(lineWidth)
        context.addPath(roundedPath(rect, radius: radius))
        context.strokePath()
    }

    func fillCircle(center: CGPoint, radius: CGFloat, color: CGColor) {
        context.setFillColor(color)
        context.fillEllipse(in: CGRect(
            x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2
        ))
    }

    func strokeLine(from start: CGPoint, to end: CGPoint, color: CGColor, width: CGFloat = 1) {
        context.setStrokeColor(color)
        context.setLineWidth(width)
        context.move(to: start)
        context.addLine(to: end)
        context.strokePath()
    }

    /// ULTIMA's repeating black/crimson bands, built like the Android repeated linear gradient.
    func fillStripeRoundedRect(_ rect: CGRect, radius: CGFloat) {
        let start = CGPoint(x: rect.minX, y: rect.maxY)
        let end = CGPoint(x: rect.minX + max(rect.width, rect.height), y: rect.minY)
        guard let gradient = stripeGradient(from: start, to: end) else { return }
        context.saveGState()
        context.addPath(roundedPath(rect, radius: radius))
        context.clip()
        context.drawLinearGradient(
            gradient, start: start, end: end, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
        )
        context.restoreGState()
    }

    func alpha(_ color: CGColor, _ value: CGFloat) -> CGColor { color.copy(alpha: value) ?? color }

    // MARK: - Images

    /// Draws an image upright, filling `rect` completely and cropping the overflow (cover fit).
    func drawImageCover(_ image: CGImage, in rect: CGRect) {
        let scale = max(rect.width / CGFloat(image.width), rect.height / CGFloat(image.height))
        context.saveGState()
        context.translateBy(x: rect.midX, y: rect.midY)
        context.scaleBy(x: scale, y: -scale)
        context.draw(image, in: CGRect(
            x: -CGFloat(image.width) / 2,
            y: -CGFloat(image.height) / 2,
            width: CGFloat(image.width),
            height: CGFloat(image.height)
        ))
        context.restoreGState()
    }

    // MARK: - Formatting

    /// Fixed-point text with a dot decimal separator, like the prototype's `toFixed`.
    func decimal(_ value: Double, places: Int) -> String {
        String(format: "%.\(places)f", value)
    }

    /// Rounded, en-US grouped integer for scores (matches Android's `%,d`).
    func groupedInteger(_ value: Double) -> String {
        Int(value.rounded()).formatted(.number.grouping(.automatic).locale(Locale(identifier: "en_US")))
    }

    func dateText(_ date: Date) -> String {
        date.formatted(Self.dateStyle)
    }

    private static let dateStyle = Date.VerbatimFormatStyle(
        format: "\(year: .defaultDigits).\(month: .twoDigits).\(day: .twoDigits)",
        timeZone: .current,
        calendar: Calendar(identifier: .gregorian)
    )

    // MARK: - Private helpers

    private func roundedPath(_ rect: CGRect, radius: CGFloat) -> CGPath {
        CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil)
    }

    private func stripeGradient(from start: CGPoint, to end: CGPoint) -> CGGradient? {
        CGGradient(
            colorsSpace: BestTablePosterPalette.colorSpace,
            colors: BestTablePosterPalette.ultimaStops.map(\.color) as CFArray,
            locations: BestTablePosterPalette.ultimaStops.map(\.location)
        )
    }
}

extension BestTablePosterCanvas {
    /// Rasterises the poster at `scale` device pixels per logical point (3840 px wide by default).
    static func render(
        document: BestTablePosterDocument,
        palette: BestTablePosterPalette,
        scale: CGFloat = BestTablePosterLayout.outputScale
    ) -> CGImage? {
        let pixelWidth = Int((BestTablePosterLayout.width * scale).rounded())
        let pixelHeight = Int((document.height * scale).rounded())
        guard let context = CGContext(
            data: nil,
            width: pixelWidth,
            height: pixelHeight,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: BestTablePosterPalette.colorSpace,
            // The poster is fully opaque (the background is filled first), so an RGBX bitmap is
            // enough; libwebp then reads it directly instead of re-drawing a straight-alpha copy.
            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ) else { return nil }
        context.setShouldAntialias(true)
        context.interpolationQuality = .high
        context.translateBy(x: 0, y: CGFloat(pixelHeight))
        context.scaleBy(x: scale, y: -scale)
        var canvas = BestTablePosterCanvas(context: context, document: document, palette: palette)
        canvas.draw()
        return context.makeImage()
    }
}
