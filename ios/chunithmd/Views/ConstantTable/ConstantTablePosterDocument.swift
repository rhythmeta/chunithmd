import CoreGraphics
import Foundation
import Shared

/// Everything one constant-table poster draws, resolved from the shared models.
///
/// The canvas only understands poster geometry and the shared entry vocabulary, keeping the
/// renderer independent from the screen's Miuix/SwiftUI list.
struct ConstantTablePosterDocument {
    let worldsEnd: Bool
    let rangeLabel: String
    let versionLine: String
    let date: Date
    let includesScores: Bool
    let sections: [ConstantTableSection]
    let stats: ConstantTablePosterStats
    /// Active filter summary already wrapped into rows by `ConstantTablePosterFilterLayout`.
    let filterLines: [[ConstantTablePosterFilter]]
    /// x of the first filter item; leaves room for the `筛选谱面` title in every language.
    let filterLeft: CGFloat
    let labels: Labels

    var entries: [ConstantTableEntry] { sections.flatMap(\.entries) }

    /// `rangeLabel` is the shared `15~16` / `14.9~15.9`; poster typography uses an en dash.
    var rangeText: String { rangeLabel.replacingOccurrences(of: "~", with: "–") }

    var headerHeight: CGFloat {
        filterLines.isEmpty ? 248 : 304 + CGFloat(filterLines.count - 1) * 19
    }

    var sectionsTop: CGFloat { headerHeight + 26 }

    var height: CGFloat {
        sectionsTop
            + sections.reduce(0) {
                $0 + ConstantTablePosterLayout.sectionHeight(
                    count: $1.entries.count,
                    includesScores: includesScores
                )
            }
            + (sections.isEmpty ? ConstantTablePosterLayout.emptyStateHeight : 0)
            + ConstantTablePosterLayout.footerHeight
    }

    /// Localised captions, resolved once by the exporter.
    struct Labels {
        let title: String
        let charts: String
        let groups: String
        let songs: String
        let generated: String
        let played: String
        let ranks: String
        let combo: String
        let chain: String
        let difficulty: String
        let filters: String
        let unplayed: String
        let noScores: String
        let empty: String
    }
}
