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

/// Independent of the music file's sample rate. All samples and loop points stay at 48 kHz.
nonisolated final class ChartSfxSampleBank: Sendable {
    static let assetRate = 48_000
    let samples: [Int: ChartSfxSample]

    init(samples: [Int: ChartSfxSample]) {
        self.samples = samples
    }

    static func loadSync(bundle: Bundle = .main) -> ChartSfxSampleBank {
        do {
            let directory = try ChartSfxCache.directory()
            try ChartSfxCache.ensure(directory: directory, bundle: bundle)
            return try loadFromCacheDirectory(directory)
        } catch {
            return ChartSfxSampleBank(samples: [:])
        }
    }

    static func loadFromCacheDirectory(_ directory: URL) throws -> ChartSfxSampleBank {
        let loops = [3: (139_429, 180_563), 5: (139_429, 180_563), 12: (178_265, 262_589)]
        var loaded: [Int: ChartSfxSample] = [:]
        for id in ChartSfxCache.cueIndices {
            let pcm = try ChartSfxCache.readPcm(directory: directory, index: id)
            loaded[id] = ChartSfxSample(samples: pcm, channels: 2,
                                        loopStartFrame: loops[id]?.0 ?? 0, loopEndFrame: loops[id]?.1 ?? 0)
        }
        return ChartSfxSampleBank(samples: loaded)
    }
}
