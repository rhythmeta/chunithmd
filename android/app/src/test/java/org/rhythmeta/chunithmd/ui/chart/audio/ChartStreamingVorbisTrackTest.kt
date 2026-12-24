package org.rhythmeta.chunithmd.ui.chart.audio

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class ChartStreamingVorbisTrackTest {
    private fun toneBytes(): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/chart/tone.ogg")) { "missing tone fixture" }
            .use { it.readBytes() }

    @Test fun startsBeforeWholeTrackIsDeliveredAndReportsDownloadProgress() = runBlocking {
        val bytes = toneBytes()
        var delivered = 0
        val track = ChartStreamingVorbisTrack { sink ->
            sink.onTotalBytes(bytes.size.toLong())
            var offset = 0
            while (offset < bytes.size) {
                val count = minOf(512, bytes.size - offset)
                sink.onChunk(bytes, offset, count)
                offset += count
                delivered = offset
                Thread.sleep(12)
            }
        }
        try {
            track.start()
            val ready = track.awaitReady()
            val deliveredAtReady = delivered
            val progress = track.downloadProgress
            assertTrue("track never became ready", ready)
            assertTrue(
                "whole file was delivered before playback could start ($deliveredAtReady/${bytes.size})",
                deliveredAtReady < bytes.size,
            )
            assertNotNull("no download progress while streaming", progress)
            assertTrue("progress exceeded 100%", (progress?.percent ?: 101) <= 100)
            assertTrue("progress total wrong", (progress?.totalBytes ?: 0L) == bytes.size.toLong())
            val deadline = System.currentTimeMillis() + 5_000
            while (!track.isComplete && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertTrue("stream never completed", track.isComplete)
            assertTrue("decoded ${track.frameCount} frames", track.frameCount > 48_000L * 7)
            assertTrue("progress should disappear after completion", track.downloadProgress == null)
        } finally {
            track.close()
        }
    }

    @Test fun closingDuringDownloadReturnsBeforeTransferEnds() = runBlocking {
        val bytes = toneBytes()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val track = ChartStreamingVorbisTrack { sink ->
            sink.onTotalBytes(bytes.size.toLong())
            sink.onChunk(bytes, 0, minOf(512, bytes.size))
            started.complete(Unit)
            try {
                finish.await()
            } finally {
                stopped.complete(Unit)
            }
        }
        try {
            track.start()
            withTimeout(2_000) { started.await() }
            val begin = System.currentTimeMillis()
            track.close()
            val elapsed = System.currentTimeMillis() - begin
            assertTrue("close blocked for ${elapsed}ms", elapsed < 300)
            withTimeout(1_000) { stopped.await() }
        } finally {
            finish.complete(Unit)
            track.close()
        }
    }

    @Test fun invalidBytesFailPreparationWithoutCrashing() = runBlocking {
        val junk = ByteArray(16 * 1_024) { 0x00 }
        val track = ChartStreamingVorbisTrack { sink ->
            sink.onTotalBytes(junk.size.toLong())
            sink.onChunk(junk, 0, junk.size)
        }
        try {
            track.start()
            assertTrue(!track.awaitReady())
            assertEquals(0L, track.frameCount)
        } finally {
            track.close()
        }
    }

    @Test fun cachedFileTrackDecodesOffline() = runBlocking {
        val file = File.createTempFile("chart-tone", ".ogg")
        try {
            file.writeBytes(toneBytes())
            val track = ChartPcmFileTrack(file)
            try {
                track.start()
                assertTrue(track.awaitReady())
                assertEquals(48_000, track.sampleRate)
                val deadline = System.currentTimeMillis() + 5_000
                while (!track.isComplete && System.currentTimeMillis() < deadline) Thread.sleep(10)
                assertTrue(track.isComplete)
                assertTrue(track.frameCount > 48_000L * 7)
                assertTrue(track.downloadProgress == null)
            } finally {
                track.close()
            }
        } finally {
            file.delete()
        }
    }
}
