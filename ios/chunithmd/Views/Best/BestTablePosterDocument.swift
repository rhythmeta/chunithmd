import CoreGraphics
import Foundation

/// Everything the poster draws, resolved from the shared Best-table models.
///
/// The canvas only understands poster vocabulary (captions, difficulties, badges), which keeps it
/// a pure Core Graphics renderer; `BestTableImageExporter` maps the shared framework types onto it.
struct BestTablePosterDocument {
    let playerName: String
    let version: String
    let serverLabel: String
    let rating: Double
    let date: Date
    let avatar: CGImage?
    let labels: Labels
    /// Both sections always exist; an empty one is skipped when drawing but still feeds the header.
    let newSection: Section
    let oldSection: Section
    /// Difficulty filters active in the Best table, in poster order (BASIC → ULTIMA).
    /// Empty means no filter: the summary block is not drawn and the header ends on the 228 hairline.
    let filterDifficulties: [BestTablePosterDifficulty]

    var sections: [Section] { [newSection, oldSection] }
    var filledSections: [Section] { sections.filter { !$0.entries.isEmpty } }
    var entryCount: Int { sections.reduce(0) { $0 + $1.entries.count } }
    var hasFilter: Bool { !filterDifficulties.isEmpty }
    /// Bottom of the header wash, and the top of the first section header.
    var headerBlockBottom: CGFloat { BestTablePosterLayout.headerBlockBottom(hasFilter: hasFilter) }
    var sectionsTop: CGFloat { BestTablePosterLayout.sectionsTop(hasFilter: hasFilter) }
    var height: CGFloat { BestTablePosterLayout.height(sections.map(\.entries.count), hasFilter: hasFilter) }
    /// `version · server`, shared by the header subtitle and the footer's right column.
    var versionLine: String {
        [version, serverLabel].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    /// Localised captions, resolved once by the exporter.
    struct Labels {
        let playerRating: String
        let filterSummary: String
        let difficulty: String
        let rankDistribution: String
        let constantDistribution: String
        let emptyTitle: String
        let emptyDescription: String
    }

    struct Section {
        /// Rose marks the current version's charts, green marks everything older.
        enum Kind { case new, old }

        let kind: Kind
        let badge: String
        let title: String
        let caption: String
        /// Configured slot count; empty slots count as zero Rating in the section average.
        let slots: Int
        let entries: [Entry]
    }

    struct Entry {
        let title: String
        let difficulty: BestTablePosterDifficulty
        let constant: Double
        let score: Int
        /// Recomputed from the score so a stale imported rank can never reach the poster.
        let rank: String
        let rating: Double
        let jacket: CGImage?
        let badges: [Badge]
    }

    /// One CLEAR / FULL COMBO / FULL CHAIN pill.
    struct Badge {
        let text: String
        let foreground: CGColor
        /// `nil` draws the outlined pill used for FULL CHAIN.
        let background: CGColor?
    }
}

/// Difficulty tint identity of the poster (`DESIGN.md` §5.6).
enum BestTablePosterDifficulty: String, CaseIterable {
    case basic
    case advanced
    case expert
    case master
    case ultima

    var label: String { rawValue.uppercased() }

    /// Wire values are lowercase; unknown entries fall back to MASTER like the prototype.
    static func named(_ value: String) -> BestTablePosterDifficulty {
        BestTablePosterDifficulty(rawValue: value.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
            ?? .master
    }
}
