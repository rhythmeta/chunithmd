package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Verifies the persistent FLAC-decoded cues load as stereo samples and resample for other rates. */
class ChartSfxSampleBankTest {
    private lateinit var cacheDirectory: File

    private fun open(path: String) = File("src/main/assets", path).inputStream()

    @Before fun buildPersistentCache() {
        cacheDirectory = File(System.getProperty("java.io.tmpdir"), "chunithmd-sfx-bank-${System.nanoTime()}")
        ChartSfxCache.ensure(cacheDirectory, ::open)
    }

    @After fun cleanCache() {
        cacheDirectory.deleteRecursively()
    }

    @Test fun loadsEveryConvertedCueAsStereoPcm() {
        val bank = ChartSfxSampleBank.loadFromCacheDirectory(cacheDirectory)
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
        // Decoded frame counts match the FLAC stream info (48 kHz stereo).
        assertEquals(58_439 * 2, bank.sample(ChartSfxKind.Hit)!!.samples.size)
        assertEquals(262_589 * 2, bank.sample(ChartSfxKind.AirLoop)!!.samples.size)
    }

    @Test fun resamplesCuesToTheMusicRate() {
        val original = ChartSfxSampleBank.loadFromCacheDirectory(cacheDirectory, 48_000)
        val resampled = ChartSfxSampleBank.loadFromCacheDirectory(cacheDirectory, 44_100)
        val sample = resampled.sample(ChartSfxKind.Hit)!!
        val source = original.sample(ChartSfxKind.Hit)!!
        assertEquals(44_100, resampled.sampleRate)
        assertEquals(2, sample.channels)
        val expectedFrames = (source.samples.size / 2).toLong() * 44_100 / 48_000
        assertTrue(
            "resampled frames ${sample.samples.size / 2} versus $expectedFrames",
            kotlin.math.abs(sample.samples.size / 2 - expectedFrames) <= 2,
        )
        // Loop regions are scaled in frames too.
        val originalHold = original.sample(ChartSfxKind.HoldLoop)!!
        val resampledHold = resampled.sample(ChartSfxKind.HoldLoop)!!
        val expectedStart = (originalHold.loopStartFrame.toLong() * 44_100 / 48_000).toInt()
        assertEquals(expectedStart, resampledHold.loopStartFrame)
        val fromResampleMethod = original.resampledTo(44_100).sample(ChartSfxKind.HoldLoop)!!
        assertEquals(resampledHold.loopStartFrame, fromResampleMethod.loopStartFrame)
        assertEquals(resampledHold.loopEndFrame, fromResampleMethod.loopEndFrame)
    }
}
