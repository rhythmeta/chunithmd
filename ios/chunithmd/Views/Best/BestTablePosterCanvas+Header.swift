import CoreGraphics

extension BestTablePosterCanvas {
    // MARK: - Header

    mutating func drawHeader() {
        drawHeaderWash()
        drawHeaderPlayer()
        drawSummaryPills()
        drawDistribution(rankBuckets(), title: document.labels.rankDistribution, positionX: 558)
        drawDistribution(constantBuckets(), title: document.labels.constantDistribution, positionX: 1001)
    }

    /// Radial glow plus the oversized slot count, clipped to the whole header block.
    private mutating func drawHeaderWash() {
        let width = BestTablePosterLayout.width
        let block = CGRect(x: 0, y: 0, width: width, height: document.headerBlockBottom)
        context.saveGState()
        context.clip(to: block)
        if let glow = CGGradient(
            colorsSpace: BestTablePosterPalette.colorSpace,
            colors: [palette.headerGlow, palette.header] as CFArray,
            locations: nil
        ) {
            let center = CGPoint(x: width * 0.83, y: BestTablePosterLayout.headerHeight * 0.55)
            context.drawRadialGradient(
                glow,
                startCenter: center,
                startRadius: 0,
                endCenter: center,
                endRadius: width * 0.7,
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
            )
        }
        text(String(document.entryCount), x: width - 73, baseline: 198, size: 218, color: alpha(palette.accent, 0.055),
             weight: 800, alignment: .right, tracking: -18)
        context.restoreGState()
    }

    private mutating func drawHeaderPlayer() {
        let width = BestTablePosterLayout.width
        text(document.labels.playerRating, x: width - 49, baseline: 58, size: 12, color: palette.accent,
             weight: 600, alignment: .right, tracking: 2.5)
        drawAvatar()
        text(document.playerName, x: 126, baseline: 86, size: 29, color: palette.primary,
             weight: 700, maxWidth: 430)
        text(document.versionLine, x: 126, baseline: 108, size: 11, color: palette.secondary,
             weight: 500, maxWidth: 540)
        text(decimal(document.rating, places: 2), x: width - 42, baseline: 145, size: 94, color: palette.primary,
             weight: 800, alignment: .right, tracking: -5,
             gradient: BestTablePosterPalette.ratingGradient(document.rating))
        strokeLine(from: CGPoint(x: 44, y: 165), to: CGPoint(x: width - 44, y: 165),
                   color: alpha(palette.accent, 0.17))
    }

    /// The plate is white so transparent avatars still get a backdrop; the picture itself — or the
    /// app mark when the profile has none — is cover-fitted into the whole plate, so every avatar
    /// fills the rounded square.
    private func drawAvatar() {
        let rect = CGRect(x: 44, y: 54, width: 64, height: 64)
        fillRoundedRect(rect, color: BestTablePosterPalette.color("ffffff"), radius: 20)
        guard let avatar = document.avatar else { return }
        context.saveGState()
        context.addPath(CGPath(roundedRect: rect, cornerWidth: 20, cornerHeight: 20, transform: nil))
        context.clip()
        context.drawImageCover(avatar, in: rect)
        context.restoreGState()
    }

    /// N20/B30 pills. The text is ink-centred on the row axis, so the dots and the divider hang off
    /// that axis rather than off the baseline.
    private mutating func drawSummaryPills() {
        let rowCentre = (165 + BestTablePosterLayout.filterTop) / 2
        let baseline = rowCentre + inkMidY("N20 16.56", size: 20, weight: 700)
        fillCircle(center: CGPoint(x: 49, y: rowCentre), radius: 3.5,
                   color: BestTablePosterPalette.newAccent)
        text(document.newSection.badge, x: 62, baseline: baseline, size: 20,
             color: BestTablePosterPalette.newAccent, weight: 700)
        text(decimal(sectionAverage(document.newSection), places: 2), x: 120, baseline: baseline, size: 20,
             color: palette.primary, weight: 700, tracking: -0.5)
        strokeLine(from: CGPoint(x: 234, y: rowCentre - 10.5), to: CGPoint(x: 234, y: rowCentre + 10.5),
                   color: alpha(palette.accent, 0.17))
        fillCircle(center: CGPoint(x: 263, y: rowCentre), radius: 3.5,
                   color: BestTablePosterPalette.oldAccent)
        text(document.oldSection.badge, x: 276, baseline: baseline, size: 20,
             color: BestTablePosterPalette.oldAccent, weight: 700)
        text(decimal(sectionAverage(document.oldSection), places: 2), x: 336, baseline: baseline, size: 20,
             color: palette.primary, weight: 700, tracking: -0.5)
    }

    // MARK: - Footer

    mutating func drawFooter() {
        let top = document.height - 78
        let right = BestTablePosterLayout.width - 44
        strokeLine(from: CGPoint(x: 44, y: top), to: CGPoint(x: right, y: top), color: palette.line)
        text("made with chunithmd", x: 44, baseline: top + 35, size: 12, color: palette.accent,
             weight: 600, tracking: 0.3)
        text("DESIGNED BY SHIKOCHIN", x: 44, baseline: top + 53, size: 7.5, color: palette.secondary,
             weight: 500, tracking: 2)
        text(document.versionLine, x: right, baseline: top + 34, size: 9, color: palette.secondary,
             alignment: .right, maxWidth: 700)
        text(dateText(document.date), x: right, baseline: top + 52, size: 8, color: palette.subtle,
             alignment: .right, tracking: 0.8)
    }
}
