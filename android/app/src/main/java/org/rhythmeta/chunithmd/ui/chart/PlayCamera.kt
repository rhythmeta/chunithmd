package org.rhythmeta.chunithmd.ui.chart

/**
 * State-zero play camera. Only the clip X, Y and W components are needed for
 * Canvas. Each lane spans four world units, centred on the track at X = 0.
 */
internal class PlayCamera(val width: Float, val height: Float) {
    private val focal = 4.08685112f / (width / height).coerceAtLeast(1f)

    val horizontalScale = width * .5f * focal

    fun worldX(lane: Float) = (lane - 8f) * 4f

    fun w(z: Float, lift: Float) = -.27271944f * lift - .96209365f * z + 57.87713f

    fun x(worldX: Float, z: Float, lift: Float = 0f) =
        width * .5f * (1f + focal * worldX / w(z, lift))

    fun barScale(z: Float): Float {
        val ndc = (-1.1145637f * z - 175.07939f) / w(z, 0f)
        fun ground(y: Float) = (-175.07939f - y * 57.87713f) / (1.1145637f - y * .96209365f)
        return (ground(ndc - 10f / 1080f) - ground(ndc + 10f / 1080f)) / 2.9f
    }

    fun y(z: Float, lift: Float = 0f): Float {
        val clip = 3.9319334f * lift - 1.1145637f * z - 175.07939f
        return height * .5f * (1f - clip / w(z, lift))
    }
}
