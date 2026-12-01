import CoreGraphics
import Foundation
import ImageIO
import Shared
import SwiftUI
import UIKit

/// Renders the constant-table poster (1460 pt logical → 3840 px WebP) and hands it to the share
/// sheet. The artwork mirrors `web-preview/constant-table` and the Android exporter.
enum ConstantTableImageExporter {
    /// Lossy WebP quality on libwebp's 0…100 scale; matches the prototype's `toBlob(..., .92)`.
    private static let webPQuality: Float = 92
    private static let jacketConcurrency = 6
    private nonisolated static let jacketRemoteTimeout: TimeInterval = 8

    @MainActor
    static func render(
        catalog: CatalogStore,
        rangeLabel: String,
        version: String,
        serverLabel: String,
        sections: [ConstantTableSection],
        includesScores: Bool,
        filterSettings: CatalogFilters,
        colorScheme: ColorScheme,
        worldsEnd: Bool = false
    ) async throws -> URL {
        let sorted = ConstantTablePosterKt.constantTablePosterSections(
            sections: sections,
            includeScores: includesScores
        )
        let entries = sorted.flatMap(\.entries)
        let stats = ConstantTablePosterKt.constantTablePosterStats(entries: entries)
        let labels = ConstantTablePosterDocument.Labels(
            title: worldsEnd ? tr("WE 定数表") : tr("定数表"),
            charts: tr("谱面总数"),
            groups: worldsEnd ? tr("星级组") : tr("定数组"),
            songs: tr("收录歌曲"),
            generated: tr("生成日期"),
            played: tr("已游玩 {0} / {1}", stats.playedCount, stats.chartCount),
            ranks: tr("RANK 分布"),
            combo: tr("FC / AJ 分布"),
            chain: tr("FULL CHAIN 分布"),
            difficulty: tr("难度分布"),
            filters: tr("筛选谱面"),
            unplayed: tr("未游玩"),
            noScores: tr("暂无成绩"),
            empty: tr("此筛选组合下暂无谱面")
        )
        let filterParts = ConstantTablePosterKt.constantTablePosterFilters(filters: filterSettings)
        var typography = BestTablePosterTypography()
        let filterLeft = ConstantTablePosterFilterLayout.left(labels: labels, typography: &typography)
        let filterLines = ConstantTablePosterFilterLayout.lines(
            parts: filterParts,
            left: filterLeft,
            typography: &typography
        )
        let jackets = await loadJackets(for: entries, catalog: catalog)
        let document = ConstantTablePosterDocument(
            worldsEnd: worldsEnd,
            rangeLabel: rangeLabel,
            versionLine: (worldsEnd ? ["WORLD'S END", serverLabel] : [version, serverLabel])
                .filter { !$0.isEmpty }
                .joined(separator: " · "),
            date: .now,
            includesScores: includesScores,
            sections: sorted,
            stats: stats,
            filterLines: filterLines,
            filterLeft: filterLeft,
            labels: labels
        )
        let dark = colorScheme == .dark
        guard let image = ConstantTablePosterCanvas.render(
            document: document,
            palette: BestTablePosterPalette(dark: dark),
            dark: dark,
            jackets: jackets
        ) else {
            throw CocoaError(.fileWriteUnknown)
        }
        return try await WebPImageEncoder.prepareShare(
            image: image,
            quality: webPQuality,
            filenamePrefix: worldsEnd ? "we-constant-table" : "constant-table"
        )
    }

    /// Covers load in parallel; a slow network must not stall the export.
    private static func loadJackets(
        for entries: [ConstantTableEntry],
        catalog: CatalogStore
    ) async -> [String: CGImage] {
        let targets: [(name: String, url: URL)] = Set(entries.map(\.imageName))
            .filter { !$0.isEmpty }
            .compactMap { name in catalog.jacketURL(for: name).map { (name, $0) } }
        var jackets: [String: CGImage] = [:]
        await withTaskGroup(of: (String, CGImage?).self) { group in
            var pending = targets.makeIterator()
            var inFlight = 0
            while inFlight < jacketConcurrency, let target = pending.next() {
                group.addTask { (target.name, await jacketImage(at: target.url)) }
                inFlight += 1
            }
            while let (name, image) = await group.next() {
                inFlight -= 1
                if let image { jackets[name] = image }
                guard !Task.isCancelled else {
                    group.cancelAll()
                    return
                }
                if let next = pending.next() {
                    group.addTask { (next.name, await jacketImage(at: next.url)) }
                    inFlight += 1
                }
            }
        }
        return jackets
    }

    private nonisolated static func jacketImage(at url: URL) async -> CGImage? {
        let data: Data?
        if url.isFileURL {
            data = try? Data(contentsOf: url, options: .mappedIfSafe)
        } else {
            var request = URLRequest(url: url, timeoutInterval: jacketRemoteTimeout)
            request.cachePolicy = .returnCacheDataElseLoad
            data = try? await URLSession.shared.data(for: request).0
        }
        guard let data, let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        return jacketThumbnail(source)
    }

    /// Decode at slightly above the exported jacket size (94 pt × 2.63 ≈ 247 px).
    private nonisolated static func jacketThumbnail(_ source: CGImageSource) -> CGImage? {
        guard CGImageSourceGetCount(source) > 0 else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: 256,
            kCGImageSourceShouldCacheImmediately: true,
        ] as CFDictionary)
    }
}
