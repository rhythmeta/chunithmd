package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.rhythmeta.chunithmd.shared.chart.C2s
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PcmChartAudioEngineTest {
    private fun toneFile(): File {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/chart/tone.ogg")) { "missing tone fixture" }
            .use { it.readBytes() }
        return File.createTempFile("chart-engine-tone", ".ogg").apply { writeBytes(bytes) }
    }

    @Test fun preparedTrackPlaysPausesAndSeeksOnUnifiedTimeline() = runBlocking {
        val file = toneFile()
        val engine = PcmChartAudioEngine(RuntimeEnvironment.getApplication())
        try {
            assertTrue("prepare failed", engine.prepare(file, "test:${file.length()}"))
            val chart = C2s.parse(
                "BPM 0 0 120\nTAP 0 0 0 1\nTAP 0 96 0 1\nTAP 0 192 0 1\nTAP 0 288 0 1",
                3,
            )
            engine.configure(chart, chart.durationMs.toDouble())
            engine.play()
            delay(450)
            val played = engine.chartPositionMs()
            assertTrue("position did not advance: $played", played > 150.0)
            assertTrue("position ran past the tone: $played", played < 3_500.0)
            val stats = engine.stats()
            assertTrue("chart SFX were never scheduled: $stats", stats.eventsDue >= 1)

            engine.pause()
            delay(120)
            val pausedAt = engine.chartPositionMs()
            delay(150)
            val stillPaused = engine.chartPositionMs()
            assertEquals("clock moved while paused", pausedAt, stillPaused, 25.0)

            engine.seekTo(1_500.0, playAfterSeek = true)
            delay(180)
            val afterSeek = engine.chartPositionMs()
            assertTrue("seek did not land near target: $afterSeek", afterSeek in 1_450.0..2_100.0)
        } finally {
            engine.release()
            file.delete()
        }
    }
}
