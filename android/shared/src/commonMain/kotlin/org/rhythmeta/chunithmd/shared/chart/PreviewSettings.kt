package org.rhythmeta.chunithmd.shared.chart

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PreviewSettings(
    val speedRow: Int = ChartMotion.DEFAULT_ROW,
    val rate: Float = 1f,
    /** Horizontal flow multiplier of the rhythm lane (0.5x–2x), independent of the music rate. */
    val rhythmSpeed: Float = 1f,
    val keepSpeed: Boolean = false,
    val mirror: Boolean = false,
    val showJudge: Boolean = true,
    val showHitEffects: Boolean = true,
    val judgePosition: Int = 0,
    val divider: Int = 2,
    val wall: Int = 1,
    val music: Float = .8f,
    val effects: Float = .6f,
    val disableFullscreenGestures: Boolean = false,
) {
    init {
        require(speedRow in 0..ChartMotion.LAST_ROW && rate in .1f..2f && rhythmSpeed in .5f..2f)
        require(judgePosition in 0..3 && divider in 0..4 && wall in 1..17)
        require(music in 0f..1f && effects in 0f..1f)
    }

    fun speedScale(actualRate: Float) = if (keepSpeed) 1f / actualRate else 1f
    fun encode() = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(value: String?) = runCatching {
            Json.decodeFromString(serializer(), value ?: "{}")
        }.getOrElse { PreviewSettings() }
    }
}
