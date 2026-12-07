import CoreGraphics
import Foundation
import ImageIO

enum PosterJacketLoader {
    private static let concurrencyLimit = 6
    private nonisolated static let remoteTimeout: TimeInterval = 8

    /// Resolve cached or remote URLs on the main actor, then load thumbnails concurrently.
    @MainActor
    static func load(imageNames: [String], catalog: CatalogStore) async -> [String: CGImage] {
        let targets = Set(imageNames)
            .filter { !$0.isEmpty }
            .compactMap { name in catalog.jacketURL(for: name).map { (name, $0) } }
        return await withTaskGroup(of: (String, CGImage?).self) { group in
            var pending = targets.makeIterator()
            var jackets: [String: CGImage] = [:]
            for _ in 0..<concurrencyLimit {
                guard let (name, url) = pending.next() else { break }
                group.addTask { (name, await thumbnail(at: url)) }
            }
            while let (name, image) = await group.next() {
                if let image { jackets[name] = image }
                guard !Task.isCancelled else {
                    group.cancelAll()
                    break
                }
                if let (nextName, url) = pending.next() {
                    group.addTask { (nextName, await thumbnail(at: url)) }
                }
            }
            return jackets
        }
    }

    private nonisolated static func thumbnail(at url: URL) async -> CGImage? {
        let data: Data?
        if url.isFileURL {
            data = try? Data(contentsOf: url, options: .mappedIfSafe)
        } else {
            var request = URLRequest(url: url, timeoutInterval: remoteTimeout)
            request.cachePolicy = .returnCacheDataElseLoad
            data = try? await URLSession.shared.data(for: request).0
        }
        guard let data,
              let source = CGImageSourceCreateWithData(data as CFData, nil),
              CGImageSourceGetCount(source) > 0 else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: 256,
            kCGImageSourceShouldCacheImmediately: true,
        ] as CFDictionary)
    }
}
