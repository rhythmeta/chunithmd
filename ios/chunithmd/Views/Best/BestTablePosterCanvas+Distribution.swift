import CoreGraphics

/// One non-empty bucket of a distribution bar.
struct BestTablePosterBucket {
    let key: String
    let count: Int
    let color: CGColor
}

/// One legend entry after wrapping under its distribution bar.
private struct BestTablePosterLegendItem {
    let text: String
    let color: CGColor
    let offset: CGFloat
    let row: Int
}

extension BestTablePosterCanvas {
    /// RANK distribution: the ramp's own order, using the rank derived from each score.
    func rankBuckets() -> [BestTablePosterBucket] {
        var counts: [String: Int] = [:]
        for entry in document.sections.flatMap({ $0.entries }) {
            counts[entry.rank, default: 0] += 1
        }
        return BestTablePosterPalette.rankOrder.compactMap { rank in
            guard let count = counts[rank], let color = BestTablePosterPalette.rankColor(rank) else { return nil }
            return BestTablePosterBucket(key: rank, count: count, color: color)
        }
    }

    /// 定数 distribution in its six fixed bands, with the prototype's fallback for low-rated
    /// profiles: when everything lands in one band, re-anchor four bands on the profile's ceiling.
    func constantBuckets() -> [BestTablePosterBucket] {
        let entries = document.sections.flatMap { $0.entries }
        let colors = BestTablePosterPalette.constantBandColors
        let standard: [DistributionBand] = [
            (key: "15.5+", color: colors[0], contains: { $0 >= 15.5 }),
            (key: "15.0–15.4", color: colors[1], contains: { $0 >= 15.0 && $0 < 15.5 }),
            (key: "14.5–14.9", color: colors[2], contains: { $0 >= 14.5 && $0 < 15.0 }),
            (key: "14.0–14.4", color: colors[3], contains: { $0 >= 14.0 && $0 < 14.5 }),
            (key: "13.5–13.9", color: colors[4], contains: { $0 >= 13.5 && $0 < 14.0 }),
            (key: "< 13.5", color: colors[5], contains: { $0 < 13.5 }),
        ]
        let standardBuckets = buckets(from: standard, entries: entries)
        if standardBuckets.count >= 2 { return standardBuckets }
        guard let ceiling = entries.map(\.constant).max().map({ Int($0.rounded(.up)) }) else { return [] }
        let edges = [ceiling - 1, ceiling - 2, ceiling - 3]
        let fallback: [DistributionBand] = [
            (key: "\(edges[0]).0–\(edges[0]).9", color: colors[0], contains: { $0 >= Double(edges[0]) }),
            (key: "\(edges[1]).0–\(edges[1]).9", color: colors[1],
             contains: { $0 >= Double(edges[1]) && $0 < Double(edges[0]) }),
            (key: "\(edges[2]).0–\(edges[2]).9", color: colors[2],
             contains: { $0 >= Double(edges[2]) && $0 < Double(edges[1]) }),
            (key: "< \(edges[2]).0", color: colors[3], contains: { $0 < Double(edges[2]) }),
        ]
        return buckets(from: fallback, entries: entries)
    }

    /// One distribution module: title, segmented track and wrapped legend.
    ///
    /// The whole module is shifted so its ink box is centred on the header's pill band, which puts
    /// the bar on the same axis as the N20/B30 pills (`DESIGN.md` §3.1).
    mutating func drawDistribution(_ buckets: [BestTablePosterBucket], title: String, positionX: CGFloat) {
        let width: CGFloat = 415
        let barTop: CGFloat = 187
        let barHeight: CGFloat = 8
        let total = buckets.reduce(0) { $0 + $1.count }

        // The legend stays at 9 px while it fits two rows and drops to 8 px when it needs a third.
        let wideItems = legendItems(buckets, size: 9, width: width)
        let useCompact = wideItems.last.map { $0.row > 1 } ?? false
        let size: CGFloat = useCompact ? 8 : 9
        let items = useCompact ? legendItems(buckets, size: size, width: width) : wideItems
        let singleRow = items.last?.row == 0

        var top = min(180 - inkAscent(title, size: 9, weight: 600), barTop)
        var bottom = barTop + barHeight
        for item in items {
            let baseline = legendBaseline(item, singleRow: singleRow)
            top = min(top, baseline - 5.5)
            bottom = max(bottom, baseline + 0.5)
        }
        let rowCentre = (165 + BestTablePosterLayout.filterTop) / 2

        context.saveGState()
        context.translateBy(x: 0, y: rowCentre - (top + bottom) / 2)
        text(title, x: positionX, baseline: 180, size: 9, color: palette.secondary, weight: 600)

        let track = CGRect(x: positionX, y: barTop, width: width, height: barHeight)
        fillRoundedRect(track, color: palette.line, radius: 4)
        if total > 0 {
            context.saveGState()
            context.addPath(CGPath(roundedRect: track, cornerWidth: 4, cornerHeight: 4, transform: nil))
            context.clip()
            var offset: CGFloat = 0
            for (index, bucket) in buckets.enumerated() {
                let segment = index == buckets.count - 1
                    ? width - offset
                    : width * CGFloat(bucket.count) / CGFloat(total)
                context.setFillColor(bucket.color)
                context.fill(CGRect(x: positionX + offset, y: barTop, width: segment, height: barHeight))
                if index > 0 {
                    strokeLine(
                        from: CGPoint(x: positionX + offset, y: barTop),
                        to: CGPoint(x: positionX + offset, y: barTop + barHeight),
                        color: palette.header
                    )
                }
                offset += segment
            }
            context.restoreGState()
        }

        if total == 0 {
            text("—", x: positionX, baseline: 210, size: 9, color: palette.subtle)
        } else {
            for item in items {
                let baseline = legendBaseline(item, singleRow: singleRow)
                fillCircle(center: CGPoint(x: positionX + item.offset + 2.5, y: baseline - 3), radius: 2.5,
                           color: item.color)
                text(item.text, x: positionX + item.offset + 10, baseline: baseline, size: size,
                     color: palette.secondary, weight: 500)
            }
        }
        context.restoreGState()
    }

    private func buckets(
        from bands: [DistributionBand], entries: [BestTablePosterDocument.Entry]
    ) -> [BestTablePosterBucket] {
        bands.compactMap { band in
            let count = entries.filter { band.contains($0.constant) }.count
            return count > 0 ? BestTablePosterBucket(key: band.key, count: count, color: band.color) : nil
        }
    }

    private mutating func legendItems(
        _ buckets: [BestTablePosterBucket], size: CGFloat, width: CGFloat
    ) -> [BestTablePosterLegendItem] {
        var row = 0
        var cursor: CGFloat = 0
        return buckets.map { bucket in
            let text = "\(bucket.key) · \(bucket.count)"
            let itemWidth = 10 + typography.measure(text, size: size, weight: 500)
            if cursor > 0, cursor + itemWidth > width {
                row += 1
                cursor = 0
            }
            let item = BestTablePosterLegendItem(text: text, color: bucket.color, offset: cursor, row: row)
            cursor += itemWidth + 13
            return item
        }
    }

    private func legendBaseline(_ item: BestTablePosterLegendItem, singleRow: Bool) -> CGFloat {
        singleRow ? 210 : 204 + CGFloat(item.row) * 12
    }
}

/// A constant band before counting: caption, tint and test.
private typealias DistributionBand = (key: String, color: CGColor, contains: (Double) -> Bool)
