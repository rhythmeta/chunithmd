package org.rhythmeta.chunithmd.shared.chart

import kotlin.test.*
import org.rhythmeta.chunithmd.shared.CatalogSheet
import org.rhythmeta.chunithmd.shared.CatalogSong

class C2sTest {
    @Test fun motionIndexesMatchLinearScanAcrossOverlapsAndSeeks() {
        // At 125 BPM one tick is 5 ms. Short nested changes end before the outer one.
        val changes = listOf(
            Triple(0, 24, 0.5f), Triple(48, 240, 1.75f),
            Triple(60, 24, -1f), Triple(96, 48, 2f), Triple(240, 96, 0.25f),
        )
        val timeline = Timeline(buildList {
            add(C2sRow(listOf("BPM", "0", "0", "125"), 384))
            for ((start, length, rate) in changes) {
                for (type in listOf("SFL", "DCM")) {
                    add(C2sRow(listOf(type, "0", "$start", "$length", "$rate"), 384))
                }
            }
        })
        for (i in 1800 downTo 0) {
            val now = i.toFloat()
            val target = now + 321.25f
            var expected = target
            for ((start, length, rate) in changes) {
                val overlap = minOf(target, (start + length) * 5f) - maxOf(now, start * 5f)
                if (overlap > 0f) expected += overlap * (rate - 1f)
            }
            assertEquals(expected, timeline.adjust(now, target, 0))
            val active = changes.firstOrNull { (start, length, _) ->
                now >= start * 5f && now < (start + length) * 5f
            }
            assertEquals(active?.third ?: 1f, timeline.scrollAt(now - 1f))
        }
    }

    @Test fun barSearchExcludesCurrentBarAfterSeeking() {
        val chart = C2s.parse("BPM 0 0 120\nTAP 10 0 4 2", 3)
        for (bar in chart.bars.asReversed()) {
            for (ms in listOf(bar - 1f, bar, bar + 1f)) {
                assertEquals(chart.bars.count { it <= ms }, chart.firstBarAfter(ms))
            }
        }
    }

    @Test fun decorativeCrushPathsDoNotAffectRhythmOrDensity() {
        val playable = """
            BPM 0 0 142
            TAP 0 96 4 2
            ALD 0 192 2 2 38400 5 1 2 2 1 NON DEF
        """.trimIndent()
        val decorated = C2s.parse(playable + "\n" + """
            ALD 0 4 7 1 0 1 270 7 1 1 BLK DEF
            ALD 0 96 7 2 0 1 274 7 2 1 RED DEF
        """.trimIndent(), 3)
        assertEquals(2, decorated.notes.count { it.kind == NoteKind.Crush && it.samples.isEmpty() })
        val analysis = decorated.analysis(2000f)
        assertEquals(C2s.parse(playable, 3).analysis(2000f).steps, analysis.steps)
        assertEquals(listOf(RhythmStepKind.TAP, RhythmStepKind.AIR), analysis.steps.map { it.kind })
        assertEquals(1, analysis.density.buckets.sumOf { it.air })
        assertEquals(2, analysis.density.buckets.sumOf { it.total })
    }

    private val chart = """
        BPM 0 0 120
        BPM 0 192 60
        SLP 0 96 96 0 0
        HXD 0 0 4 4 96 UP
        AHD 0 96 4 4 HLD 96 DEF
        AHX 0 192 4 4 AHD 96
        SLC 0 288 0 3 96 5 3 SLD
        SLD 1 0 5 3 96 12 4 SLD
        ADL 1 96 12 4 SLD PNK
    """.trimIndent()

    @Test fun mineSupportsAirAttachmentsAndUsesTheDelayedMineThreshold() {
        val result = C2s.parse("""
            BPM 0 0 193
            MNE 1 0 0 4
            AIR 1 0 0 4 MNE DEF
            MNE 1 0 4 4
            ASD 1 0 4 4 MNE 5 96 4 4 5 DEF
        """.trimIndent(), 4)
        assertEquals(2, result.notes.count { it.kind == NoteKind.Mine && it.attachedAir })
        assertEquals(1, result.notes.count { it.kind == NoteKind.Air })
        assertEquals(1, result.notes.count { it.kind == NoteKind.AirSlide })
        assertEquals(149, result.judgments.first().step)
        assertEquals(120, ChartClock.judgmentStep(NoteKind.Mine, 1000f, true))
    }

    @Test fun exPromotionRequiresFullCoverageAndKeepsTheFirstLaneDirection() {
        val result = C2s.parse("""
            BPM 0 0 120
            SLD 1 0 0 4 96 8 4 NCL
            HLD 1 0 0 5 96
            CHR 1 0 0 2 LC
            CHR 1 0 2 2 RC
        """.trimIndent(), 3)
        val slide = result.notes.single { it.kind == NoteKind.Slide }
        assertTrue(slide.ncl && slide.ex)
        assertEquals("lcircle", slide.direction)
        assertFalse(result.notes.single { it.kind == NoteKind.Hold }.ex)
    }

    @Test fun crossingAirSlidesMatchThePreviousHeightAndJointType() {
        val result = C2s.parse("""
            BPM 0 0 120
            TAP 0 0 0 2
            TAP 0 0 8 2
            ASC 0 0 0 2 TAP 5 48 4 2 3 DEF
            ASD 0 0 8 2 TAP 5 48 4 2 5 DEF
            ASD 0 48 4 2 ASD 5 48 8 2 5 DEF
            ASD 0 48 4 2 ASC 3 48 0 2 5 DEF
        """.trimIndent(), 3)
        val slides = result.notes.filter { it.kind == NoteKind.AirSlide }
        assertEquals(2, slides.size)
        for (slide in slides) assertEquals(slide.points.first().left, slide.points.last().left)
    }

    @Test fun separatesMusicFromTravelAndSelectsExactDifficulty() {
        val result = C2s.parse(chart, 5)
        assertEquals(5, result.difficulty)
        assertEquals(listOf(0f, 3000f), result.bars)
        assertEquals(7, result.density(5000f, 5).sum())
        assertEquals(500f, result.distanceAt(850f))
        assertEquals(1500f, result.distanceAt(2000f))
        val hold = result.notes.single { it.kind == NoteKind.Hold }
        assertTrue(hold.ex)
        assertEquals(8f, hold.points.first().right)
        assertEquals(500f, hold.points.last().ms)
        val chain = result.notes.single { it.kind == NoteKind.AirHold }
        assertEquals(listOf(500f, 1000f, 2000f), chain.points.map { it.ms })
        assertFalse(chain.points.last().visible)
        val slide = result.notes.single { it.kind == NoteKind.Slide }
        assertFalse(slide.points[1].visible)
        val air = result.notes.single { it.kind == NoteKind.Air }
        assertEquals(4000f, air.points.single().ms)
        assertEquals(12f, air.points.single().left)
        assertEquals("downleft", air.direction)
        assertFailsWith<ChartUnavailable> { C2s.parse("BPM 0 0 120", 4) }
    }

    @Test fun previewSettingsPreserveVisualSpeed() {
        val motion = C2s.parse("BPM 0 0 120\nTAP 0 0 0 1", 3).motion()
        val settings = PreviewSettings(keepSpeed = true, wall = 17, rate = .1f, music = 0f)
        assertEquals(settings, PreviewSettings.decode(settings.encode()))
        assertEquals(PreviewSettings(), PreviewSettings.decode("""{"wall":18}"""))
        val old = PreviewSettings.decode("""{"showJudge":false}""")
        assertTrue(old.showHitEffects)
        assertFalse(old.disableFullscreenGestures)
        val locked = old.copy(disableFullscreenGestures = true)
        assertEquals(locked, PreviewSettings.decode(locked.encode()))
        assertFalse(old.showJudge)
        val noEffects = settings.copy(showHitEffects = false)
        assertEquals(noEffects, PreviewSettings.decode(noEffects.encode()))
        // Rhythm lane speed defaults to 1x for older saved settings and persists independently.
        assertEquals(1f, PreviewSettings.decode("""{"rate":0.5}""").rhythmSpeed)
        val rhythm = PreviewSettings(rhythmSpeed = 1.75f)
        assertEquals(rhythm, PreviewSettings.decode(rhythm.encode()))
        assertEquals(1.75f, rhythm.rhythmSpeed)
        assertFailsWith<IllegalArgumentException> { PreviewSettings(rhythmSpeed = 0.4f) }
        assertFailsWith<IllegalArgumentException> { PreviewSettings(rhythmSpeed = 2.1f) }
        for (rate in listOf(.1f, .5f, 1f, 2f)) {
            motion.seek(1000f, settings.speedRow, settings.speedScale(rate))
            assertEquals(-353f, motion.barDepth(1000f + 500f * rate), .001f)
        }
    }

    @Test fun speedRowsAndMotionAreStableAfterSeeking() {
        assertEquals("8", ChartMotion.speedLabel(ChartMotion.DEFAULT_ROW))
        assertEquals("14.75", ChartMotion.speedLabel(55))
        assertEquals("16", ChartMotion.speedLabel(57))
        assertEquals("SONIC", ChartMotion.speedLabel(ChartMotion.LAST_ROW))
        val score = C2s.parse(chart, 5)
        val motion = score.motion()
        val slide = score.notes.single { it.kind == NoteKind.Slide }.points.first()
        motion.seek(500f, 28)
        val atStop = motion.depth(slide, NoteKind.Slide)
        assertTrue(motion.lookAheadMs() > 1300f)
        motion.seek(4000f, 61)
        motion.seek(500f, 28)
        assertEquals(atStop, motion.depth(slide, NoteKind.Slide))
    }

    @Test fun previewTabsUseCurrentTypeAndEndWithHighestAvailableDifficulty() {
        val song = CatalogSong("name", "Name", sheets = listOf(
            CatalogSheet("std", "ultima"), CatalogSheet("we", "【止】", "☆☆"),
            CatalogSheet("std", "master"), CatalogSheet("std", "basic"),
        ))
        val index = PreviewIndex.parse("""
            {
              "schemaVersion": 1,
              "version": "2.50.14",
              "songs": [
                {"title":"Name","id":1,"audio":"audio/1.ogg","charts":[
                  {"type":3,"path":"charts/1/0001_03.c2s"},{"type":0,"path":"charts/1/0001_00.c2s"}]},
                {"title":"Name","id":8001,"audio":"audio/1.ogg","we_kanji":"止","charts":[
                  {"type":5,"path":"charts/8001/8001_04.c2s"}]}
              ]
            }
        """.trimIndent())
        assertEquals(listOf("basic", "master"), index.options(song, "std").map { it.label })
        val we = index.options(song, "we").single()
        assertEquals("charts/8001/8001_04.c2s", we.chartPath)
        assertEquals("audio/1.ogg", we.audioPath)
        assertEquals(5, we.level)
        assertEquals("止", we.rating)
    }


    @Test fun zeroDenominatorMeterTerminatesBarGeneration() {
        // Melodiniq MASTER/ULTIMA end their meter list with a zero denominator (4/0).
        // It is a terminator, not a playable 4/0 meter: keep one final line and stop.
        val result = C2s.parse("""
            BPM 0 0 120
            MET 0 0 4 4
            MET 2 0 4 0
            TAP 0 0 0 1
            TAP 3 0 0 1
        """.trimIndent(), 3)
        assertEquals(listOf(0f, 2000f, 4000f), result.bars)
        assertEquals(2, result.notes.size)
        assertEquals(7500, result.durationMs)
        assertEquals(7500, result.analysis(7500f).density.durationMs.toInt())
    }

    @Test fun attachedAirReplacesLateGroundTicksAndAddsSustain() {
        val result = C2s.parse("""
            BPM 0 0 120
            HLD 0 0 0 4 120
            AHD 0 120 0 4 HLD 192 DEF
            TAP 1 0 0 4
            ADW 1 0 0 4 TAP DEF
        """.trimIndent(), 3)
        assertEquals(listOf(0, 48, 120, 216, 264, 312, 384, 384), result.judgments.map { it.point.tick })
        assertEquals(6, result.comboAt(1991f))
        assertEquals(7, result.comboAt(1999f))
        assertEquals(8, result.comboAt(2000f))
        assertEquals(1_010_000, result.scoreAt(8))
    }
}
