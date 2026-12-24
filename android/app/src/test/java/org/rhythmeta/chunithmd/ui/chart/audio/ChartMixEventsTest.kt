package org.rhythmeta.chunithmd.ui.chart.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rhythmeta.chunithmd.shared.chart.C2s

class ChartMixEventsTest {
    private val rate = 48_000

    @Test fun framesAreSampleAccurate() {
        assertEquals(0L, ChartMixEvents.frameForMs(0.0, rate))
        assertEquals(48_000L, ChartMixEvents.frameForMs(1_000.0, rate))
        assertEquals(24_000L, ChartMixEvents.frameForMs(500.0, rate))
        assertEquals(1_600L, ChartMixEvents.frameForMs(33.333, rate))
    }

    @Test fun tapsAndFlicksStopBothTapChildrenAfterFiftyMs() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 0 0 0 4\nFLK 0 192 6 4", 3)
        val events = ChartMixEvents.build(chart, rate)
        assertEquals(2, events.size)
        val tap = events[0]
        assertEquals(0L, tap.frame)
        assertArrayEquals(
            intArrayOf(ChartSfxKind.Hit.ordinal, ChartSfxKind.HitEcho.ordinal),
            tap.kinds,
        )
        // Reference cue 60 stops both children (54/57) 50 ms after the tap.
        assertArrayEquals(longArrayOf(2_400L, 2_400L), tap.ends)
        val flick = events[1]
        assertEquals(48_000L, flick.frame)
        assertArrayEquals(
            intArrayOf(ChartSfxKind.Hit.ordinal, ChartSfxKind.HitEcho.ordinal, ChartSfxKind.Flick.ordinal),
            flick.kinds,
        )
        assertArrayEquals(longArrayOf(50_400L, 50_400L, -1L), flick.ends)
    }

    @Test fun holdAndSlideUseSeparateLoopCuesAndStopAtNoteEnd() {
        val hold = ChartMixEvents.build(C2s.parse("BPM 0 0 120\nHLD 0 0 2 4 192", 3), rate)
        assertEquals(2, hold.size)
        val head = hold[0]
        assertEquals(0L, head.frame)
        assertArrayEquals(
            intArrayOf(ChartSfxKind.HoldLoop.ordinal, ChartSfxKind.Hit.ordinal),
            head.kinds,
        )
        assertArrayEquals(longArrayOf(48_000L, 48_000L), head.ends)
        assertTrue(head.hasLoopingVoice())
        val tail = hold[1]
        assertEquals(48_000L, tail.frame)
        assertArrayEquals(
            intArrayOf(ChartSfxKind.SlideEndA.ordinal, ChartSfxKind.SlideEndB.ordinal),
            tail.kinds,
        )
        assertArrayEquals(longArrayOf(-1L, -1L), tail.ends)

        val slide = ChartMixEvents.build(
            C2s.parse("BPM 0 0 120\nSLD 0 0 2 4 192 8 4 SLD", 3),
            rate,
        )
        assertArrayEquals(
            intArrayOf(ChartSfxKind.SlideLoop.ordinal, ChartSfxKind.Hit.ordinal),
            slide.first().kinds,
        )
    }

    @Test fun exHoldAddsExCueFirst() {
        val chart = C2s.parse("BPM 0 0 120\nHXD 0 0 2 4 192 UP", 3)
        val events = ChartMixEvents.build(chart, rate)
        val head = events.first()
        assertEquals(ChartSfxKind.Ex.ordinal, head.kinds.first())
        assertTrue(head.kinds.contains(ChartSfxKind.HoldLoop.ordinal))
    }

    @Test fun minesEmitNoCue() {
        val chart = C2s.parse("BPM 0 0 120\nMNE 0 0 0 1\nTAP 0 192 0 1", 3)
        val events = ChartMixEvents.build(chart, rate)
        assertEquals(1, events.size)
        assertEquals(48_000L, events.single().frame)
    }

    @Test fun chordedHoldLoopsPickReferenceDelayedVariantsWithinThirtyMs() {
        // Four holds at the same step cycle the 0/10/20/30 ms pickup voices.
        val chart = C2s.parse(
            "BPM 0 0 120\nHLD 0 0 0 2 96\nHLD 0 0 2 2 96\nHLD 0 0 4 2 96\nHLD 0 0 6 2 96",
            3,
        )
        val events = ChartMixEvents.build(chart, rate)
        val delays = events.filter { e -> e.kinds.any { ChartSfxKind.entries[it] == ChartSfxKind.HoldLoop } }
            .map { e -> e.delaysMs[e.kinds.indexOf(ChartSfxKind.HoldLoop.ordinal)] }
        assertEquals(listOf(0, 10, 20, 30), delays)

        // A gap larger than the 30 ms reset window starts again from variant 0.
        val spaced = C2s.parse(
            "BPM 0 0 120\nHLD 0 0 0 2 96\nHLD 0 192 2 2 96",
            3,
        )
        val spacedDelays = ChartMixEvents.build(spaced, rate)
            .filter { e -> e.kinds.any { ChartSfxKind.entries[it] == ChartSfxKind.HoldLoop } }
            .map { e -> e.delaysMs[e.kinds.indexOf(ChartSfxKind.HoldLoop.ordinal)] }
        assertEquals(listOf(0, 0), spacedDelays)
    }

    @Test fun cueProgramsMatchReferenceReleaseAndGroupMetadata() {
        assertEquals(500, ChartSfxKind.Hit.releaseMs)
        assertEquals(2, ChartSfxKind.HitEcho.releaseCurve)
        assertEquals(500, ChartSfxKind.HitEcho.releaseMs)
        assertEquals(500, ChartSfxKind.HoldLoop.releaseMs)
        assertEquals(350, ChartSfxKind.AirLoop.releaseMs)
        assertEquals(4, ChartSfxKind.AirLoop.groupLimit)
        assertEquals(6, ChartSfxKind.Hit.group)
        assertEquals(ChartSfxKind.AirUpA.group, ChartSfxKind.AirUpB.group)
        assertEquals(ChartSfxKind.AirUpA.group, ChartSfxKind.AirUpC.group)
        assertEquals(ChartSfxKind.CrushA.group, ChartSfxKind.CrushB.group)
        assertEquals(15, ChartSfxKind.CrushA.releaseMs)
        assertEquals(100, ChartSfxKind.Ex.releaseMs)
    }
}
