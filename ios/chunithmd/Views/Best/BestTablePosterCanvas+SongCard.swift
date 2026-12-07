import CoreGraphics

extension BestTablePosterCanvas {
    /// One 264.8 × 108 song card: body, difficulty accent, jacket, text block and badges.
    mutating func drawSongCard(_ entry: BestTablePosterDocument.Entry, left: CGFloat, top: CGFloat) {
        let rect = CGRect(
            x: left, y: top,
            width: BestTablePosterLayout.cardWidth, height: BestTablePosterLayout.cardHeight
        )
        // No per-card Core Graphics shadow: 50 blurred rounded rects dominated the canvas pass,
        // and the hairline border carries the card edge on its own (maimaid's iOS canvas has no
        // card shadow either).
        fillRoundedRect(rect, color: palette.card, radius: 12)
        strokeRoundedRect(rect, color: palette.line, radius: 12)

        drawDifficultyBar(entry, left: left, top: top)
        drawJacket(entry, left: left + 11, top: top + 14)

        let textLeft = left + 102
        text(entry.title, x: textLeft, baseline: top + 24, size: 12, color: palette.primary,
             weight: 650, maxWidth: BestTablePosterLayout.cardWidth - 112)
        text(groupedInteger(Double(entry.score)), x: textLeft, baseline: top + 49, size: 20,
             color: palette.primary, weight: 750, tracking: -0.65)

        // 定数 → chart Rating, the same grammar as maimaid's "14.2 → 319".
        let constantWidth = drawConstantBadge(entry, x: textLeft, baseline: top + 70)
        let centreY = top + 67
        text("→", x: textLeft + constantWidth + 7,
             baseline: centreY + inkMidY("→", size: 13, weight: 800), size: 13,
             color: palette.primary, weight: 800)
        let ratingText = decimal(entry.rating, places: 2)
        text(ratingText, x: textLeft + constantWidth + 26,
             baseline: centreY + inkMidY(ratingText, size: 14, weight: 750), size: 14,
             color: palette.primary, weight: 750)

        drawCardBadges(entry, x: textLeft, baseline: top + 90)
    }

    /// The 3 × 80 difficulty accent bar at the card's left edge; ULTIMA stripes instead of a tint.
    private func drawDifficultyBar(_ entry: BestTablePosterDocument.Entry, left: CGFloat, top: CGFloat) {
        let rect = CGRect(x: left, y: top + 14, width: 3, height: BestTablePosterLayout.jacketSize)
        if entry.difficulty == .ultima {
            fillStripeRoundedRect(rect, radius: 1.5)
        } else if let color = BestTablePosterPalette.difficultyColor(entry.difficulty) {
            fillRoundedRect(rect, color: color, radius: 1.5)
        }
    }

    private mutating func drawJacket(_ entry: BestTablePosterDocument.Entry, left: CGFloat, top: CGFloat) {
        let side = BestTablePosterLayout.jacketSize
        let rect = CGRect(x: left, y: top, width: side, height: side)
        context.saveGState()
        context.addPath(CGPath(roundedRect: rect, cornerWidth: 7, cornerHeight: 7, transform: nil))
        context.clip()
        if let jacket = entry.jacket {
            context.drawImageCover(jacket, in: rect)
        } else {
            context.setFillColor(palette.wash)
            context.fill(rect)
            text("♪", x: left + side / 2, baseline: top + 49, size: 26, color: palette.subtle,
                 alignment: .center)
        }
        context.setFillColor(palette.jacketOverlay)
        context.fill(CGRect(x: left, y: top + side - 20, width: side, height: 20))
        text(entry.rank, x: left + side / 2, baseline: top + side - 6, size: 12,
             color: entry.rank == "SSS+" ? palette.rankOnJacket : palette.rankOnJacketSoft,
             weight: 800, alignment: .center, tracking: 0.7)
        context.restoreGState()
    }

    /// 定数 pill: pastel tint for most difficulties, striped plate with white text for ULTIMA.
    private mutating func drawConstantBadge(
        _ entry: BestTablePosterDocument.Entry, x: CGFloat, baseline: CGFloat
    ) -> CGFloat {
        let value = decimal(entry.constant, places: 1)
        let width = typography.measure(value, size: 8, weight: 700) + 10
        let rect = CGRect(x: x, y: baseline - 10, width: width, height: 14)
        if entry.difficulty == .ultima {
            fillStripeRoundedRect(rect, radius: 3)
            text(value, x: x + 5, baseline: baseline, size: 8, color: BestTablePosterPalette.color("ffffff"),
                 weight: 700)
        } else if let color = BestTablePosterPalette.difficultyColor(entry.difficulty) {
            fillRoundedRect(rect, color: alpha(color, 0.106), radius: 3)
            text(value, x: x + 5, baseline: baseline, size: 8, color: color, weight: 700)
        }
        return width
    }

    /// Badge row: CLEAR lamp → FULL COMBO → FULL CHAIN, separated by 4 pt.
    private mutating func drawCardBadges(
        _ entry: BestTablePosterDocument.Entry, x: CGFloat, baseline: CGFloat
    ) {
        var cursor = x
        for badge in entry.badges {
            let width = typography.measure(badge.text, size: 8, weight: 700) + 10
            if let background = badge.background {
                fillRoundedRect(CGRect(x: cursor, y: baseline - 10, width: width, height: 14),
                                color: background, radius: 3)
                text(badge.text, x: cursor + 5, baseline: baseline, size: 8, color: badge.foreground, weight: 700)
            } else {
                strokeRoundedRect(CGRect(x: cursor + 0.5, y: baseline - 9.5, width: width - 1, height: 13),
                                  color: alpha(badge.foreground, 0.42), radius: 3)
                text(badge.text, x: cursor + 5, baseline: baseline, size: 8, color: badge.foreground, weight: 700)
            }
            cursor += width + 4
        }
    }
}
