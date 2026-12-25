import Foundation

/// One decoded cue sample at the bank's sample rate.
///
/// `samples` is interleaved signed 16-bit PCM; `channels` is 1 (mono) or 2 (stereo). When
/// `loopEndFrame > loopStartFrame`, a looping voice wraps inside that sample range exactly like the
/// reference Web Audio buffer source.
nonisolated struct ChartSfxSample: Sendable {
    let samples: [Int16]
    let channels: Int
    let loopStartFrame: Int
    let loopEndFrame: Int

    init(samples: [Int16], channels: Int = 1, loopStartFrame: Int = 0, loopEndFrame: Int = 0) {
        self.samples = samples
        self.channels = channels
        self.loopStartFrame = loopStartFrame
        self.loopEndFrame = loopEndFrame
    }
}

/// SFX samples at the mixer's sample rate. Implemented by the asset/cache loader.
nonisolated protocol ChartSfxSampleProviding: AnyObject {
    var sampleRate: Int { get }

    /// Samples for `kind`, or nil when the asset is missing.
    func sample(_ kind: ChartSfxKind) -> ChartSfxSample?
}

/// Loads the CHUNPACK cue samples into memory for the PCM mixer — port of Android
/// `ChartSfxSampleBank`.
///
/// The app bundle carries the original FLAC assets; the first preview decodes them into the
/// persistent `ChartSfxCache`, and later previews read cached stereo PCM16 directly. Cues are
/// resampled with linear interpolation when the music rate is not 48 kHz, preserving the loop
/// regions in frame units.
nonisolated final class ChartSfxSampleBank: ChartSfxSampleProviding, @unchecked Sendable {
    static let assetRate = 48_000
    private static let assetChannels = 2

    /// Loop ranges from the reference `sfx/voices` sample metadata (48 kHz frames).
    static let loops: [Int: (start: Int, end: Int)] = [
        3: (139_429, 180_563),
        5: (139_429, 180_563),
        12: (178_265, 262_589),
    ]

    /// Bank rates other than `assetRate` are produced by `resampled(to:)`; `init` is internal so the
    /// loader and tests can build banks directly.
    init(sampleRate: Int, samples: [ChartSfxKind: ChartSfxSample], failureDescription: String? = nil) {
        self.sampleRate = sampleRate
        self.samples = samples
        self.failureDescription = failureDescription
        loadedKinds = ChartSfxKind.allCases.filter { samples[$0] != nil }
        missingKinds = ChartSfxKind.allCases.filter { samples[$0] == nil }
    }

    let sampleRate: Int
    private let samples: [ChartSfxKind: ChartSfxSample]

    /// Kinds that could be decoded, in declaration order (used by the renderer's debug summary).
    let loadedKinds: [ChartSfxKind]
    /// Kinds whose asset was missing or unusable.
    let missingKinds: [ChartSfxKind]
    /// Why the bank is empty, when preparation failed; for diagnostics only.
    let failureDescription: String?

    func sample(_ kind: ChartSfxKind) -> ChartSfxSample? { samples[kind] }

    var isEmpty: Bool { samples.isEmpty }

    /// Returns the bank at another output rate, preserving loop regions in frame units.
    func resampled(to targetRate: Int) -> ChartSfxSampleBank {
        if targetRate == sampleRate || targetRate <= 0 { return self }
        var converted: [ChartSfxKind: ChartSfxSample] = [:]
        converted.reserveCapacity(samples.count)
        for (kind, sample) in samples {
            let resampled = Self.resample(
                sample.samples,
                channels: sample.channels,
                from: sampleRate,
                to: targetRate
            )
            let frames = resampled.count / max(1, sample.channels)
            let hasLoop = sample.loopEndFrame > sample.loopStartFrame
            let loopStart = hasLoop
                ? min(max(Int(Int64(sample.loopStartFrame) * Int64(targetRate) / Int64(sampleRate)), 0), frames)
                : 0
            let loopEnd = hasLoop
                ? min(max(Int(Int64(sample.loopEndFrame) * Int64(targetRate) / Int64(sampleRate)), loopStart + 1), frames)
                : 0
            converted[kind] = ChartSfxSample(
                samples: resampled,
                channels: sample.channels,
                loopStartFrame: loopStart,
                loopEndFrame: loopEnd
            )
        }
        return ChartSfxSampleBank(sampleRate: targetRate, samples: converted)
    }

    // MARK: - Loading

    /// Prepares the persistent FLAC -> PCM cache at 48 kHz and loads the bank at `sampleRate`.
    /// The heavy work runs on a detached task so the caller's actor (the main actor) is never blocked.
    /// Any failure degrades to an empty bank: the music still plays.
    static func load(
        sampleRate: Int = assetRate,
        bundle: Bundle = .main
    ) async -> ChartSfxSampleBank {
        let bundlePath = bundle.bundlePath
        return await Task.detached(priority: .userInitiated) {
            let bundle = Bundle(path: bundlePath) ?? .main
            return loadSync(sampleRate: sampleRate, bundle: bundle)
        }.value
    }

    /// Synchronous variant; call from a background thread/task.
    static func loadSync(sampleRate: Int = assetRate, bundle: Bundle = .main) -> ChartSfxSampleBank {
        do {
            let directory = try ChartSfxCache.directory()
            _ = try ChartSfxCache.ensure(directory: directory, bundle: bundle)
            return loadFromCacheDirectory(directory, sampleRate: sampleRate)
        } catch {
            return ChartSfxSampleBank(
                sampleRate: sampleRate,
                samples: [:],
                failureDescription: error.localizedDescription
            )
        }
    }

    /// Loads already converted PCM files from `directory`; missing cues are skipped.
    static func loadFromCacheDirectory(
        _ directory: URL,
        sampleRate: Int = assetRate
    ) -> ChartSfxSampleBank {
        var loaded: [ChartSfxKind: ChartSfxSample] = [:]
        var byIndex: [Int: ChartSfxSample] = [:]
        for kind in ChartSfxKind.allCases {
            do {
                let sample: ChartSfxSample
                if let cached = byIndex[kind.index] {
                    sample = cached
                } else {
                    let shorts = try ChartSfxCache.readPcm(directory: directory, index: kind.index)
                    let samples = sampleRate == assetRate
                        ? shorts
                        : resample(shorts, channels: assetChannels, from: assetRate, to: sampleRate)
                    let loop = loops[kind.index]
                    sample = ChartSfxSample(
                        samples: samples,
                        channels: assetChannels,
                        loopStartFrame: loop.map { Int(Int64($0.start) * Int64(sampleRate) / Int64(assetRate)) } ?? 0,
                        loopEndFrame: loop.map { Int(Int64($0.end) * Int64(sampleRate) / Int64(assetRate)) } ?? 0
                    )
                    byIndex[kind.index] = sample
                }
                loaded[kind] = sample
            } catch {
                continue
            }
        }
        return ChartSfxSampleBank(sampleRate: sampleRate, samples: loaded)
    }

    /// Linear interpolation matching Android's `ChartSfxSampleBank.resample` (round to nearest,
    /// clamp to the signed 16-bit range).
    static func resample(_ samples: [Int16], channels: Int, from: Int, to: Int) -> [Int16] {
        guard from != to, from > 0, to > 0, channels > 0, !samples.isEmpty else { return samples }
        let inFrames = samples.count / channels
        guard inFrames > 0 else { return samples }
        let outFrames = max(1, Int(Int64(inFrames) * Int64(to) / Int64(from)))
        var out = [Int16](repeating: 0, count: outFrames * channels)
        let step = Double(from) / Double(to)
        for frame in 0..<outFrames {
            let position = Double(frame) * step
            let left = min(max(Int(position), 0), inFrames - 1)
            let right = min(left + 1, inFrames - 1)
            let fraction = position - Double(left)
            let leftBase = left * channels
            let rightBase = right * channels
            for channel in 0..<channels {
                let value = Double(samples[leftBase + channel]) * (1.0 - fraction)
                    + Double(samples[rightBase + channel]) * fraction
                let rounded = min(max(value.rounded(), -32_768.0), 32_767.0)
                out[frame * channels + channel] = Int16(clamping: Int(rounded))
            }
        }
        return out
    }
}
