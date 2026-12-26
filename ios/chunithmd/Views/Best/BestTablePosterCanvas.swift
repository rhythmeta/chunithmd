import CoreGraphics
import Foundation

/// Core Graphics painter for the exported Best 50 poster.
///
/// Direct translation of `web-preview/b50/poster.js`: the same logical coordinates, baselines and
/// ink-box centring, so the iOS PNG lines up with the Android exporter pixel for pixel.
struct BestTablePosterCanvas: PosterCanvas {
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

    // MARK: - Formatting

    /// Fixed-point text with a dot decimal separator, like the prototype's `toFixed`.
    func decimal(_ value: Double, places: Int) -> String {
        String(format: "%.\(places)f", value)
    }

    /// Rounded, en-US grouped integer for scores (matches Android's `%,d`).
    func groupedInteger(_ value: Double) -> String {
        Int(value.rounded()).formatted(.number.grouping(.automatic).locale(Locale(identifier: "en_US")))
    }
}

extension BestTablePosterCanvas {
    /// Rasterises the poster at `scale` device pixels per logical point (3840 px wide by default).
    static func render(
        document: BestTablePosterDocument,
        palette: BestTablePosterPalette,
        scale: CGFloat = BestTablePosterLayout.outputScale
    ) -> CGImage? {
        guard let context = makeContext(
            width: BestTablePosterLayout.width, height: document.height, scale: scale
        ) else { return nil }
        var canvas = BestTablePosterCanvas(context: context, document: document, palette: palette)
        canvas.draw()
        return context.makeImage()
    }
}
