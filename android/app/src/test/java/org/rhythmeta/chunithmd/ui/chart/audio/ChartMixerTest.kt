package org.rhythmeta.chunithmd.ui.chart.audio

import kotlin.math.abs
import org.rhythmeta.chunithmd.shared.chart.ChartSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMixerTest {
    private val rate = 48_000

    private class FakeBank(
        private val samples: Map<ChartSfxKind, SfxSample>,
    ) : SfxSampleBank {
        override val sampleRate: Int = 48_000
        override fun sample(kind: ChartSfxKind): SfxSample? = samples[kind]
    }

    private fun bank(vararg samples: Pair<ChartSfxKind, SfxSample>): SfxSampleBank = FakeBank(samples.toMap())

    private fun mono(value: Short = 10_000, length: Int = 1): SfxSample =
        SfxSample(ShortArray(length) { value }, channels = 1)

    private fun constant(value: Short, length: Int = 4_800): SfxSample =
        SfxSample(ShortArray(length) { value }, channels = 1)

    private fun event(frame: Long, kind: ChartSfxKind = ChartSfxKind.Hit, end: Long = -1L) =
        ChartSound(frame, kind, end)

    private fun render(mixer: ChartMixer, frames: Int): ShortArray {
        val out = ShortArray(frames * 2)
        mixer.render(out, frames)
        return out
    }

    @Test fun passesMusicThroughWithVolume() {
        val source = MemoryPcmFrameSource(ShortArray(1_024) { 16_384 })
        val mixer = ChartMixer(rate, bank())
        mixer.setMusicSource(source)
        mixer.musicVolume = 0.5f
        val out = render(mixer, 256)
        assertEquals(8192, out[0].toInt())
        assertEquals(8192, out[1].toInt())
    }

    @Test fun startsVoiceAtExactSampleFrame() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to mono()))
        mixer.setEvents(listOf(event(100)))
        val out = render(mixer, 512)
        assertEquals(0, out[198].toInt())
        assertEquals(0, out[199].toInt())
        assertTrue(out[200].toInt() != 0)
        assertTrue(out[201].toInt() != 0)
        assertEquals(0, out[202].toInt())
    }

    @Test fun seekSkipsPastEventsButKeepsTheOneAtTheSeekFrame() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to mono()))
        mixer.setEvents(listOf(event(100), event(200), event(300)))
        mixer.seekToFrame(200)
        val out = render(mixer, 256)
        assertTrue(out[0].toInt() != 0) // event at 200
        assertEquals(0, out[2].toInt()) // event at 100 must not replay
        assertTrue(out[(300 - 200) * 2].toInt() != 0) // event at 300
        val second = render(mixer, 256)
        assertEquals(0, second.maxOf { abs(it.toInt()) })
    }

    @Test fun replacingEventsDoesNotReplayThePast() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to mono()))
        mixer.setEvents(listOf(event(100)))
        render(mixer, 512)
        mixer.setEvents(listOf(event(100), event(600)))
        val out = render(mixer, 256)
        assertEquals(0, out[0].toInt())
        assertTrue(out[(600 - 512) * 2].toInt() != 0)
        val next = render(mixer, 256)
        assertEquals(0, next.maxOf { abs(it.toInt()) })
    }

    @Test fun voicesAreSummedAtFullGainWithoutNormalization() {
        // Reference Web Audio cue voices all play at PLAYER_GAIN = 1 with no 1/sqrt(active) reduction.
        val one = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to constant(1_000, 4_800)))
        one.setEvents(listOf(event(0, ChartSfxKind.HoldLoop)))
        val single = render(one, 256)[0].toInt()
        assertEquals(1_000, single)

        val two = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to constant(1_000, 4_800)))
        two.setEvents(listOf(event(0, ChartSfxKind.HoldLoop), event(0, ChartSfxKind.HoldLoop)))
        val pair = render(two, 256)[0].toInt()
        assertEquals(2_000, pair)
    }

    @Test fun hardClipsAtFullScaleLikeTheDestination() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to constant(32_767, 4_800)))
        mixer.setEvents((0 until 12).map { event(0) })
        val out = render(mixer, 256)
        val peak = out.maxOf { abs(it.toInt()) }
        assertEquals(32_767, peak)
    }

    @Test fun stereoVoicesKeepTheirOwnChannels() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to SfxSample(shortArrayOf(1000, -1000), channels = 2)))
        mixer.setEvents(listOf(event(0)))
        val out = render(mixer, 256)
        assertTrue("left=${out[0]}", out[0].toInt() in 990..1000)
        assertTrue("right=${out[1]}", out[1].toInt() in -1000..-990)
    }

    @Test fun forcedEndUsesTheCueReleaseEnvelope() {
        // AirHit has the reference minimum release (releaseMilliseconds 0 -> 5 ms).
        val mixer = ChartMixer(rate, bank(ChartSfxKind.AirHit to constant(1_000, 48_000)))
        mixer.setEvents(listOf(event(0, ChartSfxKind.AirHit, end = 256)))
        val first = render(mixer, 256)
        assertTrue(first.maxOf { abs(it.toInt()) } > 900)
        // 5 ms at 48 kHz = 240 frames: the next block contains the release and then silence.
        var last = 0
        repeat(4) { last = render(mixer, 256).maxOf { abs(it.toInt()) } }
        assertEquals(0, last)
    }

    @Test fun holdLoopStopsWithTheReference500MsRelease() {
        val mixer = ChartMixer(
            rate,
            bank(ChartSfxKind.HoldLoop to constant(1_000, 100)),
        )
        mixer.setEvents(
            listOf(event(0, ChartSfxKind.HoldLoop, 512)),
        )
        val first = render(mixer, 256)
        assertTrue("early=${first.maxOf { abs(it.toInt()) }}", first.maxOf { abs(it.toInt()) } > 900)
        // Stop at 512 frames, then the 500 ms (24 000 frame) linear release fades this voice out.
        var last = 0
        repeat(100) { last = render(mixer, 256).maxOf { abs(it.toInt()) } }
        assertEquals(0, last)
    }

    @Test fun loopingVoiceWrapsInsideItsSampleLoopRegion() {
        // Sample: ramp 0..99, then loop only frames 80..99 forever.
        val ramp = ShortArray(100) { (it * 600).toShort() }
        val sample = SfxSample(ramp, channels = 1, loopStartFrame = 80, loopEndFrame = 100)
        val mixer = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to sample))
        mixer.setEvents(listOf(event(0, ChartSfxKind.HoldLoop)))
        val out = render(mixer, 256)
        // After frame 99 the loop restarts at frame 80 (value 48 000), not frame 0.
        assertEquals(ramp[80].toInt(), out[100 * 2].toInt())
        assertEquals(ramp[99].toInt(), out[119 * 2].toInt())
        assertEquals(ramp[80].toInt(), out[120 * 2].toInt())
    }

    @Test fun delayedVoiceStartsAtItsScheduledFrame() {
        val short = mono(1_000, length = 48)
        val mixer = ChartMixer(rate, bank(ChartSfxKind.AirHit to short))
        val first = event(0, ChartSfxKind.AirHit, end = 48)
        val delayed = event(580, ChartSfxKind.AirHit)
        mixer.setEvents(listOf(first, delayed))
        assertEquals(1_000, render(mixer, 256)[0].toInt())
        assertEquals(0, render(mixer, 256).maxOf { abs(it.toInt()) })
        val third = render(mixer, 256) // frames 512..767; delayed voice starts at frame 580
        assertEquals(0, third[(580 - 512) * 2 - 2].toInt())
        assertEquals(1_000, third[(580 - 512) * 2].toInt())
    }


    @Test fun loopStartingAtZeroIsNotRestoredTwiceOnInitialSetEvents() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to constant(1_000, 4_800)))
        mixer.setEvents(listOf(event(0, ChartSfxKind.HoldLoop, 4_800)))
        assertEquals(1_000, render(mixer, 64)[0].toInt())
        assertEquals(1, mixer.stats.maxVoices)
        // During a live seek the previous voice cuts over 10 ms. Only the restored loop remains.
        mixer.seekToFrame(100)
        val after = render(mixer, 512)
        assertEquals(2_000, after[0].toInt())
        assertEquals(1_500, after[240 * 2].toInt())
        assertEquals(1_000, after[480 * 2].toInt())
    }

    @Test fun mutingHitSoundsLeavesMusicAtTheSelectedLevel() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to constant(1_000, 2_048)))
        mixer.setMusicSource(MemoryPcmFrameSource(ShortArray(4_096) { 8_000 }))
        mixer.musicVolume = .5f
        mixer.setEvents(listOf(event(0), event(300)))
        val withHit = render(mixer, 256)[0]
        mixer.sfxEnabled = false
        val music = render(mixer, 256)
        assertTrue(music.all { it.toInt() in 3999..4001 })
        assertTrue(withHit > music[0])
        mixer.sfxEnabled = true
        assertEquals(withHit.toInt() + 1000, render(mixer, 256)[0].toInt())
    }

    @Test fun mutedOutputStillConsumesEvents() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to mono()))
        mixer.setEvents(listOf(event(100)))
        mixer.sfxEnabled = false
        val muted = render(mixer, 512)
        assertEquals(0, muted.maxOf { abs(it.toInt()) })
        assertEquals(1, mixer.stats.eventsMuted)
        mixer.sfxEnabled = true
        val after = render(mixer, 512)
        assertEquals(0, after.maxOf { abs(it.toInt()) })
    }

    @Test fun seekIntoAHoldRestoresItsLoop() {
        val mixer = ChartMixer(
            rate,
            bank(ChartSfxKind.HoldLoop to constant(1_000, 100)),
        )
        mixer.setEvents(
            listOf(event(0, ChartSfxKind.HoldLoop, 5_000)),
        )
        mixer.seekToFrame(2_000)
        val out = render(mixer, 256)
        assertTrue(out.maxOf { abs(it.toInt()) } > 0)
    }

    @Test fun missingSamplesAreCountedInsteadOfCrashing() {
        val mixer = ChartMixer(rate, bank())
        mixer.setEvents(listOf(event(10)))
        render(mixer, 256)
        assertEquals(1, mixer.stats.eventsDue)
        assertEquals(0, mixer.stats.eventsMixed)
        assertEquals(1, mixer.stats.eventsWithoutSamples)
    }

    @Test fun scheduledStopReleasesExOverOneHundredMilliseconds() {
        // Two EX cues: the second stops the first, whose Ex release is 100 ms linear.
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Ex to constant(1_000, 48_000)))
        mixer.setEvents(listOf(event(0, ChartSfxKind.Ex, 256), event(256, ChartSfxKind.Ex)))
        val first = render(mixer, 256)
        assertTrue(first.maxOf { abs(it.toInt()) } > 900)
        // After the second cue starts, the old voice releases over 4 800 frames while the new
        // one plays; a block after the release has only the new voice left (still 1 000).
        repeat(30) { render(mixer, 256) }
        val out = render(mixer, 256)
        assertEquals(1_000, out.maxOf { abs(it.toInt()) })
    }

    @Test fun noEventIsLostAtHighDensity() {
        val mixer = ChartMixer(
            sampleRate = rate,
            bank = bank(ChartSfxKind.Hit to constant(500, 200)),
        )
        val events = (0 until 400).map { event(it * 24L) }
        mixer.setEvents(events)
        repeat(40) { render(mixer, 256) }
        assertEquals(400, mixer.stats.eventsDue)
        assertEquals(400, mixer.stats.eventsMixed)
        assertEquals(0, mixer.stats.eventsWithoutSamples)
    }

    @Test fun changingSpeedMovesTheOnsetButPreservesTheSampleAndRelease() {
        for (rate in listOf(0.5, 1.0, 1.5, 3.0)) {
            val mixer = ChartMixer(44_100, bank(ChartSfxKind.AirHit to constant(2400, 2000)))
            mixer.setSpeed(rate)
            mixer.setEvents(listOf(event(240, ChartSfxKind.AirHit, end = 300)))
            val out = render(mixer, 1024)
            val onset = (240 / rate).toInt()
            val release = (300 / rate).toInt()
            assertEquals(0, out[(onset - 1) * 2].toInt())
            assertEquals(2400, out[onset * 2].toInt())
            assertEquals(1200, out[(release + 120) * 2].toInt())
            assertEquals(0, out[(release + 240) * 2].toInt())
        }
    }

    @Test fun pauseCutsActiveLoopsWithoutAdvancingMusicOrStartingMoreNotes() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to constant(1000)))
        mixer.setMusicSource(MemoryPcmFrameSource(ShortArray(4096) { 500 }))
        mixer.setEvents(listOf(event(0, ChartSfxKind.HoldLoop), event(110, ChartSfxKind.HoldLoop)))
        render(mixer, 100)
        mixer.pause()
        val tail = ShortArray(1024)
        mixer.renderTail(tail, 512)
        assertEquals(1000, tail[0].toInt())
        assertEquals(500, tail[480].toInt())
        assertEquals(0, tail[960].toInt())
        assertEquals(100L, mixer.currentFrame)
        assertTrue(!mixer.hasTail)
    }

    @Test fun fractionalOnsetInterpolatesAcrossBufferBoundary() {
        for (speed in listOf(1.5, 3.0)) {
            val ramp = SfxSample(shortArrayOf(0, 3000, 6000, 9000), channels = 1)
            val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to ramp))
            mixer.setSpeed(speed)
            mixer.setEvents(listOf(event(if (speed == 1.5) 383 else 766)))
            assertTrue(render(mixer, 256).all { it.toInt() == 0 })
            val next = render(mixer, 2)
            assertEquals(2000, next[0].toInt())
            assertEquals(5000, next[2].toInt())
        }
    }

    @Test fun resamplesOnlyTheMusicAndPreservesFractionalPosition() {
        val mixer = ChartMixer(44_100, bank(ChartSfxKind.Hit to mono(500, 1)))
        mixer.setMusicSource(MemoryPcmFrameSource(ShortArray(4096) { (it / 2 * 10).toShort() }))
        mixer.setSpeed(1.5)
        mixer.setEvents(listOf(event(480)))
        render(mixer, 255)
        val out = render(mixer, 128)
        assertEquals(4910, out[65 * 2].toInt())
        assertEquals(4423, out[66 * 2].toInt())
        assertEquals(574L, mixer.currentFrame)
    }

    @Test fun pausedSeekThenPlayRestoresEachDelayedLoopOnlyOnce() {
        val ramp = SfxSample(ShortArray(2400) { it.toShort() }, loopStartFrame = 100, loopEndFrame = 2400)
        val mixer = ChartMixer(rate, bank(ChartSfxKind.HoldLoop to ramp))
        mixer.setEvents(listOf(event(0, ChartSfxKind.HoldLoop, 5000), event(480, ChartSfxKind.HoldLoop, 5000)))
        mixer.seekToFrame(1500)
        mixer.restoreAtCurrentFrame()
        assertEquals(2520, render(mixer, 256)[0].toInt())
    }

    @Test fun seekResumesRecentOneShotsButDropsOldOrStoppedSounds() {
        val mixer = ChartMixer(rate, bank(ChartSfxKind.Hit to constant(1000, 10000)))
        mixer.setEvents(listOf(event(0), event(2000, end = 2400), event(2100)))
        mixer.seekToFrame(2500)
        assertEquals(1000, render(mixer, 256)[0].toInt())
    }
}
