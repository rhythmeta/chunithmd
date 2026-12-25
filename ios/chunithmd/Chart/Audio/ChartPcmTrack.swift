import AVFoundation
import Foundation
import os
import Shared

/// Read-only random access to the decoded music PCM cache. Frames are interleaved stereo 16-bit,
/// addressed by music frame so seeking never has to rewind a decoder by hand.
nonisolated protocol ChartPcmFrameSource: AnyObject {
    var frameCount: Int64 { get }

    /// False while a background decoder may still deliver frames (used for starvation metrics).
    var isComplete: Bool { get }

    /// Reads up to `frames` frames starting at `startFrame`; returns the frames actually written.
    func readFrames(startFrame: Int64, into out: inout [Int16], outOffset: Int, frames: Int) -> Int

    func close()
}

nonisolated extension ChartPcmFrameSource {
    var isComplete: Bool { true }

    func close() {}
}

/// Structural completeness check for the Ogg container. `stb_vorbis` happily returns the frames it
/// decoded so far for a truncated stream, so the software fallback validates every page's declared
/// length before decoding (AVAudioFile rejects truncated streams by itself). A complete file ends
/// exactly at the end of its last page.
nonisolated enum ChartOggValidator {
    static func isComplete(_ data: Data) -> Bool {
        data.withUnsafeBytes { raw -> Bool in
            let count = raw.count
            guard count >= 27 else { return false }
            let bytes = raw.bindMemory(to: UInt8.self)
            var offset = 0
            var pages = 0
            while offset < count {
                guard offset + 27 <= count else { return false }
                guard bytes[offset] == 0x4F, bytes[offset + 1] == 0x67,
                      bytes[offset + 2] == 0x67, bytes[offset + 3] == 0x53,   // "OggS"
                      bytes[offset + 4] == 0                                    // stream structure version
                else { return false }
                let segments = Int(bytes[offset + 26])
                let segmentEnd = offset + 27 + segments
                guard segmentEnd <= count else { return false }
                var bodySize = 0
                for index in 0..<segments { bodySize += Int(bytes[offset + 27 + index]) }
                let pageEnd = segmentEnd + bodySize
                guard pageEnd <= count else { return false }
                offset = pageEnd
                pages += 1
            }
            return pages > 0 && offset == count
        }
    }
}

/// Float -> signed 16-bit conversion used by both the music decoder and the SFX cache.
nonisolated enum ChartPcmConversion {
    @inline(__always)
    static func int16Sample(_ value: Float) -> Int16 {
        let scaled = (Double(value) * 32_768.0).rounded()
        guard scaled.isFinite else { return 0 }
        return Int16(clamping: Int(max(-32_768.0, min(32_767.0, scaled))))
    }
}

/// Thread-safe, append-only store for interleaved stereo 16-bit samples (port of maimaid's
/// `ChartPcmChunkBuffer`).
///
/// The decode task appends while the audio thread reads, so every access is guarded by one lock;
/// both operations are pure array copies, which keeps the audio thread's critical section far below
/// one output buffer. The buffer is append-only (and therefore unbounded for a whole track) because
/// a fixed ring would force decoder backpressure and would make "seek anywhere" impossible without
/// a full decoder restart.
nonisolated final class ChartPcmChunkBuffer: @unchecked Sendable {
    static let defaultChunkSamples = 1 << 15

    private struct Storage: Sendable {
        var chunks: [[Int16]] = []
        var current: [Int16]
        var used = 0
        var totalSamples: Int64 = 0
        var baseSample: Int64 = 0
    }

    private let chunkSamples: Int
    private let lock: OSAllocatedUnfairLock<Storage>

    init(chunkSamples: Int = ChartPcmChunkBuffer.defaultChunkSamples) {
        let size = max(1, chunkSamples)
        self.chunkSamples = size
        lock = OSAllocatedUnfairLock(initialState: Storage(current: [Int16](repeating: 0, count: size)))
    }

    /// Samples currently available (interleaved, so two per frame).
    var availableSamples: Int64 { lock.withLockUnchecked { $0.totalSamples } }

    var availableFrames: Int64 { availableSamples / 2 }

    /// First sample kept in the buffer; non-zero after a decoder restart at a seek target.
    var base: Int64 { lock.withLockUnchecked { $0.baseSample } }

    func append(_ source: [Int16], offset: Int, count: Int) {
        guard count > 0, offset >= 0, offset + count <= source.count else { return }
        lock.withLockUnchecked { storage in
            var read = offset
            var remaining = count
            while remaining > 0 {
                if storage.used == storage.current.count {
                    storage.chunks.append(storage.current)
                    storage.current = [Int16](repeating: 0, count: chunkSamples)
                    storage.used = 0
                }
                let copy = min(remaining, storage.current.count - storage.used)
                let destination = storage.used
                for index in 0..<copy {
                    storage.current[destination + index] = source[read + index]
                }
                storage.used += copy
                storage.totalSamples += Int64(copy)
                read += copy
                remaining -= copy
            }
        }
    }

    func readFrames(startFrame: Int64, into out: inout [Int16], outOffset: Int, frames: Int) -> Int {
        guard frames > 0, outOffset >= 0 else { return 0 }
        return lock.withLockUnchecked { storage -> Int in
            let chunk = Int64(chunkSamples)
            let startSample = startFrame * 2 - storage.baseSample
            guard startSample >= 0, startSample < storage.totalSamples else { return 0 }
            let available = Int(min(Int64(frames) * 2, storage.totalSamples - startSample))
            guard available > 0, out.count >= outOffset + available else { return 0 }
            var sample = startSample
            var written = 0
            var remaining = available
            while remaining > 0 {
                let chunkIndex = Int(sample / chunk)
                let withinChunk = Int(sample % chunk)
                let isSealed = chunkIndex < storage.chunks.count
                let sourceChunk = isSealed ? storage.chunks[chunkIndex] : storage.current
                let chunkAvailable = isSealed ? sourceChunk.count : storage.used
                if withinChunk >= chunkAvailable { break }
                let copy = min(remaining, chunkAvailable - withinChunk)
                for index in 0..<copy {
                    out[outOffset + written + index] = sourceChunk[withinChunk + index]
                }
                sample += Int64(copy)
                written += copy
                remaining -= copy
            }
            return available / 2
        }
    }

    func clear() {
        lock.withLockUnchecked { storage in
            storage.chunks.removeAll(keepingCapacity: false)
            storage.current = [Int16](repeating: 0, count: chunkSamples)
            storage.used = 0
            storage.totalSamples = 0
            storage.baseSample = 0
        }
    }

    /// Drops everything and makes `startFrame` the first frame this buffer can serve.
    func resetAt(startFrame: Int64) {
        lock.withLockUnchecked { storage in
            storage.chunks.removeAll(keepingCapacity: false)
            storage.current = [Int16](repeating: 0, count: chunkSamples)
            storage.used = 0
            storage.totalSamples = 0
            storage.baseSample = startFrame * 2
        }
    }
}

/// In-memory source used by tests and as a fallback for very small tracks.
nonisolated final class ChartMemoryPcmSource: ChartPcmFrameSource, Sendable {
    private let samples: [Int16]
    let frameCount: Int64

    init(_ samples: [Int16]) {
        self.samples = samples
        frameCount = Int64(samples.count / 2)
    }

    func readFrames(startFrame: Int64, into out: inout [Int16], outOffset: Int, frames: Int) -> Int {
        guard frames > 0, startFrame >= 0, startFrame < frameCount else { return 0 }
        let available = Int(min(Int64(frames), frameCount - startFrame))
        guard out.count >= outOffset + available * 2 else { return 0 }
        let sourceIndex = Int(startFrame * 2)
        for index in 0..<(available * 2) {
            out[outOffset + index] = samples[sourceIndex + index]
        }
        return available
    }
}

/// Decodes a downloaded Ogg Vorbis track from the cache into memory on a background task and
/// exposes the growing PCM buffer to the mixer.
///
/// Primary decoder: `AVAudioFile` (native Ogg Vorbis support on iOS 26+ / macOS). It decodes
/// progressively: `awaitReady` returns after a short lead is decoded and the mixer simply reads
/// whatever is available afterwards. A seek past the decoded frontier restarts `AVAudioFile` at the
/// target frame.
///
/// Fallback decoder: the bundled `stb_vorbis` C helper (`chunithm_decode_vorbis`), used when
/// `AVAudioFile` cannot open/read the file (notably the iOS simulator runtime, whose AVFoundation
/// has no Vorbis decoder). It decodes the whole file into memory at once.
nonisolated final class ChartPcmTrack: ChartPcmFrameSource, @unchecked Sendable {
    /// Lead time decoded before playback is allowed to start.
    static let prerollMs: Int64 = 400
    /// Generous budget: the AVAudioFile path normally needs well under a second, and the software
    /// fallback decodes the whole file before publishing any frames.
    private static let readyTimeout: Duration = .seconds(15)
    private static let decodeChunkFrames: AVAudioFrameCount = 16_384

    private struct State: Sendable {
        var sampleRate = 0
        var durationMs = 0.0
        var declaredFrameCount: Int64 = 0
        var isComplete = false
        var isClosed = false
        var failure: String?
        var pendingSeekFrame: Int64 = -1
        var started = false
        var decodeTask: Task<Void, Never>?
    }

    private let url: URL
    private let buffer = ChartPcmChunkBuffer()
    private let lock = OSAllocatedUnfairLock(initialState: State())

    init(url: URL) {
        self.url = url
    }

    var sampleRate: Int { lock.withLockUnchecked { $0.sampleRate } }

    var durationMs: Double { lock.withLockUnchecked { $0.durationMs } }

    var failureDescription: String? { lock.withLockUnchecked { $0.failure } }

    var frameCount: Int64 {
        let declared = lock.withLockUnchecked { $0.declaredFrameCount }
        if declared > 0 { return declared }
        return buffer.base / 2 + buffer.availableFrames
    }

    var isComplete: Bool { lock.withLockUnchecked { $0.isComplete } }

    /// First frame the buffer can still serve (moves forward after a decoder restart).
    var baseFrame: Int64 { buffer.base / 2 }

    /// One past the last decodable frame currently in memory.
    var decodedFrames: Int64 { baseFrame + buffer.availableFrames }

    func readFrames(startFrame: Int64, into out: inout [Int16], outOffset: Int, frames: Int) -> Int {
        buffer.readFrames(startFrame: startFrame, into: &out, outOffset: outOffset, frames: frames)
    }

    /// Starts the background decode. Idempotent.
    func start() {
        var shouldStart = false
        var alreadyClosed = false
        lock.withLockUnchecked { state in
            if state.isClosed {
                alreadyClosed = true
            } else if !state.started {
                state.started = true
                shouldStart = true
            }
        }
        guard shouldStart, !alreadyClosed else { return }
        let task = Task.detached(priority: .userInitiated) { [self] in
            await decodeLoop()
        }
        lock.withLockUnchecked { $0.decodeTask = task }
    }

    /// Suspends until the format is known and a short lead is decoded, or the track failed.
    func awaitReady() async -> Bool {
        let deadline = ContinuousClock.now + Self.readyTimeout
        while true {
            let snapshot = lock.withLockUnchecked { $0 }
            if snapshot.failure != nil || snapshot.isClosed { return false }
            let prerollFrames = Int64(snapshot.sampleRate) * Self.prerollMs / 1000
            if snapshot.sampleRate > 0, buffer.availableFrames >= prerollFrames { return true }
            if snapshot.isComplete { return snapshot.sampleRate > 0 && buffer.availableFrames > 0 }
            if ContinuousClock.now >= deadline {
                // A slow decode may not have delivered a full preroll in time; start with what is
                // decoded if anything at all is available.
                return snapshot.sampleRate > 0 && buffer.availableFrames > 0
            }
            try? await Task.sleep(for: .milliseconds(5))
        }
    }

    /// Asks the decoder to jump to `frame`. Used when a seek lands outside the decoded range while
    /// the progressive `AVAudioFile` decode is still in flight.
    func requestSeek(frame: Int64) {
        lock.withLockUnchecked { state in
            guard !state.isComplete, !state.isClosed else { return }
            state.pendingSeekFrame = max(0, frame)
        }
    }

    func close() {
        let task = lock.withLockUnchecked { state -> Task<Void, Never>? in
            state.isClosed = true
            let task = state.decodeTask
            state.decodeTask = nil
            return task
        }
        task?.cancel()
        buffer.clear()
    }

    // MARK: - Decoding

    private func decodeLoop() async {
        if await decodeWithAVAudioFile() { return }
        if lock.withLockUnchecked({ $0.isClosed }) { return }
        decodeWithSoftwareVorbis()
    }

    /// Returns true when the track was decoded (or the track was closed); false when AVAudioFile
    /// could not decode anything, in which case nothing has been published and the caller falls back
    /// to `stb_vorbis`.
    private func decodeWithAVAudioFile() async -> Bool {
        do {
            let file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatFloat32, interleaved: false)
            let format = file.processingFormat
            let rate = Int(format.sampleRate.rounded())
            guard rate > 0, format.channelCount > 0 else { return false }
            let channels = Int(format.channelCount)
            let length = file.length
            let capacity: AVAudioFrameCount = Self.decodeChunkFrames
            guard let pcm = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity) else { return false }

            var published = false
            var totalRead: Int64 = 0
            while true {
                if lock.withLockUnchecked({ $0.isClosed }) { return true }
                if let target = takePendingSeek() {
                    file.framePosition = min(max(0, target), max(0, length))
                    buffer.resetAt(startFrame: file.framePosition)
                }
                var request = capacity
                if length > 0 {
                    let remaining = length - file.framePosition
                    if remaining <= 0 { break }
                    request = AVAudioFrameCount(min(Int64(capacity), remaining))
                }
                pcm.frameLength = 0
                do {
                    try file.read(into: pcm, frameCount: request)
                } catch {
                    // `AVAudioFile` throws eofErr (-39) after the last decodable Vorbis frame even
                    // when `frameCount` was clamped to the declared remaining length (its declared
                    // length can exceed what it decodes by the Vorbis priming frames). Treat that
                    // as a clean end of stream. Before anything was published, give up so the
                    // software decoder can take over; afterwards a tail error just ends the stream.
                    if (error as NSError).code != ChartSfxCache.endOfFileOSStatus, !published {
                        return false
                    }
                    break
                }
                let frames = Int(pcm.frameLength)
                if frames == 0 { break }
                if !published {
                    // Publish the format only after the first real chunk decoded; a failed open /
                    // first read therefore leaves the state clean for the software fallback.
                    lock.withLockUnchecked { state in
                        state.sampleRate = rate
                        state.declaredFrameCount = length
                        state.durationMs = length > 0 ? Double(length) * 1000.0 / Double(rate) : 0
                    }
                    published = true
                }
                append(pcm, channels: channels)
                totalRead += Int64(frames)
                if length > 0 && file.framePosition >= length { break }
                await Task.yield()
            }
            guard published, totalRead > 0 else { return false }
            finishDecode(declaredFrameCount: length)
            return true
        } catch {
            return false
        }
    }

    /// Whole-file `stb_vorbis` decode used when `AVAudioFile` cannot read the Ogg Vorbis stream.
    private func decodeWithSoftwareVorbis() {
        do {
            let data = try Data(contentsOf: url, options: .mappedIfSafe)
            guard !data.isEmpty, data.count <= Int(Int32.max) else {
                markFailure("Unable to decode \(url.lastPathComponent)")
                return
            }
            // stb_vorbis returns partial frames for a truncated stream; reject an incomplete Ogg
            // container up front so a corrupt cache is evicted and re-downloaded.
            guard ChartOggValidator.isComplete(data) else {
                markFailure("Chart audio file is truncated")
                return
            }
            var pointer: UnsafeMutablePointer<Int16>?
            var frames: Int32 = 0
            var channels: Int32 = 0
            var rate: Int32 = 0
            let ok: Int32 = data.withUnsafeBytes { raw in
                let base = raw.bindMemory(to: UInt8.self).baseAddress
                return chunithm_decode_vorbis(base, Int32(data.count), &pointer, &frames, &channels, &rate)
            }
            guard ok != 0, let samples = pointer, frames > 0, channels > 0, rate > 0 else {
                if let pointer { chunithm_free_vorbis(pointer) }
                markFailure("Unable to decode \(url.lastPathComponent)")
                return
            }
            defer { chunithm_free_vorbis(samples) }
            if lock.withLockUnchecked({ $0.isClosed }) { return }
            let frameCount = Int(frames)
            let stereo = Self.convertToStereo(samples, frames: frameCount, channels: Int(channels))
            lock.withLockUnchecked { state in
                state.sampleRate = Int(rate)
                state.declaredFrameCount = Int64(frameCount)
                state.durationMs = Double(frameCount) * 1000.0 / Double(rate)
            }
            if lock.withLockUnchecked({ $0.isClosed }) { return }
            buffer.append(stereo, offset: 0, count: stereo.count)
            finishDecode(declaredFrameCount: Int64(frameCount))
        } catch {
            markFailure(error.localizedDescription)
        }
    }

    /// Records the final actual frame count (which can differ from the container's declared length
    /// by the Vorbis priming frames), then marks the track complete.
    private func finishDecode(declaredFrameCount: Int64) {
        let actual = buffer.base == 0 ? buffer.availableFrames : 0
        lock.withLockUnchecked { state in
            guard !state.isClosed else { return }
            if state.sampleRate > 0 {
                if actual > 0 {
                    state.declaredFrameCount = actual
                    state.durationMs = Double(actual) * 1000.0 / Double(state.sampleRate)
                } else if state.declaredFrameCount <= 0 {
                    state.declaredFrameCount = declaredFrameCount
                }
            }
            state.isComplete = true
        }
    }

    private func markFailure(_ message: String) {
        lock.withLockUnchecked { state in
            if !state.isClosed { state.failure = message }
        }
    }

    private func takePendingSeek() -> Int64? {
        lock.withLockUnchecked { state in
            let frame = state.pendingSeekFrame
            state.pendingSeekFrame = -1
            return frame >= 0 ? frame : nil
        }
    }

    /// Converts one `AVAudioFile` decoder buffer into interleaved stereo and appends it. Mono is
    /// duplicated to both channels, stereo is copied, anything wider is averaged.
    private func append(_ source: AVAudioPCMBuffer, channels: Int) {
        guard let channelData = source.floatChannelData else { return }
        let frames = Int(source.frameLength)
        guard frames > 0, channels > 0 else { return }
        var stereo = [Int16](repeating: 0, count: frames * 2)
        let left = channelData[0]
        if channels == 1 {
            for frame in 0..<frames {
                let value = ChartPcmConversion.int16Sample(left[frame])
                stereo[frame * 2] = value
                stereo[frame * 2 + 1] = value
            }
        } else if channels == 2 {
            let right = channelData[1]
            for frame in 0..<frames {
                stereo[frame * 2] = ChartPcmConversion.int16Sample(left[frame])
                stereo[frame * 2 + 1] = ChartPcmConversion.int16Sample(right[frame])
            }
        } else {
            for frame in 0..<frames {
                var sum: Float = 0
                for channel in 0..<channels {
                    sum += channelData[channel][frame]
                }
                let value = ChartPcmConversion.int16Sample(sum / Float(channels))
                stereo[frame * 2] = value
                stereo[frame * 2 + 1] = value
            }
        }
        buffer.append(stereo, offset: 0, count: stereo.count)
    }

    private static func convertToStereo(
        _ source: UnsafePointer<Int16>,
        frames: Int,
        channels: Int
    ) -> [Int16] {
        var stereo = [Int16](repeating: 0, count: frames * 2)
        if channels == 2 {
            stereo.withUnsafeMutableBufferPointer { destination in
                if let base = destination.baseAddress {
                    base.update(from: source, count: frames * 2)
                }
            }
        } else if channels == 1 {
            for frame in 0..<frames {
                let value = source[frame]
                stereo[frame * 2] = value
                stereo[frame * 2 + 1] = value
            }
        } else {
            let channelCount = Int32(channels)
            for frame in 0..<frames {
                var sum: Int32 = 0
                for channel in 0..<channels {
                    sum += Int32(source[frame * channels + channel])
                }
                let value = Int16(clamping: sum / channelCount)
                stereo[frame * 2] = value
                stereo[frame * 2 + 1] = value
            }
        }
        return stereo
    }
}
