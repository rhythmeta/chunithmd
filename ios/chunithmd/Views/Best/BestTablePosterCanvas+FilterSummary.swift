import CoreGraphics

extension BestTablePosterCanvas {
    /// Filter summary: the header block's second half, separated by a hairline only.
    ///
    /// The whole block — hairline included — exists only while a filter is applied; otherwise the
    /// header block ends on the hairline at 228 and the sections start at 252 (`DESIGN.md` §3.2).
    mutating func drawFilterSummary() {
        guard document.hasFilter else { return }
        let width = BestTablePosterLayout.width
        strokeLine(from: CGPoint(x: BestTablePosterLayout.padding, y: BestTablePosterLayout.filterTop),
                   to: CGPoint(x: width - BestTablePosterLayout.padding, y: BestTablePosterLayout.filterTop),
                   color: alpha(palette.accent, 0.17))

        // Row 1: what this snapshot is. Slot counts live in the section headers, so they are not repeated.
        text(document.labels.filterSummary, x: 58, baseline: 251, size: 12, color: palette.primary, weight: 650)

        // Row 2: the difficulty filters the user picked, each in its own difficulty colour, with the
        // slashes in the primary text colour.
        let rowTwo: CGFloat = 276
        var cursor: CGFloat = 58
        cursor += text(document.labels.difficulty, x: cursor, baseline: rowTwo, size: 9.5,
                       color: palette.secondary, weight: 500) + 8
        for (index, difficulty) in document.filterDifficulties.enumerated() {
            if index > 0 {
                cursor += text(" / ", x: cursor, baseline: rowTwo, size: 11, color: palette.primary, weight: 500)
            }
            cursor += text(
                difficulty.label,
                x: cursor,
                baseline: rowTwo,
                size: 11,
                color: BestTablePosterPalette.difficultyColor(difficulty) ?? palette.primary,
                weight: 500,
                stripe: difficulty == .ultima
            )
        }
    }

    /// Decorative rings in the header's top-right corner; they may overflow into the score area.
    func drawHeaderRings() {
        let center = CGPoint(x: BestTablePosterLayout.width - 165, y: 105)
        let rings: [(radius: CGFloat, opacity: CGFloat)] = [(259, 0.25), (298, 0.16), (344, 0.10)]
        context.setLineWidth(0.8)
        for ring in rings {
            context.setStrokeColor(alpha(palette.accent, ring.opacity))
            context.strokeEllipse(in: CGRect(
                x: center.x - ring.radius,
                y: center.y - ring.radius,
                width: ring.radius * 2,
                height: ring.radius * 2
            ))
        }
    }
}
