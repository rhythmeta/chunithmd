import Foundation
import Shared

/// Copy the resolved timeline once, outside the AVAudioSourceNode callback.
nonisolated struct ChartMixEvent: Sendable {
    let frame: Int64
    let stopFrame: Int64
    let sampleID: Int
    let looping: Bool
    let releaseFrames: Int
    let curved: Bool

    static func build(chart: PreviewChart) -> [Self] {
        chart.sounds.map { sound in
            let kind = sound.kind
            return Self(frame: sound.frame, stopFrame: sound.stopFrame, sampleID: Int(kind.index),
                        looping: kind.looping, releaseFrames: Int(kind.releaseFrames), curved: kind.curved)
        }
    }
}
