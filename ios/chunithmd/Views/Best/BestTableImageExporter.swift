import CoreGraphics
import ImageIO
import Shared
import SwiftUI
import UIKit

/// Everything one poster render needs; kept as a value so the render entry point stays readable.
struct BestTablePosterRequest {
    let catalog: CatalogStore
    let userName: String
    let rating: Double
    let bestEntries: [BestTableEntry]
    let newEntries: [BestTableEntry]
    let bestCount: Int
    let newCount: Int
    let version: String
    let serverLabel: String
    let date: Date
    /// The active profile's picture, already decoded from its stored bytes.
    let avatar: CGImage?
    /// Difficulty values selected in the Best-table filter sheet; empty means no filter.
    let filterDifficulties: [String]
    let colorScheme: ColorScheme
}

/// Renders the exported Best 50 poster to a lossy WebP file.
///
/// The artwork follows `web-preview/b50/DESIGN.md`: a 1460 pt logical canvas rasterised at
/// 3840 px, with the player header, filter summary, one grid per section ("N20" / "B30") and a
/// version footer. The caller hands the returned file straight to the system share sheet and
/// releases it once the sheet closes.
enum BestTableImageExporter {
    /// Lossy WebP quality of the exported poster on libwebp's 0…100 scale, matching the Android
    /// exporter's `WEBP_LOSSY` quality 90 (maimaid uses the same 90).
    private static let webPQuality: Float = 90
    /// Covers that are still downloading share the export budget; a slow one must not stall it.
    private nonisolated static let jacketConcurrency = 6
    private nonisolated static let jacketRemoteTimeout: TimeInterval = 8

    @MainActor
    static func render(_ request: BestTablePosterRequest) async throws -> URL {
        let jacketEntries = request.newEntries + request.bestEntries
        let started = Date()
        let jackets = await loadJackets(for: jacketEntries, catalog: request.catalog)
        let jacketsLoaded = Date()
        // The summary lists the active difficulty filters in poster order; a difficulty the poster
        // cannot name (WORLD'S END never reaches the Best 50) is dropped.
        let selectedDifficulties = Set(request.filterDifficulties.map { $0.lowercased() })
        let document = BestTablePosterDocument(
            playerName: request.userName,
            version: request.version,
            serverLabel: request.serverLabel,
            rating: request.rating,
            date: request.date,
            // Profiles without a picture fall back to the app mark, so the plate is never blank.
            avatar: request.avatar ?? UIImage(named: "OnboardingIcon")?.cgImage,
            labels: BestTablePosterDocument.Labels(
                playerRating: tr("玩家 Rating"),
                filterSummary: tr("筛选成绩"),
                difficulty: tr("难度"),
                rankDistribution: tr("RANK 分布"),
                constantDistribution: tr("定数 分布"),
                emptyTitle: tr("暂无可用的成绩"),
                emptyDescription: tr("导入成绩或手动记录后再导出 Best 50")
            ),
            newSection: section(kind: .new, entries: request.newEntries, slots: request.newCount, jackets: jackets),
            oldSection: section(kind: .old, entries: request.bestEntries, slots: request.bestCount, jackets: jackets),
            filterDifficulties: BestTablePosterDifficulty.allCases.filter {
                selectedDifficulties.contains($0.rawValue)
            }
        )
        let canvasStarted = Date()
        guard let image = BestTablePosterCanvas.render(
            document: document,
            palette: BestTablePosterPalette(dark: request.colorScheme == .dark)
        ) else { throw CocoaError(.fileWriteUnknown) }
        let canvasFinished = Date()
        let url = try await WebPImageEncoder.prepareShare(
            image: image, quality: webPQuality, filenamePrefix: "best-50"
        )
        #if DEBUG
        // Visible in the Xcode console; Release builds skip the measurement entirely.
        print(String(
            format: "[B50] jackets %.0f ms · canvas %.0f ms · encode %.0f ms · total %.0f ms",
            jacketsLoaded.timeIntervalSince(started) * 1000,
            canvasFinished.timeIntervalSince(jacketsLoaded) * 1000,
            Date().timeIntervalSince(canvasFinished) * 1000,
            Date().timeIntervalSince(started) * 1000
        ))
        #endif
        return url
    }

    private static func section(
        kind: BestTablePosterDocument.Section.Kind,
        entries: [BestTableEntry],
        slots: Int,
        jackets: [String: CGImage]
    ) -> BestTablePosterDocument.Section {
        let isNew = kind == .new
        return BestTablePosterDocument.Section(
            kind: kind,
            badge: "\(isNew ? "N" : "B")\(slots)",
            title: isNew ? tr("新曲") : tr("旧曲"),
            caption: isNew ? "NEW RATING" : "OLD RATING",
            slots: slots,
            entries: entries.map { entry($0, jackets: jackets) }
        )
    }

    private static func entry(
        _ entry: BestTableEntry, jackets: [String: CGImage]
    ) -> BestTablePosterDocument.Entry {
        BestTablePosterDocument.Entry(
            title: entry.title,
            difficulty: BestTablePosterDifficulty.named(entry.difficulty),
            constant: entry.constant,
            score: Int(entry.score),
            // The poster derives the rank from the score, so a stale imported rank can never show.
            rank: ChunithmScoreRules.shared.rank(score: entry.score),
            rating: entry.rating,
            jacket: jackets[entry.imageName],
            badges: badges(entry)
        )
    }

    /// Badge order: CLEAR lamp → FULL COMBO → FULL CHAIN, the same as the Android exporter.
    /// FULL CHAIN is the least important mark, so it stays an outlined pill with no fill.
    private static func badges(_ entry: BestTableEntry) -> [BestTablePosterDocument.Badge] {
        var badges: [BestTablePosterDocument.Badge] = []
        if let clear = BestTablePosterStatus.clear(entry.clear) {
            badges.append(clear)
        }
        if let combo = BestTablePosterStatus.combo(entry.fullCombo) {
            badges.append(combo)
        }
        if let wire = entry.fullChain,
           let color = BestTablePosterStatus.chainColor(wire),
           let name = FullChainType.companion.displayName(value: wire),
           !name.isEmpty {
            badges.append(BestTablePosterDocument.Badge(text: tr(name), foreground: color, background: nil))
        }
        return badges
    }

    /// Covers load in parallel and never block the export on a slow network.
    ///
    /// `CatalogStore.jacketURL` falls back to the asset host for jackets that are not cached yet, so a
    /// sequential loop could spend one network round trip per cover before drawing anything. The URLs are
    /// resolved on the main actor, then data/decode run concurrently with a short per-request timeout;
    /// covers that do not arrive in time fall back to the placeholder in the canvas.
    private static func loadJackets(
        for entries: [BestTableEntry], catalog: CatalogStore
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

    /// Reads one cover — local file or short-timeout HTTP — and decodes a thumbnail off the main actor.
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

    /// Decode once at slightly above the exported jacket size (80 pt × 2.63 ≈ 210 px).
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
