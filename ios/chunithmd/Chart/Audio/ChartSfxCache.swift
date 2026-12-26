import AVFoundation
import Foundation
import os
import Shared

/// Errors raised while preparing the bundled cue cache. They only ever mean "no SFX": the music
/// path catches them and keeps playing (the Android loader degrades to an empty bank too).
nonisolated enum ChartSfxCacheError: LocalizedError, Sendable {
    case missingAsset(Int)
    case invalidFormat(String)
    case corruptAsset(String)

    var errorDescription: String? {
        switch self {
        case let .missingAsset(id):
            "Cue asset \(id).flac is not bundled"
        case let .invalidFormat(message):
            "Unexpected cue format: \(message)"
        case let .corruptAsset(message):
            "Unable to decode cue: \(message)"
        }
    }
}

/// Persistent FLAC -> PCM16 cache for the bundled cue samples — port of Android `ChartSfxCache`.
///
/// The app bundle ships the original FLAC files as flat `<index>.flac` resources. On the first
/// chart preview the cues are decoded with `AVAudioFile` into
/// `Application Support/chart-sfx/<index>.pcm` (48 kHz stereo signed 16-bit little-endian) plus a
/// manifest. Later previews validate the manifest / file lengths and load the cached PCM directly
/// without touching the FLAC assets again.
///
/// Conversion writes into a staging directory inside `chart-sfx`. Only after every cue decoded
/// successfully is the manifest published, so an interrupted conversion or a corrupt cue never
/// leaves a cache that looks complete. Call `ensure` on a background thread.
nonisolated enum ChartSfxCache {
    static let cacheVersion = 1
    static let sampleRate = 48_000
    static let channels = 2
    static let bitsPerSample = 16
    private static let directoryName = "chart-sfx"
    private static let manifestName = "manifest.txt"
    private static let frameBytes = channels * (bitsPerSample / 8)
    private static let header = "version=\(cacheVersion)\nrate=\(sampleRate)\nchannels=\(channels)\nbits=\(bitsPerSample)"

    /// 2 ... 17: every distinct CHUNPACK cue id referenced by `ChartSoundKind`.
    static let cueIndices: [Int] = Array(Set(ChartSoundKind.entries.map { Int($0.index) })).sorted()

    /// Serialises cache validation / publication; only ever taken on background threads.
    private static let lock = NSLock()

    /// Persistent directory under Application Support, not evicted with the five-song audio cache.
    static func directory() throws -> URL {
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

    /// Locates a bundled cue. Xcode synchronized folders flatten resources into the bundle root; the
    /// subdirectory fallbacks keep the loader working if the asset layout is ever folder-based.
    static func assetURL(cueIndex: Int, bundle: Bundle = .main) -> URL? {
        let name = "\(cueIndex)"
        if let url = bundle.url(forResource: name, withExtension: "flac") { return url }
        for directory in ["chart/sfx", "Resources/chart/sfx", "sfx", "chart"] {
            if let url = bundle.url(forResource: name, withExtension: "flac", subdirectory: directory) {
                return url
            }
        }
        return nil
    }

    /// Returns `directory` once every cue is present as valid PCM. A valid cache is reused without
    /// opening any FLAC asset; otherwise all cues are decoded into staging and published together.
    @discardableResult
    static func ensure(directory: URL, bundle: Bundle = .main) throws -> URL {
        lock.lock()
        defer { lock.unlock() }
        if isValid(at: directory) { return directory }

        let fm = FileManager.default
        let staging = directory.appendingPathComponent(".staging", isDirectory: true)
        try? fm.removeItem(at: staging)
        try fm.createDirectory(at: directory, withIntermediateDirectories: true)
        try fm.createDirectory(at: staging, withIntermediateDirectories: true)
        do {
            var entries: [(id: Int, frames: Int64)] = []
            entries.reserveCapacity(cueIndices.count)
            for id in cueIndices {
                guard let url = assetURL(cueIndex: id, bundle: bundle) else {
                    throw ChartSfxCacheError.missingAsset(id)
                }
                let frames = try decodeCue(url: url, to: staging.appendingPathComponent("\(id).pcm"))
                entries.append((id, frames))
            }
            // Drop an old invalid cache only after the replacement decoded completely.
            if let items = try? fm.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil) {
                for item in items {
                    var isDirectory: ObjCBool = false
                    if fm.fileExists(atPath: item.path, isDirectory: &isDirectory), !isDirectory.boolValue {
                        try? fm.removeItem(at: item)
                    }
                }
            }
            for id in cueIndices {
                moveIntoPlace(
                    from: staging.appendingPathComponent("\(id).pcm"),
                    to: directory.appendingPathComponent("\(id).pcm")
                )
            }
            var manifest = header + "\n"
            for entry in entries { manifest += "\(entry.id)=\(entry.frames)\n" }
            let manifestTemp = directory.appendingPathComponent("\(manifestName).part")
            try Data(manifest.utf8).write(to: manifestTemp, options: .atomic)
            moveIntoPlace(from: manifestTemp, to: directory.appendingPathComponent(manifestName))
            try? fm.removeItem(at: staging)
            return directory
        } catch {
            try? fm.removeItem(at: staging)
            try? fm.removeItem(at: directory.appendingPathComponent("\(manifestName).part"))
            throw error
        }
    }

    /// True when the manifest matches this cache version and every cached PCM file has its size.
    static func isValid(at directory: URL) -> Bool {
        let manifestURL = directory.appendingPathComponent(manifestName)
        guard let data = try? Data(contentsOf: manifestURL),
              let text = String(data: data, encoding: .utf8)
        else { return false }
        let lines = text.components(separatedBy: "\n")
        guard lines.count >= 4, lines.prefix(4).joined(separator: "\n") == header else { return false }
        var framesById: [Int: Int64] = [:]
        for line in lines.dropFirst(4) where !line.isEmpty {
            guard let separator = line.firstIndex(of: "="), separator != line.startIndex else { return false }
            let idText = line[..<separator]
            let framesText = line[line.index(after: separator)...]
            guard let id = Int(idText), let frames = Int64(framesText), frames > 0,
                  framesById[id] == nil
            else { return false }
            framesById[id] = frames
        }
        guard Set(framesById.keys) == Set(cueIndices) else { return false }
        let fm = FileManager.default
        for (id, frames) in framesById {
            let file = directory.appendingPathComponent("\(id).pcm")
            guard let attributes = try? fm.attributesOfItem(atPath: file.path),
                  (attributes[.type] as? FileAttributeType) == .typeRegular,
                  let size = (attributes[.size] as? NSNumber)?.int64Value,
                  size == frames * Int64(frameBytes)
            else { return false }
        }
        return true
    }

    /// Reads one cached cue as little-endian stereo PCM16 samples.
    static func readPcm(directory: URL, index: Int) throws -> [Int16] {
        let url = directory.appendingPathComponent("\(index).pcm")
        let data = try Data(contentsOf: url, options: .mappedIfSafe)
        guard !data.isEmpty, data.count % frameBytes == 0 else {
            throw ChartSfxCacheError.corruptAsset("cached cue \(index) has \(data.count) bytes")
        }
        var samples = [Int16](repeating: 0, count: data.count / 2)
        _ = samples.withUnsafeMutableBytes { destination in
            data.copyBytes(to: destination)
        }
        return samples
    }

    // MARK: - Decoding

    /// Decodes one stereo 16-bit FLAC asset to little-endian PCM16 at `output`; returns frame count.
    private static func decodeCue(url: URL, to output: URL) throws -> Int64 {
        let file: AVAudioFile
        do {
            file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatFloat32, interleaved: false)
        } catch {
            throw ChartSfxCacheError.corruptAsset("\(url.lastPathComponent): \(error.localizedDescription)")
        }
        let format = file.processingFormat
        guard Int(format.sampleRate.rounded()) == sampleRate,
              Int(format.channelCount) == channels
        else {
            throw ChartSfxCacheError.invalidFormat(
                "\(url.lastPathComponent): \(format.sampleRate) Hz, \(format.channelCount) channels"
            )
        }
        let capacity: AVAudioFrameCount = 16_384
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity) else {
            throw ChartSfxCacheError.corruptAsset("unable to allocate a decode buffer")
        }
        var data = Data()
        data.reserveCapacity(max(0, Int(clamping: file.length)) * frameBytes)
        var totalFrames: Int64 = 0
        while file.framePosition < file.length {
            let remaining = AVAudioFrameCount(min(Int64(capacity), file.length - file.framePosition))
            buffer.frameLength = 0
            do {
                try file.read(into: buffer, frameCount: remaining)
            } catch {
                if (error as NSError).code == endOfFileOSStatus { break }
                throw ChartSfxCacheError.corruptAsset("\(url.lastPathComponent): \(error.localizedDescription)")
            }
            let frames = Int(buffer.frameLength)
            if frames == 0 { break }
            guard let channelData = buffer.floatChannelData else {
                throw ChartSfxCacheError.invalidFormat("\(url.lastPathComponent): not float PCM")
            }
            let left = channelData[0]
            let right = channelData[1]
            var interleaved = [Int16](repeating: 0, count: frames * channels)
            for frame in 0..<frames {
                interleaved[frame * 2] = ChartPcmConversion.int16Sample(left[frame])
                interleaved[frame * 2 + 1] = ChartPcmConversion.int16Sample(right[frame])
            }
            interleaved.withUnsafeBytes { raw in
                data.append(contentsOf: raw)
            }
            totalFrames += Int64(frames)
        }
        guard totalFrames > 0, data.count == Int(totalFrames) * frameBytes else {
            throw ChartSfxCacheError.corruptAsset("\(url.lastPathComponent): empty or misaligned cue PCM")
        }
        try data.write(to: output, options: .atomic)
        return totalFrames
    }

    /// `eofErr` (-39): `AVAudioFile` throws it instead of returning 0 frames when a decoder reaches
    /// the end of a Vorbis stream before the declared length (see `ChartPcmTrack`).
    static let endOfFileOSStatus: Int = -39

    private static func moveIntoPlace(from source: URL, to target: URL) {
        let fm = FileManager.default
        if fm.fileExists(atPath: target.path) { try? fm.removeItem(at: target) }
        do {
            try fm.moveItem(at: source, to: target)
        } catch {
            try? fm.copyItem(at: source, to: target)
            try? fm.removeItem(at: source)
        }
    }
}
