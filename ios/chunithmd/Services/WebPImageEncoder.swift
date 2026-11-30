import CoreGraphics
import Foundation
import WebP

/// Shared WebP encoding and temporary-file ownership for image exports.
///
/// ImageIO cannot write WebP, so the encoders below hand Core Graphics output to libwebp. Files
/// live in one dedicated temp directory and are removed by the caller once the share sheet closes.
nonisolated enum WebPImageEncoder {
    private static let exportDirectory = URL.temporaryDirectory.appending(path: "image-exports")
    private static let filenameNamespace = "chunithmd-"

    /// Drawing exports come from a premultiplied Core Graphics context, so normalize before encoding.
    static func encode(image: CGImage, quality: Float) throws -> Data {
        try WebPEncoder().encode(normalizing: image, config: encoderConfig(quality: quality))
    }

    /// Debug-only speed override.
    ///
    /// Xcode pins SwiftPM package targets to `-O0` in Debug (their generated project sets
    /// `GCC_OPTIMIZATION_LEVEL = 0`, so a project-level override never reaches them). Unoptimised
    /// libwebp spends ~15 s on a 3840 px poster at its default method 6; method 2 targets the same
    /// quality and finishes in ~5 s, which keeps Debug exports usable. Release keeps the preset's
    /// method 6 and the smaller file.
    static func encoderConfig(quality: Float) -> WebPEncoderConfig {
        var config = WebPEncoderConfig.preset(.picture, quality: quality)
        #if DEBUG
        config.method = 2
        #endif
        return config
    }

    /// Encodes `image` into a new temporary WebP and returns the file's URL.
    @concurrent
    static func prepareShare(image: CGImage, quality: Float, filenamePrefix: String) async throws -> URL {
        try Task.checkCancellation()
        let data = try encode(image: image, quality: quality)
        try Task.checkCancellation()
        try FileManager.default.createDirectory(at: exportDirectory, withIntermediateDirectories: true)
        let safePrefix = filenamePrefix.filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }
        let prefix = safePrefix.isEmpty ? "image" : String(safePrefix.prefix(64))
        let filename = "\(filenameNamespace)\(prefix)-\(UUID()).webp"
        let url = exportDirectory.appending(path: filename)
        do {
            try data.write(to: url, options: .atomic)
            try Task.checkCancellation()
            return url
        } catch {
            cleanupShareFile(url)
            throw error
        }
    }

    /// Share dismissal and cancellation may only remove files with this encoder's directory and name format.
    static func cleanupShareFile(_ url: URL) {
        let stem = url.deletingPathExtension().lastPathComponent
        guard url.isFileURL,
              url.deletingLastPathComponent().standardizedFileURL == exportDirectory.standardizedFileURL,
              url.pathExtension == "webp", stem.hasPrefix(filenameNamespace),
              stem.count > filenameNamespace.count + 37,
              stem.dropLast(36).last == "-", UUID(uuidString: String(stem.suffix(36))) != nil else { return }
        try? FileManager.default.removeItem(at: url)
    }
}
