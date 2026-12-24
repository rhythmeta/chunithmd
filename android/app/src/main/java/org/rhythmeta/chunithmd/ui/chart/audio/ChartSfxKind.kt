package org.rhythmeta.chunithmd.ui.chart.audio

/**
 * A cue voice sample from the reference `chunithm-sfx` table.
 *
 * [index] is the CHUNPACK sample id (`assets/chart/sfx/<index>.flac`; decoded to persistent PCM
 * on first preview). The remaining fields mirror
 * the reference cue program: release envelope used when the cue is stopped, optional channel
 * group that limits how many voices of the group may sound, and per-start delayed variants for
 * chorded hold/slide/air loops (the reference picks them within a 30 ms reset window).
 */
enum class ChartSfxKind(
    val index: Int,
    val looping: Boolean = false,
    val releaseMs: Int = 0,
    val releaseCurve: Int = 0,
    val releaseAmount: Float = 1f,
    val group: Int = -1,
    /** 0 means "stop every existing voice in [group] before starting this cue". */
    val groupLimit: Int = 0,
    val comboDelaysMs: IntArray? = null,
) {
    Ex(2, releaseMs = 100, group = 2),
    HoldLoop(3, looping = true, releaseMs = 500, comboDelaysMs = intArrayOf(0, 10, 20, 30)),
    SlideLoop(3, looping = true, releaseMs = 500, comboDelaysMs = intArrayOf(0, 10, 20, 30)),
    Hit(4, releaseMs = 500, group = 6),
    HitEcho(5, releaseMs = 500, releaseCurve = 2, releaseAmount = 1f, group = 9),
    AirUpA(6, releaseMs = 500, group = 10),
    AirUpB(7, releaseMs = 500, group = 10),
    AirUpC(8, releaseMs = 500, group = 10),
    SlideEndA(9, releaseMs = 500, group = 71),
    SlideEndB(10, releaseMs = 500, group = 71),
    AirStart(11, releaseMs = 0, group = 14),
    AirLoop(12, looping = true, releaseMs = 350, group = 15, groupLimit = 4, comboDelaysMs = intArrayOf(0, 10, 20, 30)),
    AirHit(13, releaseMs = 0, group = 19),
    Flick(14, releaseMs = 0, group = 22),
    AirDown(15, releaseMs = 500, group = 48),
    CrushA(16, releaseMs = 15, group = 55),
    CrushB(17, releaseMs = 15, group = 55),
}
