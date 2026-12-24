package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the shipped PCM cue files load as stereo samples and resample for other music rates. */
class ChartSfxSampleBankTest {
    private fun open(path: String) = File("src/main/assets", path).inputStream()

    @Test fun loadsEveryShippedCueAsStereoPcm() {
        val bank = ChartSfxSampleBank.load(::open)
        assertEquals(48_000, bank.sampleRate)
        for (kind in ChartSfxKind.entries) {
            val sample = bank.sample(kind)
            assertTrue("missing cue ${kind.index}", sample != null)
            assertEquals("cue ${kind.index} channels", 2, sample!!.channels)
            assertTrue("cue ${kind.index} empty", sample.samples.size > 10_000)
            assertTrue(
                "cue ${kind.index} should contain some non-silent samples",
                sample.samples.any { it.toInt() != 0 },
            )
        }
        // Hold loops must be long enough to loop; tap body is under a second.
        assertTrue(bank.sample(ChartSfxKind.HoldLoop)!!.samples.size > bank.sample(ChartSfxKind.Hit)!!.samples.size)
        // Loop ranges come from the reference sfx/voices sample metadata.
        assertEquals(139_429, bank.sample(ChartSfxKind.HoldLoop)!!.loopStartFrame)
        assertEquals(180_563, bank.sample(ChartSfxKind.HoldLoop)!!.loopEndFrame)
        assertEquals(139_429, bank.sample(ChartSfxKind.HitEcho)!!.loopStartFrame)
        assertEquals(178_265, bank.sample(ChartSfxKind.AirLoop)!!.loopStartFrame)
        assertEquals(262_589, bank.sample(ChartSfxKind.AirLoop)!!.loopEndFrame)
        assertEquals(0, bank.sample(ChartSfxKind.Hit)!!.loopEndFrame)
        // Hold and slide loops share pcm3 but stay distinct cues (independent combo state).
        assertSame(bank.sample(ChartSfxKind.HoldLoop), bank.sample(ChartSfxKind.SlideLoop))
    }

    @Test fun resamplesCuesToTheMusicRate() {
        val bank = ChartSfxSampleBank.load(::open, sampleRate = 44_100)
        val original = ChartSfxSampleBank.load(::open, sampleRate = 48_000)
        val resampled = bank.sample(ChartSfxKind.Hit)!!
        val source = original.sample(ChartSfxKind.Hit)!!
        assertEquals(44_100, bank.sampleRate)
        assertEquals(2, resampled.channels)
        val expectedFrames = (source.samples.size / 2).toLong() * 44_100 / 48_000
        assertTrue(
            "resampled frames ${resampled.samples.size / 2} versus $expectedFrames",
            kotlin.math.abs(resampled.samples.size / 2 - expectedFrames) <= 2,
        )
    }
}
