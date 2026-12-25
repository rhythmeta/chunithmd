import Foundation

/// State-zero CHUNITHM play camera, a direct port of the Android `PlayCamera`.
/// Only the clip X, Y and W components are needed for CPU projection; each lane spans four
/// world units, centred on the track at X = 0.
nonisolated struct ChartCamera: Sendable {
    let width: Float
    let height: Float
    private let focal: Float

    init(width: Float, height: Float) {
        self.width = width
        self.height = height
        focal = 4.08685112 / max(width / max(height, 0.0001), 1)
    }

    func worldX(_ lane: Float) -> Float { (lane - 8) * 4 }

    func w(_ z: Float, lift: Float = 0) -> Float {
        -0.27271944 * lift - 0.96209365 * z + 57.87713
    }

    func x(_ worldX: Float, _ z: Float, lift: Float = 0) -> Float {
        width * 0.5 * (1 + focal * worldX / w(z, lift: lift))
    }

    /// Screen-space Y for a world depth and lift.
    func y(_ z: Float, lift: Float = 0) -> Float {
        let clip = 3.9319334 * lift - 1.1145637 * z - 175.07939
        return height * 0.5 * (1 - clip / w(z, lift: lift))
    }

    /// Scale applied to measure lines so their projected height stays close to the reference.
    func barScale(_ z: Float) -> Float {
        let ndc = (-1.1145637 * z - 175.07939) / w(z)
        func ground(_ y: Float) -> Float {
            (-175.07939 - y * 57.87713) / (1.1145637 - y * 0.96209365)
        }
        return (ground(ndc - 10 / 1080) - ground(ndc + 10 / 1080)) / 2.9
    }
}
