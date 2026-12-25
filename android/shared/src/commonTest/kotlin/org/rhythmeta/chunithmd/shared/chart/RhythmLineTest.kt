package org.rhythmeta.chunithmd.shared.chart

import kotlin.test.*

class RhythmLineTest {
    private fun lines(vararg rows: String) =
        C2s.parse("BPM 0 0 150\n" + rows.joinToString("\n"), 3).analysis(4000f).lines

    @Test fun groundReleasesAndChords() {
        val result = lines("HLD 0 0 0 2 96", "SLD 0 0 4 2 96 6 2 SLD", "HLD 0 192 6 2 6")
        assertEquals(350.0, result.single { it.lane == RhythmLane.SLIDE }.dashMs)
        assertTrue(RhythmLine(RhythmLane.HOLD, 0.0, 350.0, 400.0) in result)
        assertTrue(RhythmLine(RhythmLane.HOLD, 800.0, 800.0, 825.0) in result)
    }

    @Test fun attachedAirUsesLastActualCheck() {
        val result = lines("HLD 0 0 0 2 96", "AIR 0 96 0 2 HLD DEF")
        assertEquals(RhythmLine(RhythmLane.HOLD, 0.0, 150.0, 400.0), result.first())
        assertEquals(RhythmLine(RhythmLane.ACTION, 400.0, 400.0, 600.0), result.last())
    }

    @Test fun visibleActionIsNotAnEarlyRelease() {
        val result = lines("TAP 0 0 0 2", "AHD 0 0 0 2 TAP 96 DEF",
            "TAP 0 0 4 2", "ASC 0 0 4 2 TAP 5 96 6 2 5 DEF")
        assertTrue(RhythmLine(RhythmLane.AIR_HOLD, 0.0, 400.0, 400.0) in result)
        assertTrue(RhythmLine(RhythmLane.ACTION, 400.0, 400.0, 500.0) in result)
        assertTrue(RhythmLine(RhythmLane.AIR_SLIDE, 0.0, 200.0, 400.0) in result)
        assertEquals(200.0, lines("TAP 0 0 0 2", "AHX 0 0 0 2 TAP 96 DEF").single().dashMs)
    }

    @Test fun overlappingCrushSamplesKeepOneDashedWindow() {
        val window = lines("ALD 0 0 2 2 24 5 96 2 2 1 NON DEF").single()
        assertEquals(666.667, window.endMs, .001)
    }

    @Test fun actionWindowsUseAttachmentAndDirection() {
        for ((type, expected) in listOf("AIR" to 150.0, "ADR" to 100.0)) {
            val action = lines("TAP 0 0 0 2", "$type 0 0 0 2 TAP DEF").single()
            assertEquals(expected, action.endMs)
        }
        assertEquals(150.0, lines("FLK 0 0 0 2", "ADW 0 0 0 2 FLK DEF").single().endMs)
        assertEquals(266.667, lines("ALD 0 0 2 2 38400 5 1 2 2 1 NON DEF").single().endMs, .001)
    }
}
