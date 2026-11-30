import CoreGraphics

extension BestTablePosterCanvas {
    // MARK: - Section header

    mutating func drawSection(_ section: BestTablePosterDocument.Section, top: CGFloat) {
        let accent = section.kind == .new ? BestTablePosterPalette.newAccent : BestTablePosterPalette.oldAccent
        let right = BestTablePosterLayout.width - 44
        let baseline = top + 35
        let captionBaseline = top + 48

        // The accent bar and the count pill both hug the ink box of "27 px value + 8 px caption",
        // exactly like maimaid's section header (~33 px tall).
        let groupTop = baseline - inkAscent("0123456789", size: 27, weight: 700)
        let groupBottom = captionBaseline + inkDescent("NEW RATING", size: 8, weight: 500)
        let groupHeight = groupBottom - groupTop
        let groupCentre = (groupTop + groupBottom) / 2
        fillRoundedRect(CGRect(x: 44, y: groupTop, width: 4, height: groupHeight), color: accent, radius: 2)

        let titleWidth = typography.measure(section.title, size: 30, weight: 700)
        text(section.title, x: 60, baseline: groupCentre + inkMidY(section.title, size: 30, weight: 700),
             size: 30, color: palette.primary, weight: 700)

        let badgeWidth = max(54, typography.measure(section.badge, size: 16, weight: 700) + 20)
        let badgeLeft = 60 + titleWidth + 15
        fillRoundedRect(
            CGRect(x: badgeLeft, y: groupTop, width: badgeWidth, height: groupHeight),
            color: alpha(accent, 0.086),
            radius: 7
        )
        text(section.badge, x: badgeLeft + badgeWidth / 2,
             baseline: groupCentre + inkMidY(section.badge, size: 16, weight: 700),
             size: 16, color: accent, weight: 700, alignment: .center)

        drawSectionMetrics(section, baseline: baseline, captionBaseline: captionBaseline)
        text(decimal(sectionAverage(section), places: 2), x: right, baseline: baseline, size: 27,
             color: palette.primary, weight: 700, alignment: .right, tracking: -0.5)
        text(section.caption, x: right - 1, baseline: captionBaseline, size: 8, color: palette.secondary,
             weight: 500, alignment: .right, tracking: 1.4)

        for (index, entry) in section.entries.enumerated() {
            let left = BestTablePosterLayout.padding
                + CGFloat(index % BestTablePosterLayout.columns)
                * (BestTablePosterLayout.cardWidth + BestTablePosterLayout.cardSpacing)
            let cardTop = top + BestTablePosterLayout.sectionHeaderHeight
                + CGFloat(index / BestTablePosterLayout.columns)
                * (BestTablePosterLayout.cardHeight + BestTablePosterLayout.cardSpacing)
            drawSongCard(entry, left: left, top: cardTop)
        }
    }

    /// Section headline: mean chart Rating over the section's slots (empty slots count as zero),
    /// rounded half-up on the integer hundredths of the sum exactly like `displayedPlayerRating`.
    func sectionAverage(_ section: BestTablePosterDocument.Section) -> Double {
        guard !section.entries.isEmpty else { return 0 }
        let slots = max(section.slots, 1)
        let hundredths = Int((section.entries.reduce(0) { $0 + $1.rating } * 100).rounded())
        return Double((hundredths + slots / 2) / slots) / 100
    }

    private mutating func drawSectionMetrics(
        _ section: BestTablePosterDocument.Section, baseline: CGFloat, captionBaseline: CGFloat
    ) {
        let entries = section.entries
        guard !entries.isEmpty else { return }
        let count = Double(entries.count)
        // Two metrics plus the section Rating share the 136 pt grid, tucked next to the total.
        let columns: [(x: CGFloat, value: String, caption: String)] = [
            (1144, decimal(entries.reduce(0) { $0 + $1.constant } / count, places: 2), "AVG. CONSTANT"),
            (1280, groupedInteger(entries.reduce(0) { $0 + Double($1.score) } / count), "AVG. SCORE"),
        ]
        for column in columns {
            text(column.value, x: column.x, baseline: baseline, size: 15, color: palette.secondary,
                 weight: 600, alignment: .right)
            text(column.caption, x: column.x, baseline: captionBaseline, size: 7.5, color: palette.secondary,
                 weight: 500, alignment: .right, tracking: 0.8)
        }
    }

    // MARK: - Empty state

    mutating func drawEmptyState() {
        let width = BestTablePosterLayout.width
        text(document.labels.emptyTitle, x: width / 2, baseline: document.sectionsTop + 90,
             size: 25, color: palette.secondary, weight: 600, alignment: .center)
        text(document.labels.emptyDescription, x: width / 2, baseline: document.sectionsTop + 128,
             size: 14, color: palette.secondary, alignment: .center, maxWidth: width - 88)
    }
}
