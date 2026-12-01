import CoreGraphics

/// Logical geometry of the exported constant-table poster.
///
/// Mirrors `web-preview/constant-table/DESIGN.md` and the Android exporter. The canvas is laid
/// out at 1460 logical points and rasterised at 3840 px wide; the height depends on the number of
/// constant groups, and the scale is capped so a very long range cannot exhaust memory.
enum ConstantTablePosterLayout {
    static let width: CGFloat = 1460
    static let outputWidth: CGFloat = 3840
    /// WebP (and Core Graphics) cannot encode or allocate images past these limits.
    static let maxWebPEdge: CGFloat = 16383
    static let maxOutputPixels: CGFloat = 56_000_000

    static let columns = 12
    static let jacketSize: CGFloat = 94
    static let columnPitch: CGFloat = 104.5
    static let gridLeft: CGFloat = 172

    static let filterGap: CGFloat = 28
    static let footerHeight: CGFloat = 88
    static let emptyStateHeight: CGFloat = 195

    static var rightEdge: CGFloat { width - 44 }

    static func rowHeight(includesScores: Bool) -> CGFloat { includesScores ? 165 : 129 }

    static func sectionHeight(count: Int, includesScores: Bool) -> CGFloat {
        ceil(CGFloat(count) / CGFloat(columns)) * rowHeight(includesScores: includesScores) + 28
    }

    /// 4K for a usual table, reduced only when the range is so long that the bitmap would exceed
    /// the 16K edge or the ~224 MB ARGB budget the Android exporter also uses.
    static func outputScale(height: CGFloat) -> CGFloat {
        min(outputWidth / width, maxWebPEdge / height, sqrt(maxOutputPixels / (width * height)))
    }
}
