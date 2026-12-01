import CoreGraphics
import CoreText
import Foundation
import Shared

enum ConstantTablePosterTextAlignment {
    case left
    case center
    case right
}

/// Core Graphics painter for the exported constant-table poster.
///
/// Direct translation of `web-preview/constant-table/app.js`: the same logical coordinates,
/// baselines and ink-box rules as the Android exporter, so both native images line up with the
/// approved prototype.
struct ConstantTablePosterCanvas {
    let context: CGContext
    let document: ConstantTablePosterDocument
    let palette: BestTablePosterPalette
    let dark: Bool
    let jackets: [String: CGImage]
    var typography = BestTablePosterTypography()

    private struct DistributionBucket {
        let label: String
        let count: Int
        let color: CGColor
    }

    mutating func draw() {
        context.setFillColor(palette.background)
        context.fill(CGRect(x: 0, y: 0, width: ConstantTablePosterLayout.width, height: document.height))
        drawHeader()
        var top = document.sectionsTop
        for section in document.sections {
            drawSection(section, top: top)
            top += ConstantTablePosterLayout.sectionHeight(
                count: section.entries.count,
                includesScores: document.includesScores
            )
        }
        if document.sections.isEmpty {
            drawEmptyState()
            top += ConstantTablePosterLayout.emptyStateHeight
        }
        drawFooter(top: top)
    }

    // MARK: - Header

    private mutating func drawHeader() {
        drawHeaderWash()
        drawHeaderRings()
        text(document.labels.title, x: 43, baseline: 112, size: 64, color: palette.primary,
             weight: 750, tracking: -2, maxWidth: 700)
        text(document.versionLine, x: 44, baseline: 140, size: 10, color: palette.secondary, maxWidth: 900)
        text(document.worldsEnd ? "WORLD'S END" : "CHART CONSTANT", x: 1415, baseline: 47, size: 10,
             color: palette.accent, weight: 600, alignment: .right, tracking: 2.5)
        text(document.rangeText, x: 1415, baseline: 135, size: 94, color: palette.primary,
             weight: 800, alignment: .right, tracking: -6)
        strokeLine(from: CGPoint(x: 44, y: 165), to: CGPoint(x: 1416, y: 165), color: palette.line)

        if document.worldsEnd {
            fillWeAccentCircle(center: CGPoint(x: 49, y: 198), radius: 3.5)
        } else {
            fillCircle(center: CGPoint(x: 49, y: 198), radius: 3.5, color: palette.green)
        }
        text(String(document.entries.count), x: 62, baseline: 206, size: 30, color: palette.primary,
             weight: 750, tracking: -1.2)
        text(document.labels.charts, x: 62, baseline: 226, size: 9, color: palette.secondary, maxWidth: 135)
        strokeLine(from: CGPoint(x: 200, y: 187), to: CGPoint(x: 200, y: 227), color: palette.line)
        let groupCount = document.sections.isEmpty ? "0" : String(format: "%02d", Int32(document.sections.count))
        text(groupCount, x: 231, baseline: 206, size: 30, color: palette.primary, weight: 750, tracking: -1.2)
        text(document.labels.groups, x: 231, baseline: 226, size: 9, color: palette.secondary, maxWidth: 105)
        strokeLine(from: CGPoint(x: 340, y: 187), to: CGPoint(x: 340, y: 227), color: palette.line)

        if document.includesScores {
            let total = max(document.entries.count, 1)
            let percent = Double(document.stats.playedCount) * 100 / Double(total)
            text(String(format: "%.1f%%", percent), x: 372, baseline: 206, size: 30, color: palette.primary,
                 weight: 750, tracking: -1.2)
            text(document.labels.played, x: 372, baseline: 226, size: 9, color: palette.secondary, maxWidth: 195)
            drawDistribution(document.labels.ranks, x: 580, width: 380, buckets: rankBuckets)
            if document.stats.playedCount == 0 {
                text(document.labels.noScores, x: 580, baseline: 223, size: 9, color: palette.subtle)
            }
            drawDistribution(document.labels.combo, x: 1002, width: 194, buckets: comboBuckets)
            drawDistribution(document.labels.chain, x: 1222, width: 194, buckets: chainBuckets)
        } else {
            strokeLine(from: CGPoint(x: 514, y: 187), to: CGPoint(x: 514, y: 227), color: palette.line)
            text(dateText(document.date), x: 546, baseline: 206, size: 30, color: palette.primary,
                 weight: 750, tracking: -0.8)
            text(document.labels.generated, x: 546, baseline: 226, size: 9, color: palette.secondary)
            drawDistribution(
                document.worldsEnd ? tr("星级分布") : document.labels.difficulty,
                x: 900,
                width: 516,
                buckets: document.worldsEnd ? starBuckets : difficultyBuckets
            )
        }
        if !document.filterLines.isEmpty { drawFilterSummary() }
    }

    private mutating func drawHeaderWash() {
        let block = CGRect(x: 0, y: 0, width: ConstantTablePosterLayout.width, height: document.headerHeight)
        context.saveGState()
        context.clip(to: block)
        context.setFillColor(palette.header)
        context.fill(block)
        if let glow = CGGradient(
            colorsSpace: BestTablePosterPalette.colorSpace,
            colors: [palette.headerGlow, palette.header] as CFArray,
            locations: nil
        ) {
            let center = CGPoint(x: 1212, y: 116)
            context.drawRadialGradient(
                glow,
                startCenter: center,
                startRadius: 0,
                endCenter: center,
                endRadius: 1000,
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
            )
        }
        text(String(document.entries.count), x: 1414, baseline: 181, size: 205,
             color: alpha(palette.accent, 0.045), weight: 800, alignment: .right, tracking: -14)
        context.restoreGState()
    }

    private func drawHeaderRings() {
        for (radius, opacity) in [(CGFloat(230), CGFloat(0.15)), (CGFloat(271), CGFloat(0.10)), (CGFloat(315), CGFloat(0.06))] {
            context.setStrokeColor(alpha(palette.accent, opacity))
            context.setLineWidth(0.8)
            context.strokeEllipse(in: CGRect(
                x: 1288 - radius, y: 80 - radius, width: radius * 2, height: radius * 2
            ))
        }
    }

    private mutating func drawFilterSummary() {
        strokeLine(from: CGPoint(x: 44, y: 248), to: CGPoint(x: 1416, y: 248), color: palette.line)
        text(document.labels.filters, x: 44, baseline: 280, size: 11, color: palette.primary,
             weight: 650, maxWidth: 150)
        let separator = ConstantTablePosterKt.constantTablePosterFilterSeparator()
        for (row, parts) in document.filterLines.enumerated() {
            var cursor = document.filterLeft
            let baseline = 280 + CGFloat(row) * 19
            for part in parts {
                let label = part.value.isEmpty ? part.label : part.label + separator
                let labelWidth = typography.measure(label, size: 10, weight: 500)
                text(label, x: cursor, baseline: baseline, size: 10, color: palette.secondary, weight: 500)
                if !part.value.isEmpty {
                    text(part.value, x: cursor + labelWidth, baseline: baseline, size: 10,
                         color: palette.primary, weight: 600,
                         maxWidth: ConstantTablePosterLayout.rightEdge - (cursor + labelWidth))
                }
                cursor += labelWidth
                    + ConstantTablePosterFilterLayout.valueWidth(
                        part,
                        available: ConstantTablePosterLayout.rightEdge - (cursor + labelWidth),
                        typography: &typography
                    )
                    + ConstantTablePosterLayout.filterGap
            }
        }
    }

    // MARK: - Distributions

    private var rankBuckets: [DistributionBucket] {
        document.stats.rankBuckets.compactMap { bucket in
            let count = Int(bucket.count)
            guard count > 0, let color = ConstantTablePosterStyle.rankColor(bucket.label) else { return nil }
            return DistributionBucket(label: bucket.label, count: count, color: color)
        }
    }

    private var comboBuckets: [DistributionBucket] {
        document.stats.comboBuckets.map { bucket in
            DistributionBucket(
                label: bucket.label,
                count: Int(bucket.count),
                color: ConstantTablePosterStyle.comboColor(bucket.label)
            )
        }
    }

    private var chainBuckets: [DistributionBucket] {
        document.stats.chainBuckets.map { bucket in
            DistributionBucket(
                label: tr(bucket.label),
                count: Int(bucket.count),
                color: ConstantTablePosterStyle.chainBucketColor(bucket.label)
            )
        }
    }

    private var starBuckets: [DistributionBucket] {
        ConstantTablePosterKt.constantTablePosterStarBuckets(entries: document.entries).compactMap { bucket in
            let count = Int(bucket.count)
            guard count > 0, let color = ConstantTablePosterStyle.starColor(bucket.label) else { return nil }
            return DistributionBucket(label: bucket.label, count: count, color: color)
        }
    }

    private var difficultyBuckets: [DistributionBucket] {
        document.stats.difficultyBuckets.compactMap { bucket in
            let count = Int(bucket.count)
            guard count > 0, let color = ConstantTablePosterStyle.difficultyColor(bucket.label) else { return nil }
            return DistributionBucket(label: bucket.label, count: count, color: color)
        }
    }

    private mutating func drawDistribution(_ title: String, x: CGFloat, width: CGFloat, buckets: [DistributionBucket]) {
        text(title, x: x, baseline: 188, size: 9, color: palette.secondary, weight: 600, maxWidth: width)
        let track = CGRect(x: x, y: 199, width: width, height: 7)
        fillRoundedRect(track, color: palette.line, radius: 3.5)
        let total = max(document.entries.count, 0)
        context.saveGState()
        context.addPath(CGPath(roundedRect: track, cornerWidth: 3.5, cornerHeight: 3.5, transform: nil))
        context.clip()
        var offset: CGFloat = 0
        for bucket in buckets {
            let part = total == 0 ? 0 : width * CGFloat(Int(bucket.count)) / CGFloat(total)
            if part > 0 {
                context.setFillColor(bucket.color)
                context.fill(CGRect(x: x + offset, y: 199, width: part, height: 7))
                context.setStrokeColor(palette.header)
                context.setLineWidth(0.7)
                context.move(to: CGPoint(x: x + offset, y: 199))
                context.addLine(to: CGPoint(x: x + offset, y: 206))
                context.strokePath()
            }
            offset += part
        }
        context.restoreGState()

        var cursor = x
        var baseline: CGFloat = 222
        for bucket in buckets {
            let label = "\(bucket.label) · \(bucket.count)"
            let advance = typography.measure(label, size: 8, weight: 500) + 19
            if cursor > x, cursor + advance > x + width {
                cursor = x
                baseline += 13
            }
            fillCircle(center: CGPoint(x: cursor + 2, y: baseline - 3), radius: 2.2, color: bucket.color)
            text(label, x: cursor + 9, baseline: baseline, size: 8, color: palette.secondary, weight: 500)
            cursor += advance
        }
    }

    // MARK: - Sections and cards

    private mutating func drawSection(_ section: ConstantTableSection, top: CGFloat) {
        let height = ConstantTablePosterLayout.sectionHeight(
            count: section.entries.count,
            includesScores: document.includesScores
        )
        strokeLine(from: CGPoint(x: 44, y: top), to: CGPoint(x: 1416, y: top), color: palette.line)
        if document.worldsEnd {
            fillWeAccentBar(CGRect(x: 44, y: top + 23, width: 3, height: 36))
        } else {
            fillRoundedRect(CGRect(x: 44, y: top + 23, width: 3, height: 36), color: palette.green, radius: 1.5)
        }
        text(section.constantLabel, x: 57, baseline: top + 53, size: 35, color: palette.primary,
             weight: 750, tracking: -1.4)
        text(tr("{0} 张谱面", section.entries.count), x: 58, baseline: top + 76, size: 10,
             color: palette.secondary)
        if document.includesScores {
            drawVerticalRanks(section.entries, top: top, height: height)
        }
        let rowHeight = ConstantTablePosterLayout.rowHeight(includesScores: document.includesScores)
        for (index, entry) in section.entries.enumerated() {
            let x = ConstantTablePosterLayout.gridLeft
                + CGFloat(index % ConstantTablePosterLayout.columns) * ConstantTablePosterLayout.columnPitch
            let y = top + 22
                + CGFloat(index / ConstantTablePosterLayout.columns) * rowHeight
            drawCell(entry, x: x, y: y)
        }
    }

    private mutating func drawVerticalRanks(_ items: [ConstantTableEntry], top: CGFloat, height: CGFloat) {
        var buckets = ConstantTablePosterKt.constantTablePosterRankBuckets(entries: items).compactMap { bucket -> DistributionBucket? in
            let count = Int(bucket.count)
            guard count > 0, let color = ConstantTablePosterStyle.rankColor(bucket.label) else { return nil }
            return DistributionBucket(label: bucket.label, count: count, color: color)
        }
        let unplayed = items.filter { $0.score == nil }.count
        if unplayed > 0 {
            buckets.append(DistributionBucket(label: document.labels.unplayed, count: unplayed, color: palette.subtle))
        }
        let barY = top + 100
        let barHeight = height - 112
        let lineHeight = barHeight / CGFloat(max(1, buckets.count))
        let total = max(items.count, 1)
        let alignToSegments = buckets.allSatisfy {
            CGFloat($0.count) / CGFloat(total) * barHeight >= 10
        }
        text("RANK", x: 58, baseline: top + 92, size: 6.5, color: palette.secondary,
             weight: 600, tracking: 1)
        let track = CGRect(x: 58, y: barY, width: 6, height: barHeight)
        fillRoundedRect(track, color: palette.line, radius: 3)
        context.saveGState()
        context.addPath(CGPath(roundedRect: track, cornerWidth: 3, cornerHeight: 3, transform: nil))
        context.clip()
        var offset: CGFloat = 0
        for bucket in buckets {
            let part = CGFloat(bucket.count) / CGFloat(total) * barHeight
            if part > 0 {
                context.setFillColor(bucket.color)
                context.fill(CGRect(x: 58, y: barY + offset, width: 6, height: part))
                context.setStrokeColor(palette.background)
                context.setLineWidth(0.6)
                context.move(to: CGPoint(x: 58, y: barY + offset))
                context.addLine(to: CGPoint(x: 64, y: barY + offset))
                context.strokePath()
            }
            offset += part
        }
        context.restoreGState()

        offset = 0
        for (index, bucket) in buckets.enumerated() {
            let part = CGFloat(bucket.count) / CGFloat(total) * barHeight
            let fontSize = min(8, lineHeight * 0.78)
            let baseline: CGFloat
            if alignToSegments {
                baseline = barY + offset + max(
                    inkAscent(bucket.label, size: fontSize, weight: 500),
                    inkAscent(String(bucket.count), size: fontSize, weight: 650)
                )
            } else {
                baseline = barY + (CGFloat(index) + 0.5) * lineHeight + 2.7
            }
            text(bucket.label, x: 74, baseline: baseline, size: fontSize,
                 color: palette.secondary, weight: 500, maxWidth: 59)
            text(String(bucket.count), x: 146, baseline: baseline, size: fontSize,
                 color: palette.primary, weight: 650, alignment: .right)
            offset += part
        }
    }

    private mutating func drawCell(_ entry: ConstantTableEntry, x: CGFloat, y: CGFloat) {
        let score = entry.score?.int32Value
        let cover = CGRect(x: x, y: y, width: ConstantTablePosterLayout.jacketSize, height: ConstantTablePosterLayout.jacketSize)
        context.saveGState()
        context.addPath(CGPath(roundedRect: cover, cornerWidth: 6, cornerHeight: 6, transform: nil))
        context.clip()
        context.setFillColor(palette.wash)
        context.fill(cover)
        if let jacket = jackets[entry.imageName] {
            drawImageCover(jacket, in: cover)
        } else {
            text("♪", x: x + ConstantTablePosterLayout.jacketSize / 2, baseline: y + 58,
                 size: 25, color: palette.subtle, alignment: .center)
        }
        if document.includesScores, let score {
            fillRect(
                CGRect(x: x, y: y + 75, width: ConstantTablePosterLayout.jacketSize, height: 19),
                color: alpha(BestTablePosterPalette.color("17191d"), 0.84)
            )
            text(ChunithmScoreRules.shared.rank(score: score), x: x + 47, baseline: y + 88.5,
                 size: 12, color: palette.rankOnJacket, weight: 800, alignment: .center, tracking: 0.5)
        }
        context.restoreGState()

        drawDifficultyBadge(entry, x: x, y: y)
        text(entry.title, x: x, baseline: y + 110, size: 10.2, color: palette.primary,
             weight: 600, maxWidth: ConstantTablePosterLayout.jacketSize)
        guard document.includesScores else { return }
        if let score {
            text(groupedInteger(Int(score)), x: x, baseline: y + 129, size: 13.3,
                 color: palette.primary, weight: 750, tracking: -0.35)
        } else {
            text(document.labels.unplayed, x: x, baseline: y + 129, size: 11,
                 color: palette.subtle, weight: 500, maxWidth: ConstantTablePosterLayout.jacketSize)
        }
        guard let _ = score else { return }
        var badgeX = x
        if let combo = entry.fullCombo, !combo.isEmpty {
            let color: CGColor = switch combo {
            case "AJC": BestTablePosterPalette.color("bf9b58")
            case "AJ": BestTablePosterPalette.color("b89b3c")
            default: palette.green
            }
            badgeX += drawBadge(combo, x: badgeX, baseline: y + 145, color: color) + 4
        }
        if let chain = entry.fullChain, !chain.isEmpty {
            let color = ConstantTablePosterStyle.chainColor(chain, dark: dark)
            drawBadge(tr(chain), x: badgeX, baseline: y + 145, color: color)
        }
    }

    private mutating func drawDifficultyBadge(_ entry: ConstantTableEntry, x: CGFloat, y: CGFloat) {
        if entry.type.lowercased() == "we" {
            let label = entry.difficulty
            let width = typography.measure(label, size: 7, weight: 800) + 9
            let left = x + ConstantTablePosterLayout.jacketSize - width - 4
            fillRoundedRect(
                CGRect(x: left, y: y + 4, width: width, height: 14),
                color: alpha(BestTablePosterPalette.color("17191d"), 0.86),
                radius: 3
            )
            text(label, x: left + width / 2, baseline: y + 14.2, size: 7,
                 color: ConstantTablePosterStyle.weMarkerInk,
                 weight: 800, alignment: .center, tracking: 0.2)
            return
        }
        let full = entry.difficulty.uppercased()
        let label = typography.measure(full, size: 6.4, weight: 800) <= 30
            ? full
            : ConstantTablePosterStyle.shortDifficulty(full)
        let width = typography.measure(label, size: 6.4, weight: 800) + 9
        let left = x + ConstantTablePosterLayout.jacketSize - width - 4
        fillRoundedRect(
            CGRect(x: left, y: y + 4, width: width, height: 14),
            color: alpha(BestTablePosterPalette.color("17191d"), 0.86),
            radius: 3
        )
        text(label, x: left + width / 2, baseline: y + 14.2, size: 6.4,
             color: ConstantTablePosterStyle.difficultyInk(full) ?? palette.primary,
             weight: 800, alignment: .center, tracking: 0.2)
    }

    @discardableResult
    private mutating func drawBadge(_ label: String, x: CGFloat, baseline: CGFloat, color: CGColor) -> CGFloat {
        let width = typography.measure(label, size: 8, weight: 700) + 9
        fillRoundedRect(CGRect(x: x, y: baseline - 10, width: width, height: 14),
                        color: alpha(color, 0.10), radius: 3)
        text(label, x: x + 4.5, baseline: baseline, size: 8, color: color, weight: 700)
        return width
    }

    // MARK: - Empty state and footer

    private mutating func drawEmptyState() {
        text(document.labels.empty, x: ConstantTablePosterLayout.width / 2,
             baseline: document.sectionsTop + 85, size: 18,
             color: palette.secondary, weight: 500, alignment: .center)
    }

    private mutating func drawFooter(top: CGFloat) {
        strokeLine(from: CGPoint(x: 44, y: top + 5), to: CGPoint(x: 1416, y: top + 5), color: palette.line)
        text("made with chunithmd", x: 44, baseline: top + 41, size: 12,
             color: palette.accent, weight: 650, tracking: 0.2)
        text("DESIGNED BY SHIKOCHIN", x: 44, baseline: top + 59, size: 7.5,
             color: palette.secondary, weight: 500, tracking: 2)
        text(document.versionLine, x: 1416, baseline: top + 40, size: 9,
             color: palette.secondary, weight: 500, alignment: .right)
        text(dateText(document.date), x: 1416, baseline: top + 58, size: 8,
             color: palette.subtle, weight: 500, alignment: .right, tracking: 0.8)
    }

    // MARK: - Text

    @discardableResult
    mutating func text(
        _ value: String,
        x: CGFloat,
        baseline: CGFloat,
        size: CGFloat,
        color: CGColor,
        weight: Int = 400,
        alignment: ConstantTablePosterTextAlignment = .left,
        tracking: CGFloat = 0,
        maxWidth: CGFloat? = nil
    ) -> CGFloat {
        guard !value.isEmpty else { return 0 }
        var line = makeLine(value, size: size, weight: weight, color: color, tracking: tracking)
        var lineWidth = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
        if let maxWidth {
            guard maxWidth > 0 else { return 0 }
            if lineWidth > maxWidth {
                let token = makeLine("…", size: size, weight: weight, color: color)
                guard let truncated = CTLineCreateTruncatedLine(line, Double(maxWidth), .end, token) else { return 0 }
                line = truncated
                lineWidth = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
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
        CTLineDraw(line, context)
        context.restoreGState()
        return lineWidth
    }

    mutating func inkAscent(_ value: String, size: CGFloat, weight: Int) -> CGFloat {
        typography.inkBounds(value, size: size, weight: weight).maxY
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

    private func fillWeAccentBar(_ rect: CGRect) {
        fillWeAccent(rect, radius: 1.5)
    }

    private func fillWeAccentCircle(center: CGPoint, radius: CGFloat) {
        let rect = CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)
        context.saveGState()
        context.addEllipse(in: rect)
        context.clip()
        drawWeAccent(in: rect)
        context.restoreGState()
    }

    private func fillWeAccent(_ rect: CGRect, radius: CGFloat) {
        context.saveGState()
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.clip()
        drawWeAccent(in: rect)
        context.restoreGState()
    }

    private func drawWeAccent(in rect: CGRect) {
        guard let gradient = CGGradient(
            colorsSpace: BestTablePosterPalette.colorSpace,
            colors: ConstantTablePosterStyle.weAccentColors as CFArray,
            locations: nil
        ) else { return }
        context.drawLinearGradient(
            gradient,
            start: CGPoint(x: rect.midX, y: rect.minY),
            end: CGPoint(x: rect.midX, y: rect.maxY),
            options: []
        )
    }

    // MARK: - Shapes and images

    func fillRoundedRect(_ rect: CGRect, color: CGColor, radius: CGFloat = 0) {
        context.setFillColor(color)
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.fillPath()
    }

    func fillRect(_ rect: CGRect, color: CGColor) {
        context.setFillColor(color)
        context.fill(rect)
    }

    func fillCircle(center: CGPoint, radius: CGFloat, color: CGColor) {
        context.setFillColor(color)
        context.fillEllipse(in: CGRect(
            x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2
        ))
    }

    func strokeLine(from start: CGPoint, to end: CGPoint, color: CGColor, width: CGFloat = 0.8) {
        context.setStrokeColor(color)
        context.setLineWidth(width)
        context.move(to: start)
        context.addLine(to: end)
        context.strokePath()
    }

    func alpha(_ color: CGColor, _ value: CGFloat) -> CGColor {
        color.copy(alpha: value) ?? color
    }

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

    private func groupedInteger(_ value: Int) -> String {
        value.formatted(.number.grouping(.automatic).locale(Locale(identifier: "en_US")))
    }

    private func dateText(_ date: Date) -> String {
        date.formatted(Self.dateStyle)
    }

    private static let dateStyle = Date.VerbatimFormatStyle(
        format: "\(year: .defaultDigits).\(month: .twoDigits).\(day: .twoDigits)",
        timeZone: .current,
        calendar: Calendar(identifier: .gregorian)
    )
}

extension ConstantTablePosterCanvas {
    /// Rasterises the poster at the capped 4K scale.
    static func render(
        document: ConstantTablePosterDocument,
        palette: BestTablePosterPalette,
        dark: Bool,
        jackets: [String: CGImage]
    ) -> CGImage? {
        let scale = ConstantTablePosterLayout.outputScale(height: document.height)
        let pixelWidth = Int((ConstantTablePosterLayout.width * scale).rounded())
        let pixelHeight = Int((document.height * scale).rounded())
        guard let context = CGContext(
            data: nil,
            width: pixelWidth,
            height: pixelHeight,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: BestTablePosterPalette.colorSpace,
            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        ) else { return nil }
        context.setShouldAntialias(true)
        context.interpolationQuality = .high
        context.translateBy(x: 0, y: CGFloat(pixelHeight))
        context.scaleBy(x: scale, y: -scale)
        var canvas = ConstantTablePosterCanvas(
            context: context,
            document: document,
            palette: palette,
            dark: dark,
            jackets: jackets
        )
        canvas.draw()
        return context.makeImage()
    }
}
