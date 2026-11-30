import CoreGraphics

/// Logical geometry of the exported Best 50 poster.
///
/// Mirrors `web-preview/b50/DESIGN.md` §2 and the Android exporter's constants. The canvas is
/// laid out at 1460 logical points and rasterised at `outputWidth / width` (3840 PNG pixels).
enum BestTablePosterLayout {
    static let width: CGFloat = 1460
    static let outputWidth: CGFloat = 3840
    static let padding: CGFloat = 44
    static let columns = 5
    static let cardSpacing: CGFloat = 12
    static let cardWidth: CGFloat = (width - padding * 2 - cardSpacing * CGFloat(columns - 1)) / CGFloat(columns)
    static let cardHeight: CGFloat = 108
    static let jacketSize: CGFloat = 80
    /// Height of the header content above the hairline; the background block itself ends at the
    /// hairline when no filter is applied, so the distribution legend keeps a 12 pt bottom margin.
    static let headerHeight: CGFloat = 220
    /// Hairline that separates the header content from the filter summary.
    static let filterTop: CGFloat = 228
    /// Bottom of the header block when the filter summary is drawn.
    static let filterBottom: CGFloat = 292
    static let sectionHeaderHeight: CGFloat = 76
    static let footerHeight: CGFloat = 100
    /// Height reserved for the two-line empty state.
    static let emptyStateHeight: CGFloat = 240

    static var outputScale: CGFloat { outputWidth / width }

    /// The filter summary band only exists when a filter is applied; without it the header block
    /// ends on the hairline at 228 and the sections move up with it, so the legend keeps the same
    /// 12 pt breathing room the 165 rule leaves above the distribution block
    /// (`poster.js` `headerBlockBottom()`).
    static func headerBlockBottom(hasFilter: Bool) -> CGFloat {
        hasFilter ? filterBottom : filterTop
    }

    /// First section header's top edge, 24 pt below the header block.
    static func sectionsTop(hasFilter: Bool) -> CGFloat {
        headerBlockBottom(hasFilter: hasFilter) + 24
    }

    static func rows(_ count: Int) -> Int { (count + columns - 1) / columns }

    /// Section header plus its card rows and the 12 pt gap below them.
    static func sectionHeight(_ count: Int) -> CGFloat {
        guard count > 0 else { return 0 }
        return sectionHeaderHeight + CGFloat(rows(count)) * (cardHeight + cardSpacing) + 12
    }

    /// `316 + Σ(76 + rows×120 + 12) + 100`, or `316 + 240 + 100` when nothing was recorded;
    /// 64 pt shorter in both cases without a filter summary (a 20 + 30 poster is 1728 pt).
    static func height(_ sectionCounts: [Int], hasFilter: Bool) -> CGFloat {
        let top = sectionsTop(hasFilter: hasFilter)
        guard sectionCounts.contains(where: { $0 > 0 }) else {
            return top + emptyStateHeight + footerHeight
        }
        return top + sectionCounts.reduce(0) { $0 + sectionHeight($1) } + footerHeight
    }
}
