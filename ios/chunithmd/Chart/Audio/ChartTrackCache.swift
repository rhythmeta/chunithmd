import Foundation
import Shared
import os

nonisolated enum ChartTrackCacheError: LocalizedError, Sendable {
    case invalidAudioPath(String)
    case missingCacheDirectory

    var errorDescription: String? {
        switch self {
        case let .invalidAudioPath(path):
            "Unsupported audio path: \(path)"
        case .missingCacheDirectory:
            "Unable to create the chart audio cache directory"
        }
    }
}

/// Thread-safe download-progress accumulator. The shared downloader invokes its callbacks on a
/// background thread; the engine polls `progress` on the main actor.
///
/// Speed is measured over a rolling one-second window of `(monotonic ms, received bytes)` samples,
/// matching Android `ChartStreamingVorbisTrack`'s `SPEED_WINDOW_MS`.
nonisolated final class ChartDownloadTracker: @unchecked Sendable {
    private struct State: Sendable {
        var received: Int64 = 0
        var total: Int64 = 0
        var samples: [(ms: Int64, bytes: Int64)] = []
        var latest: ChartDownloadProgress?
    }

    private let lock = OSAllocatedUnfairLock(initialState: State())

    func begin() {
        let now = ChartTrackCache.monotonicMillis()
        lock.withLockUnchecked { state in
            state.received = 0
            state.total = 0
            state.samples = [(now, 0)]
            state.latest = nil
        }
    }

    func setTotal(_ totalBytes: Int64) {
        let now = ChartTrackCache.monotonicMillis()
        lock.withLockUnchecked { state in
            state.total = totalBytes
            state.latest = Self.makeProgress(&state, now: now)
        }
    }

    func addBytes(_ count: Int64) {
        guard count > 0 else { return }
        let now = ChartTrackCache.monotonicMillis()
        lock.withLockUnchecked { state in
            state.received += count
            state.latest = Self.makeProgress(&state, now: now)
        }
    }

    /// Latest snapshot, or nil before the first callback.
    var progress: ChartDownloadProgress? { lock.withLockUnchecked { $0.latest } }

    private static func makeProgress(_ state: inout State, now: Int64) -> ChartDownloadProgress {
        state.samples.append((now, state.received))
        while state.samples.count > 2 && now - state.samples[0].ms > 1_000 {
            state.samples.removeFirst()
        }
        let first = state.samples[0]
        let elapsed = now - first.ms
        let speed = elapsed > 0 ? (state.received - first.bytes) * 1_000 / elapsed : 0
        return ChartDownloadProgress(
            receivedBytes: state.received,
            totalBytes: max(0, state.total),
            bytesPerSecond: max(0, speed)
        )
    }
}

/// Persistent on-disk cache for chart audio — port of Android `ChartTrackCache` / maimaid's cache.
///
/// Only the downloaded OGG is cached, at `Application Support/chart-audio/<audioId>.ogg`; decoded
/// PCM stays in memory. The directory holds at most `maxTracks` (5) songs; touching or adding a
/// track evicts the least recently used group, while the track being prepared is always protected.
nonisolated enum ChartTrackCache {
    static let audioPrefix = "audio/"
    static let oggExtension = ".ogg"
    static let maxTracks = 5
    static let directoryName = "chart-audio"

    private static let directoryLock = NSLock()

    // MARK: - Paths

    /// `audio/2999.ogg` -> `2999`; also the LRU group key and the flat cache file stem. Rejects any
    /// path that is not exactly `audio/<digits>.ogg` (the shared downloader validates it as well).
    static func audioId(_ audioPath: String) throws -> String {
        let name = audioPath.hasPrefix(audioPrefix)
            ? String(audioPath.dropFirst(audioPrefix.count))
            : audioPath
        let id = name.hasSuffix(oggExtension)
            ? String(name.dropLast(oggExtension.count))
            : name
        let digitsOnly = !id.isEmpty && id.unicodeScalars.allSatisfy { $0.value >= 48 && $0.value <= 57 }
        guard digitsOnly, audioPath == audioPrefix + id + oggExtension else {
            throw ChartTrackCacheError.invalidAudioPath(audioPath)
        }
        return id
    }

    static func cacheFileName(_ audioPath: String) throws -> String {
        "\(try audioId(audioPath))\(oggExtension)"
    }

    /// `Application Support/chart-audio`, created on demand and excluded from iCloud backup.
    static func cacheDirectory() throws -> URL {
        let fm = FileManager.default
        let base = try fm.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        )
        let dir = base.appendingPathComponent(directoryName, isDirectory: true)
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        var target = dir
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? target.setResourceValues(values)
        return dir
    }

    /// Non-empty cached file for `audioPath`, without touching the network.
    static func cachedFile(audioPath: String) -> URL? {
        guard let id = try? audioId(audioPath), let dir = try? cacheDirectory() else { return nil }
        let file = dir.appendingPathComponent("\(id)\(oggExtension)", isDirectory: false)
        return file.hasValidCacheFile ? file : nil
    }

    // MARK: - LRU / housekeeping

    /// Marks a cached song as recently used, cleans leftovers, and enforces the five-song cap.
    static func touch(audioPath: String) -> URL? {
        guard let id = try? audioId(audioPath), let dir = try? cacheDirectory() else { return nil }
        let file = dir.appendingPathComponent("\(id)\(oggExtension)", isDirectory: false)
        guard file.hasValidCacheFile else { return nil }
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        withDirectoryLock {
            _ = purgeLegacyFilesLocked(in: dir)
            pruneLocked(in: dir, keepKeys: [id])
        }
        return file
    }

    /// Removes a corrupt / incomplete cached song together with any temporary siblings.
    static func evict(audioPath: String) {
        guard let id = try? audioId(audioPath), let dir = try? cacheDirectory() else { return }
        let fm = FileManager.default
        withDirectoryLock {
            if let items = try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.isRegularFileKey]) {
                for item in items {
                    let isFile = (try? item.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) ?? false
                    guard isFile else { continue }
                    if groupKey(item.lastPathComponent) == id {
                        try? fm.removeItem(at: item)
                    }
                }
            }
            pruneLocked(in: dir, keepKeys: [])
        }
    }

    /// Deletes file types cached by older versions; audio is only cached as OGG now.
    @discardableResult
    static func purgeLegacyFilesLocked(in directory: URL) -> Int {
        let fm = FileManager.default
        guard let items = try? fm.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.isRegularFileKey]) else {
            return 0
        }
        var removed = 0
        for item in items {
            let name = item.lastPathComponent
            guard name.hasSuffix(".pcm") || name.hasSuffix(".meta") else { continue }
            let isFile = (try? item.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) ?? false
            guard isFile else { continue }
            if (try? fm.removeItem(at: item)) != nil { removed += 1 }
        }
        return removed
    }

    /// Deletes the least recently used song groups until at most `maxTracks` remain. `keepKeys`
    /// (audio ids) are never deleted; pass the track being prepared now.
    static func pruneLocked(
        in directory: URL,
        keepKeys: Set<String> = [],
        maxTracks: Int = ChartTrackCache.maxTracks
    ) {
        guard maxTracks > 0 else { return }
        let fm = FileManager.default
        guard let items = try? fm.contentsOfDirectory(
            at: directory,
            includingPropertiesForKeys: [.isRegularFileKey, .contentModificationDateKey]
        ) else { return }

        var groups: [String: (files: [URL], latest: Date)] = [:]
        for item in items {
            let values = try? item.resourceValues(forKeys: [.isRegularFileKey, .contentModificationDateKey])
            guard values?.isRegularFile == true else { continue }
            let key = groupKey(item.lastPathComponent)
            guard !key.isEmpty else { continue }
            let modified = values?.contentModificationDate ?? .distantPast
            if var group = groups[key] {
                group.files.append(item)
                if modified > group.latest { group.latest = modified }
                groups[key] = group
            } else {
                groups[key] = ([item], modified)
            }
        }
        if groups.count <= maxTracks { return }

        let keep = Set(keepKeys.map { $0.lowercased() })
        let ordered = groups.sorted { $0.value.latest < $1.value.latest }
        var remaining = ordered.count
        for (key, group) in ordered {
            if remaining <= maxTracks { break }
            if keep.contains(key) { continue }
            for file in group.files { try? fm.removeItem(at: file) }
            remaining -= 1
        }
    }

    private static func groupKey(_ name: String) -> String {
        // Every cache file starts with the numeric audio id followed by '.', so the first segment
        // is the song identity. Files without a prefix (e.g. dot-files) are ignored.
        guard let dot = name.firstIndex(of: ".") else { return name.lowercased() }
        return String(name[..<dot]).lowercased()
    }

    // MARK: - Download

    /// Downloads `audioPath` straight into the persistent cache through the shared repository
    /// (`streamAudio` writes `<audioId>.ogg.part` and atomically moves it into place) and updates
    /// `tracker` from the per-chunk callbacks. The verified file keeps the usual `<audioId>.ogg` name.
    @discardableResult
    static func download(audioPath: String, tracker: ChartDownloadTracker) async throws -> URL {
        let id = try audioId(audioPath)
        let fileName = "\(id)\(oggExtension)"
        let directory = try cacheDirectory()
        tracker.begin()
        let path = try await ChartPreviewRepository.shared.streamAudio(
            audioPath: audioPath,
            cacheDirectory: directory.path,
            cacheFileName: fileName,
            onTotalBytes: { total in tracker.setTotal(total.int64Value) },
            onChunk: { _, _, length in tracker.addBytes(Int64(length.int32Value)) }
        )
        let file = URL(fileURLWithPath: path)
        let fm = FileManager.default
        if fm.fileExists(atPath: file.path) {
            try? fm.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        }
        withDirectoryLock {
            _ = purgeLegacyFilesLocked(in: directory)
            pruneLocked(in: directory, keepKeys: [id])
        }
        return file
    }

    /// Monotonic clock in milliseconds for download-speed accounting.
    static func monotonicMillis() -> Int64 {
        Int64(clock_gettime_nsec_np(CLOCK_UPTIME_RAW) / 1_000_000)
    }

    private static func withDirectoryLock<T>(_ body: () -> T) -> T {
        directoryLock.lock()
        defer { directoryLock.unlock() }
        return body()
    }
}

private nonisolated extension URL {
    /// A cached track is usable only when it exists as a regular, non-empty file.
    var hasValidCacheFile: Bool {
        guard let values = try? resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]),
              values.isRegularFile == true
        else { return false }
        return (values.fileSize ?? 0) > 0
    }
}
